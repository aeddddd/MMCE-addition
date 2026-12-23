package com.github.aeddddd.mmceaddition.manager;

import appeng.api.networking.IGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.MMCEAddition;
import com.github.aeddddd.mmceaddition.util.IAutoIOControllable;
import net.minecraft.tileentity.TileEntity;
import java.util.*;

/** AE 回调负责唤醒，主线程 END 负责调度。保留 MMCE 自己的槽位锁、来源、能量与提取逻辑。 */
public final class MEInputManager {
    public static final MEInputManager INSTANCE = new MEInputManager();
    private final IdentityHashMap<IGrid, IStorageGrid> networks = new IdentityHashMap<>();
    private final IdentityHashMap<TileEntity, Job> jobs = new IdentityHashMap<>();
    private final TreeMap<Long, LinkedHashSet<Job>> due = new TreeMap<>();
    private TileEntity running;
    private long tick, attempts, empty, items, fluids, micros, oldest;
    private long warnAt;
    private final long[] previous = new long[4], rates = new long[4];

    private static final class Job {
        final TileEntity tile;
        long next, last;
        int delay;
        Job(TileEntity tile) { this.tile = tile; }
    }

    private void schedule(Job job, long next) {
        job.next = next;
        due.computeIfAbsent(next, key -> new LinkedHashSet<>()).add(job);
    }

    /** 新的 AE 唤醒信号可以提前结束退避。 */
    public boolean enqueue(TileEntity tile) {
        if (running == tile || !MMCEAdditionConfig.enableMEInputManager) return false;
        Job job = jobs.get(tile);
        if (job == null) {
            job = new Job(tile);
            jobs.put(tile, job);
        } else {
            if (job.next <= tick + 1) return true;
            remove(job);
        }
        job.delay = 0;
        schedule(job, tick + 1);
        return true;
    }

    private void remove(Job job) {
        Set<Job> bucket = due.get(job.next);
        if (bucket != null && bucket.remove(job) && bucket.isEmpty()) due.remove(job.next);
    }

    public void forget(TileEntity tile) {
        Job job = jobs.remove(tile);
        if (job != null) remove(job);
    }

    public IStorageGrid storage(AENetworkProxy proxy) throws GridAccessException {
        if (running == null) return proxy.getStorage();
        IGrid grid = proxy.getGrid();
        IStorageGrid storage = networks.get(grid);
        if (storage == null) networks.put(grid, storage = proxy.getStorage());
        return storage;
    }

    public void extracted(long amount, boolean fluid) {
        attempts++;
        if (amount <= 0) empty++;
        else if (fluid) fluids = sum(fluids, amount);
        else items = sum(items, amount);
    }

    private static long sum(long a, long b) { return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b; }

    static int delay(int previous, boolean progress, int max) {
        return progress ? 10 : Math.min(Math.max(10, max), Math.max(10, previous * 2));
    }

    public void runTick() {
        tick++;
        if (tick % 20 == 0) {
            long[] totals = {items, fluids, attempts, empty};
            for (int i = 0; i < totals.length; i++) {
                rates[i] = totals[i] - previous[i];
                previous[i] = totals[i];
            }
        }
        oldest = micros = 0;
        if (jobs.isEmpty()) return;
        long start = System.nanoTime();
        try {
            int budget = Math.max(1, MMCEAdditionConfig.inputBudget);
            while (budget-- > 0 && !due.isEmpty() && due.firstKey() <= tick) {
                Job job = due.firstEntry().getValue().iterator().next();
                remove(job);
                TileEntity tile = job.tile;
                oldest = Math.max(oldest, tick - job.next);
                if (tile.isInvalid() || tile.getWorld() == null || !tile.getWorld().isBlockLoaded(tile.getPos())
                        || tile.getWorld().getTileEntity(tile.getPos()) != tile
                        || !((IAutoIOControllable) tile).mmceaddition$isAutoIOEnabled()) {
                    jobs.remove(tile);
                    continue;
                }
                AENetworkProxy proxy = ((IGridProxyable) tile).getProxy();
                if (!MMCEAdditionConfig.enableMEInputManager) {
                    jobs.remove(tile);
                    wake(proxy);
                    continue;
                }
                running = tile;
                boolean progress = false;
                long before = attempts;
                try {
                    if (proxy.isActive() && proxy.getNode() != null) {
                        TickRateModulation result = ((IGridTickable) tile).tickingRequest(proxy.getNode(),
                                job.last == 0 ? 10 : (int) Math.min(Integer.MAX_VALUE, tick - job.last));
                        progress = result == TickRateModulation.FASTER || result == TickRateModulation.URGENT;
                    }
                } catch (RuntimeException ex) {
                    if (tick >= warnAt) {
                        warnAt = tick + 100;
                        MMCEAddition.LOGGER.warn("ME 输入调度失败，保留原仓库存并延迟重试：{}", tile.getPos(), ex);
                    }
                } finally {
                    running = null;
                    job.last = tick;
                    job.delay = delay(job.delay, progress, MMCEAdditionConfig.inputRetryMaxTicks);
                    // 无抽取且无进展的空闲仓由 AE 原生槽位变更通知唤醒，保留定期补扫。
                    if (!progress && before == attempts && MMCEAdditionConfig.inputRetryMaxTicks > 10)
                        job.delay = MMCEAdditionConfig.inputRetryMaxTicks;
                    if (jobs.get(tile) == job) schedule(job, tick + job.delay);
                }
            }
        } finally {
            networks.clear();
            micros = (System.nanoTime() - start) / 1000;
        }
    }

    public static void wake(AENetworkProxy proxy) {
        try {
            if (proxy.getNode() != null) proxy.getTick().alertDevice(proxy.getNode());
        } catch (GridAccessException ignored) {
            // 断网时由 AE 重建节点重新注册。
        }
    }

    public long[] stats() {
        int delayed = 0;
        for (Job job : jobs.values()) if (job.delay > 10) delayed++;
        return new long[]{jobs.size(), delayed, attempts, empty, items, fluids, micros, oldest,
                rates[0], rates[1], rates[2], rates[3]};
    }

    public void reset() {
        networks.clear();
        jobs.clear();
        Arrays.fill(previous, 0);
        Arrays.fill(rates, 0);
        due.clear();
        running = null;
        tick = attempts = empty = items = fluids = micros = oldest = warnAt = 0;
    }
}
