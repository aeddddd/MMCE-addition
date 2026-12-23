package com.github.aeddddd.mmceaddition.util;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.FluidTankProperties;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

import javax.annotation.Nonnull;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * 支持 Long 数量上限的流体缓冲区。
 * <p>
 * 与 {@link LongItemBuffer} 对应，用 Map&lt;FluidVariant, Long&gt; 按流体类型聚合存储。
 * 原版 Forge 的 IFluidTank 通常用 int 表示毫桶（mB），这里用 Long 突破上限。
 */
public class LongFluidBuffer {
    private static final int VISIBLE_TANKS = 9;
    private static final IFluidTankProperties EMPTY_TANK = new FluidTankProperties(null, Integer.MAX_VALUE);

    private volatile long revision;

    public long revision() { return revision; }
    public synchronized int size() { return storage.size(); }

    public synchronized void collectTypes(java.util.Set<Object> types) {
        if (!storage.isEmpty()) for (FluidVariant key : storage.keySet()) types.add(key.fluid);
    }

    private final Map<FluidVariant, Long> storage = new HashMap<>();
    private final IBufferObserver observer;

    // 同一缓冲只允许一个在途转移。预留量仍占用容量，外部回调不能再次取走。
    private FluidVariant reservedKey;
    private long reserved;

    synchronized long stored(FluidVariant key) { return storage.getOrDefault(key, 0L); }

    public long transfer(FluidVariant key, long limit, java.util.function.LongUnaryOperator accept) {
        final long offered;
        synchronized (this) {
            if (reservedKey != null || limit <= 0) return 0;
            offered = Math.min(limit, stored(key));
            if (offered == 0) return 0;
            reservedKey = key;
            reserved = offered;
            revision++;
        }
        long sent = 0;
        try {
            long received = accept.applyAsLong(offered);
            if (received < 0 || received > offered) throw new IllegalStateException("Invalid AE remainder");
            sent = received;
            return sent;
        } finally {
            synchronized (this) {
                reservedKey = null;
                reserved = 0;
                revision++;
                if (sent != 0) extract(key, sent);
            }
        }
    }

    private IFluidTankProperties[] cachedTanks;
    private long tankRevision;

    public LongFluidBuffer() {
        this(null);
    }

    public LongFluidBuffer(IBufferObserver observer) {
        this.observer = observer;
    }

    /**
     * 向缓冲区填充流体，返回实际填充的 mB 数量。
     *
     * @param resource 要填充的流体堆
     * @param doFill   true 为真正填充，false 为模拟
     * @return 实际填充的 mB 数
     */
    public synchronized int fill(@Nonnull FluidStack resource, boolean doFill) {
        if (resource == null || resource.amount <= 0) {
            return 0;
        }
        boolean wasEmpty = storage.isEmpty();
        FluidVariant fluid = new FluidVariant(resource);
        long current = storage.getOrDefault(fluid, 0L);
        long amount = resource.amount;
        long next = current + amount;
        long accepted = amount;

        if (next < 0) {
            // Long 溢出，只接受剩余空间。
            accepted = Long.MAX_VALUE - current;
            next = Long.MAX_VALUE;
        }

        if (doFill && accepted > 0) {
            storage.put(fluid, next);
            changed();
            if (!wasEmpty && current == 0 && observer != null) observer.onNewVariant();
            if (wasEmpty && !storage.isEmpty() && observer != null) {
                observer.onBufferNonEmpty();
            }
        }

        return (int) accepted;
    }

    /**
     * 只读判定：把给定的一组流体堆全部填充是否会完整成功（不修改状态、不触发观察者）。
     * <p>
     * 单种流体的容量上限是 {@link Long#MAX_VALUE}（见 {@link #fill} 的溢出分支），
     * 只有累计量逼近该上限时 {@link #fill} 才会只接受一部分。
     *
     * @param resources 待填充的流体堆（可含 null 与空堆）
     * @return true 表示全部可完整接收
     */
    public synchronized boolean wouldAcceptAll(@Nonnull FluidStack[] resources) {
        Map<FluidVariant, Long> pending = new HashMap<>();
        for (FluidStack resource : resources) {
            if (resource == null || resource.amount <= 0) {
                continue;
            }
            FluidVariant fluid = new FluidVariant(resource);
            long current = storage.getOrDefault(fluid, 0L) + pending.getOrDefault(fluid, 0L);
            if (Long.MAX_VALUE - current < resource.amount) {
                return false;
            }
            pending.put(fluid, pending.getOrDefault(fluid, 0L) + resource.amount);
        }
        return true;
    }

