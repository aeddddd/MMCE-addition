package com.github.aeddddd.mmceaddition.manager;

import com.github.aeddddd.mmceaddition.util.FluidVariant;
import appeng.api.AEApi;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.channels.IFluidStorageChannel;
import appeng.api.storage.channels.IItemStorageChannel;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.fluids.util.AEFluidStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.IGridProxyable;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import com.github.aeddddd.mmceaddition.MMCEAddition;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.tile.TileMEAsyncFluidOutputHatch;
import com.github.aeddddd.mmceaddition.tile.TileMEAsyncItemOutputBus;
import com.github.aeddddd.mmceaddition.tile.TileMEOutputAssembly;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import com.github.aeddddd.mmceaddition.util.ItemVariant;
import com.github.aeddddd.mmceaddition.util.LongFluidBuffer;
import com.github.aeddddd.mmceaddition.util.LongItemBuffer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** 异步生产者只入队。服务端 END 按类别分别限额，四类共用本周期的网格查询。 */
public enum MEAsyncOutputManager {
    INSTANCE;

    private final OutputQueue<TileMEAsyncItemOutputBus> items = new OutputQueue<>();
    private final OutputQueue<TileMEAsyncFluidOutputHatch> fluids = new OutputQueue<>();
    private final OutputQueue<TileMEPatternAssembly> patterns = new OutputQueue<>();
    private final OutputQueue<TileMEOutputAssembly> outputs = new OutputQueue<>();
    private final Map<TileEntity, Long> lastWarning = new WeakHashMap<>();
    private final java.util.Set<TileEntity> pendingSaves = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public void requestSave(TileEntity tile) { pendingSaves.add(tile); }

    /** 机器可以在工作线程改库存；保存标记合并到主线程，同一方块每 tick 最多处理一次。 */
    private void flushSaves() {
        if (pendingSaves.isEmpty()) return;
        for (TileEntity tile : pendingSaves) {
            if (!pendingSaves.remove(tile) || tile.isInvalid() || tile.getWorld() == null) continue;
            if (tile.getWorld().isBlockLoaded(tile.getPos()) && tile.getWorld().getTileEntity(tile.getPos()) == tile) {
                tile.getWorld().markChunkDirty(tile.getPos(), tile);
            }
        }
    }

    public void register(TileMEAsyncItemOutputBus tile) { items.register(tile); }
    public void register(TileMEAsyncFluidOutputHatch tile) { fluids.register(tile); }
    public void register(TileMEPatternAssembly tile) { patterns.register(tile); }
    public void register(TileMEOutputAssembly tile) { outputs.register(tile); }
    public void unregister(TileMEAsyncItemOutputBus tile) { items.unregister(tile); }
    public void unregister(TileMEAsyncFluidOutputHatch tile) { fluids.unregister(tile); }
    public void unregister(TileMEPatternAssembly tile) { patterns.unregister(tile); }
    public void unregister(TileMEOutputAssembly tile) { outputs.unregister(tile); }
    public void markDirty(TileMEAsyncItemOutputBus tile) { items.offer(tile); }
    public void markDirty(TileMEAsyncFluidOutputHatch tile) { fluids.offer(tile); }
    public void markDirty(TileMEPatternAssembly tile) { patterns.offer(tile); }
    public void markDirty(TileMEOutputAssembly tile) { outputs.offer(tile); }

    public int[] getRegisteredCounts() { return new int[]{items.size(), fluids.size(), patterns.size(), outputs.size()}; }
    public int[] getDirtyCounts() { return new int[]{items.backlog(), fluids.backlog(), patterns.backlog(), outputs.backlog()}; }

    private static final int HISTORY = 60;
    private final long[] micros = new long[HISTORY], itemCounts = new long[HISTORY], fluidCounts = new long[HISTORY];
    private final int[] ops = new int[HISTORY];
    private int tick, index, cycleOps;
    private long cycles, cycleItems, cycleFluids, totalItems, totalFluids, totalOps, scanNanos;