    /**
     * 从缓冲区抽取流体，返回实际抽取量。
     */
    public long extract(@Nonnull Fluid fluid, long amount) {
        return extract(new FluidVariant(fluid, null), amount);
    }

    public synchronized long extract(@Nonnull FluidVariant fluid, long amount) {
        if (amount <= 0) {
            return 0;
        }
        Long current = storage.get(fluid);
        if (current == null || current <= 0) {
            return 0;
        }
        long toExtract = Math.min(amount, getAmount(fluid));
        if (toExtract <= 0) return 0;
        long next = current - toExtract;
        if (next <= 0) {
            storage.remove(fluid);
        } else {
            storage.put(fluid, next);
        }
        changed();
        return toExtract;
    }

    public long getAmount(@Nonnull Fluid fluid) {
        return getAmount(new FluidVariant(fluid, null));
    }

    public synchronized long getAmount(@Nonnull FluidVariant fluid) {
        return stored(fluid) - (fluid.equals(reservedKey) ? reserved : 0);
    }

    public synchronized long getTotalAmount() {
        long total = 0;
        for (long amount : storage.values()) {
            total += amount;
            if (total < 0) {
                return Long.MAX_VALUE;
            }
        }
        return total;
    }

    @Nonnull
    /** 旧调用者只获得按流体合计的统计快照。传输必须使用 variants。 */
    public synchronized Map<Fluid, Long> snapshot() {
        Map<Fluid, Long> totals = new HashMap<>();
        storage.forEach((k, v) -> totals.merge(k.fluid, v, (a, b) -> a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b));
        return totals;
    }

    public synchronized Map<FluidVariant, Long> variants() {
        return storage.isEmpty() ? java.util.Collections.emptyMap() : new HashMap<>(storage);
    }

    /**
     * MMCE 会在检查各个流体需求时反复读取属性。缓存与库存使用同一把锁，
     * 内容或窗口大小变化后才重建。输入展示全部流体，输出保持九个可见槽位。
     * Forge 1.12 的 FluidTankProperties.getContents() 返回副本，调用方只需独占外层数组。
     */
    synchronized IFluidTankProperties[] tankProperties(boolean input) {
        int length = input ? Math.max(VISIBLE_TANKS, storage.size()) : VISIBLE_TANKS;
        if (cachedTanks == null || tankRevision != revision || cachedTanks.length != length) {
            IFluidTankProperties[] tanks = new IFluidTankProperties[length];
            // 多种流体时沿用原快照的遍历顺序，避免改变输出前九槽的选取。
            Map<FluidVariant, Long> fluids = storage.size() > 1 ? new HashMap<>(storage) : storage;
            int i = 0;
            for (Map.Entry<FluidVariant, Long> entry : fluids.entrySet()) {
                int amount = (int) Math.min(getAmount(entry.getKey()), Integer.MAX_VALUE);
                if (amount == 0) continue;
                tanks[i++] = new FluidTankProperties(entry.getKey().stack(amount), Integer.MAX_VALUE);
                if (i == tanks.length) break;
            }
            Arrays.fill(tanks, i, length, EMPTY_TANK);
            cachedTanks = tanks;
            tankRevision = revision;
        }
        return cachedTanks.clone();
    }

    public synchronized boolean isEmpty() {
        return storage.isEmpty();
    }

    public synchronized void clear() {
        if (!storage.isEmpty()) changed();
        storage.clear();
        if (reservedKey != null) storage.put(reservedKey, reserved);
    }

    private void changed() {
        revision++;
        if (observer != null) observer.onBufferChanged();
    }

    public void writeToNBT(@Nonnull NBTTagCompound compound) {
        NBTTagList list = new NBTTagList();
        Map<FluidVariant, Long> snap = variants();
        for (Map.Entry<FluidVariant, Long> entry : snap.entrySet()) {
            NBTTagCompound tag = new NBTTagCompound();
            entry.getKey().stack(1).writeToNBT(tag);
            tag.setLong("Amount", entry.getValue());
            list.appendTag(tag);
        }
        compound.setTag("Fluids", list);
    }

    public synchronized void readFromNBT(@Nonnull NBTTagCompound compound) {
        revision++;
        storage.clear();
        if (!compound.hasKey("Fluids")) {
            return;
        }
        NBTTagList list = compound.getTagList("Fluids", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            Fluid fluid = FluidRegistry.getFluid(tag.getString("FluidName"));
            if (fluid == null) {
                continue;
            }
            long amount = tag.getLong("Amount");
            if (amount <= 0) {
                continue;
            }
            storage.put(new FluidVariant(fluid, tag.hasKey("Tag", 10) ? tag.getCompoundTag("Tag") : null), amount);
        }
    }
}