    public long getStatTotalCycles() { return cycles; }
    public long getStatTotalInjectedItems() { return totalItems; }
    public long getStatTotalInjectedFluids() { return totalFluids; }
    public long getStatTotalOps() { return totalOps; }
    public long getStatLastCycleMicros() { return micros[(index + HISTORY - 1) % HISTORY]; }
    public long getStatLastInjectedItems() { return itemCounts[(index + HISTORY - 1) % HISTORY]; }
    public long getStatLastInjectedFluids() { return fluidCounts[(index + HISTORY - 1) % HISTORY]; }
    public long[] getHistoryCycleMicros() { return history(micros); }
    public long[] getHistoryInjectedItems() { return history(itemCounts); }
    public long[] getHistoryInjectedFluids() { return history(fluidCounts); }
    public int[] getHistoryInjectedOps() {
        int[] out = new int[HISTORY];
        for (int i = 0; i < HISTORY; i++) out[i] = ops[(index + i) % HISTORY];
        return out;
    }

    private long[] history(long[] src) {
        long[] out = new long[HISTORY];
        for (int i = 0; i < HISTORY; i++) out[i] = src[(index + i) % HISTORY];
        return out;
    }

    public void reset() {
        MEInputManager.INSTANCE.reset();
        items.clear();
        fluids.clear();
        patterns.clear();
        outputs.clear();
        lastWarning.clear();
        pendingSaves.clear();
        Arrays.fill(micros, 0);
        Arrays.fill(itemCounts, 0);
        Arrays.fill(fluidCounts, 0);
        Arrays.fill(ops, 0);
        tick = index = cycleOps = 0;
        cycles = cycleItems = cycleFluids = totalItems = totalFluids = totalOps = scanNanos = 0;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MEInputManager.INSTANCE.runTick();
        long start = System.nanoTime();
        items.rescan(t -> !t.getItemBuffer().isEmpty());
        fluids.rescan(t -> !t.getFluidBuffer().isEmpty());
        patterns.rescan(TileMEPatternAssembly::hasAnyOutput);
        outputs.rescan(TileMEOutputAssembly::hasAnyOutput);
        if (++tick < Math.max(1, MMCEAdditionConfig.injectionInterval)) {
            flushSaves();
            scanNanos += System.nanoTime() - start;
            return;
        }
        tick = cycleOps = 0;
        cycleItems = cycleFluids = 0;
        Map<IGrid, Network> networks = new IdentityHashMap<>();
        process(items, networks, t -> !t.getItemBuffer().isEmpty(),
                (t, net) -> injectItems(t, t.getItemBuffer(), net, t.getSource()));
        process(fluids, networks, t -> !t.getFluidBuffer().isEmpty(),
                (t, net) -> injectFluids(t, t.getFluidBuffer(), net, t.getSource()));
        process(patterns, networks, TileMEPatternAssembly::hasAnyOutput, this::injectPatterns);
        process(outputs, networks, TileMEOutputAssembly::hasAnyOutput, (t, net) -> {
            injectItems(t, t.getItemBuffer(), net, t.getSource());
            injectFluids(t, t.getFluidBuffer(), net, t.getSource());
        });
        flushSaves();
        micros[index] = (scanNanos + System.nanoTime() - start) / 1000;
        scanNanos = 0;
        itemCounts[index] = cycleItems;
        fluidCounts[index] = cycleFluids;
        ops[index] = cycleOps;
        index = (index + 1) % HISTORY;
        cycles++;
        totalItems = add(totalItems, cycleItems);
        totalFluids = add(totalFluids, cycleFluids);
        totalOps = add(totalOps, cycleOps);
    }

    private static long add(long total, long value) {
        return value > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + value;
    }

    private static final class Network {
        final IEnergySource energy;
        final IMEMonitor<IAEItemStack> items;
        final IMEMonitor<IAEFluidStack> fluids;

        Network(IGrid grid) {
            energy = grid.getCache(IEnergyGrid.class);
            IStorageGrid storage = grid.getCache(IStorageGrid.class);
            items = storage == null ? null : storage.getInventory(AEApi.instance().storage().getStorageChannel(IItemStorageChannel.class));
            fluids = storage == null ? null : storage.getInventory(AEApi.instance().storage().getStorageChannel(IFluidStorageChannel.class));
        }
    }

    private <T extends TileEntity & IGridProxyable> void process(OutputQueue<T> queue, Map<IGrid, Network> networks,
                                                               Predicate<T> nonempty, BiConsumer<T, Network> inject) {
        int retryCycles = MMCEAdditionConfig.outputRetryMaxTicks / Math.max(1, MMCEAdditionConfig.injectionInterval);
        for (T tile : queue.drain(MMCEAdditionConfig.maxTilesPerTick, retryCycles)) {
            if (tile.isInvalid()) {
                queue.unregister(tile);
                continue;
            }
            int before = cycleOps;
            try {
                if (tile instanceof com.github.aeddddd.mmceaddition.util.IAutoIOControllable
                        && !((com.github.aeddddd.mmceaddition.util.IAutoIOControllable) tile).mmceaddition$isAutoIOEnabled()) continue;
                if (!nonempty.test(tile) || !tile.getProxy().isActive()) continue;
                Network network = networks.computeIfAbsent(tile.getProxy().getGrid(), Network::new);
                if (network.energy != null) inject.accept(tile, network);
            } catch (GridAccessException ignored) {
                // 网络正在重新连接，保留缓存。
            } catch (Exception e) {
                if (shouldWarn(tile)) MMCEAddition.LOGGER.warn("ME 输出失败，已保留缓冲并安排重试：{}", tile.getPos(), e);
            } finally {
                queue.complete(tile, nonempty.test(tile), cycleOps != before);
            }
        }
    }

    private void injectPatterns(TileMEPatternAssembly tile, Network network) {
        java.util.BitSet remaining = tile.takePendingOutputs();
        try {
            for (int index = remaining.nextSetBit(0); index >= 0; index = remaining.nextSetBit(index + 1)) {
                PatternAssemblySlot slot = tile.getSlots()[index];
                injectItems(tile, slot.getOutputItemBuffer(), network, tile.getSource());
                injectFluids(tile, slot.getOutputFluidBuffer(), network, tile.getSource());
                if (slot.getOutputItemBuffer().isEmpty() && slot.getOutputFluidBuffer().isEmpty()) remaining.clear(index);
            }
        } finally {
            // 异常时把尚未处理的槽和部分接收的槽一起重新排队，保留并发写入的位。
            tile.retryOutputs(remaining);
        }
    }

    private boolean shouldWarn(TileEntity tile) {
        Long last = lastWarning.get(tile);
        if (last != null && cycles - last < 100) return false;
        lastWarning.put(tile, cycles);
        return true;
    }

    private void injectItems(TileEntity tile, LongItemBuffer buffer, Network net, IActionSource source) {
        if (net.items == null || buffer.isEmpty()) return;
        for (Map.Entry<ItemVariant, Long> entry : buffer.snapshot().entrySet()) {
            IAEItemStack stack = AEItemStack.fromItemStack(entry.getKey().toSingleStack());
            if (stack == null) {
                if (shouldWarn(tile)) MMCEAddition.LOGGER.warn("AE 无法识别物品，已保留在缓存：{} {}", tile.getPos(), entry.getKey());
                continue;
            }
            long inserted = buffer.transfer(entry.getKey(), entry.getValue(), count -> {
                stack.setStackSize(count);
                IAEItemStack left = Platform.poweredInsert(net.energy, net.items, stack, source);
                return count - (left == null ? 0 : left.getStackSize());
            });
            if (inserted > 0) {
                cycleItems = add(cycleItems, inserted);
                cycleOps++;
            }
        }
    }

    private void injectFluids(TileEntity tile, LongFluidBuffer buffer, Network net, IActionSource source) {
        if (net.fluids == null || buffer.isEmpty()) return;
        for (Map.Entry<FluidVariant, Long> entry : buffer.variants().entrySet()) {
            IAEFluidStack stack = AEFluidStack.fromFluidStack(entry.getKey().stack(1));
            if (stack == null) {
                if (shouldWarn(tile)) MMCEAddition.LOGGER.warn("AE 无法识别流体，已保留在缓存：{} {}", tile.getPos(), entry.getKey());
                continue;
            }
            long inserted = buffer.transfer(entry.getKey(), entry.getValue(), count -> {
                stack.setStackSize(count);
                IAEFluidStack left = Platform.poweredInsert(net.energy, net.fluids, stack, source);
                return count - (left == null ? 0 : left.getStackSize());
            });
            if (inserted > 0) {
                cycleFluids = add(cycleFluids, inserted);
                cycleOps++;
            }
        }
    }
}
