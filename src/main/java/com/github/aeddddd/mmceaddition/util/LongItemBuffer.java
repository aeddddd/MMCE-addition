package com.github.aeddddd.mmceaddition.util;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import javax.annotation.Nonnull;
import java.util.HashMap;
import java.util.Map;

/**
 * 支持 Long 数量上限的物品缓冲区。
 * <p>
 * 原版 Minecraft 和 Forge 的物品堆栈上限是 int（实际上受 maxStackSize 限制，通常是 64）。
 * 这个缓冲区用 Map&lt;ItemVariant, Long&gt; 存储，单种物品数量可以达到 Long.MAX_VALUE，
 * 从而支持高频产出累积，再批量注入 ME 网络。
 */
public class LongItemBuffer {
    private volatile long revision;

    public long revision() { return revision; }
    public synchronized int size() { return storage.size(); }

    /** 目标是本次搜索私有的身份集合，无需复制 NBT 或构造物品堆。 */
    public synchronized void collectTypes(java.util.Set<Object> types) {
        if (!storage.isEmpty()) for (ItemVariant key : storage.keySet()) types.add(key.getItem());
    }

    /** 变体和值均不可变，检查副本只复制映射，不携带原观察者。 */
    public synchronized LongItemBuffer copy() {
        LongItemBuffer copy = new LongItemBuffer();
        copy.storage.putAll(storage);
        if (reservedKey != null) copy.extract(reservedKey, reserved);
        return copy;
    }

    /**
     * 实际存储：键是物品变体，值是累计数量。
     */
    private final Map<ItemVariant, Long> storage = new HashMap<>();

    /**
     * 可选的观察者。缓冲区从空变非空时会通知它。
     */
    private final IBufferObserver observer;

    // 同一缓冲只允许一个在途转移。预留量仍占用容量，外部回调不能再次取走。
    private ItemVariant reservedKey;
    private long reserved;

    synchronized long stored(ItemVariant key) { return storage.getOrDefault(key, 0L); }

    public long transfer(ItemVariant key, long limit, java.util.function.LongUnaryOperator accept) {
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


    public LongItemBuffer() {
        this(null);
    }

    public LongItemBuffer(IBufferObserver observer) {
        this.observer = observer;
    }

    /**
     * 向缓冲区插入物品，返回未能插入的部分（正常情况为空）。
     * <p>
     * 插入时会按 ItemVariant 合并同类物品。如果总数量超过 Long.MAX_VALUE，
     * 则只接受剩余空间，并返回余量。
     *
     * @param stack 要插入的物品堆
     * @return 剩余物品堆
     */
    @Nonnull
    public synchronized ItemStack insert(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        // 记录插入前是否为空，用于触发观察者回调。
        boolean wasEmpty = storage.isEmpty();

        ItemVariant variant = new ItemVariant(stack);
        long count = stack.getCount();
        long current = storage.getOrDefault(variant, 0L);
        long next = current + count;

        if (next < 0) {
            // Long 溢出，说明已经到达上限。只接受剩余空间。
            long accepted = Long.MAX_VALUE - current;
            storage.put(variant, Long.MAX_VALUE);
            if (accepted > 0) changed();
            ItemStack remainder = stack.copy();
            remainder.setCount((int) (count - accepted));
            notifyIfNonEmpty(wasEmpty);
            return remainder;
        }

        storage.put(variant, next);
        changed();
        if (!wasEmpty && current == 0 && observer != null) observer.onNewVariant();
        notifyIfNonEmpty(wasEmpty);
        return ItemStack.EMPTY;
    }

    /**
     * 如果插入导致缓冲区从空变非空，通知观察者。
     */
    private void notifyIfNonEmpty(boolean wasEmpty) {
        if (wasEmpty && !storage.isEmpty() && observer != null) {
            observer.onBufferNonEmpty();
        }
    }

    private void changed() {
        revision++;
        if (observer != null) observer.onBufferChanged();
    }

    /**
     * 从缓冲区取走指定数量的某种物品，返回实际取走的数量。
     *
     * @param variant 物品变体
     * @param amount  想取走的数量
     * @return 实际取走数量
     */
    public synchronized long extract(@Nonnull ItemVariant variant, long amount) {
        if (amount <= 0) {
            return 0;
        }
        Long current = storage.get(variant);
        if (current == null || current <= 0) {
            return 0;
        }
        long toExtract = Math.min(amount, getAmount(variant));
        if (toExtract <= 0) return 0;
        long next = current - toExtract;
        if (next <= 0) {
            storage.remove(variant);
        } else {
            storage.put(variant, next);
        }
        changed();
        return toExtract;
    }

    /**
     * 获取指定变体的当前数量。
     */
    public synchronized boolean reserved(ItemVariant key) { return key != null && key.equals(reservedKey); }

    public synchronized long getAmount(@Nonnull ItemVariant variant) {
        return stored(variant) - (variant.equals(reservedKey) ? reserved : 0);
    }

    /**
     * 获取缓冲区内所有物品的总数量。
     */
    public synchronized long getTotalAmount() {
        long total = 0;
        for (long amount : storage.values()) {
            total += amount;
            // 防御性处理：如果总和意外溢出，返回 Long 最大值。
            if (total < 0) {
                return Long.MAX_VALUE;
            }
        }
        return total;
    }

    /**
     * 获取当前缓冲区的只读快照。
     * <p>
     * 用于管理器遍历注入时避免在遍历过程中被修改。
     */
    @Nonnull
    public synchronized Map<ItemVariant, Long> snapshot() {
        return storage.isEmpty() ? java.util.Collections.emptyMap() : new HashMap<>(storage);
    }

    public synchronized boolean isEmpty() {
        return storage.isEmpty();
    }

    public synchronized void clear() {
        if (!storage.isEmpty()) changed();
        storage.clear();
        if (reservedKey != null) storage.put(reservedKey, reserved);
    }

    /**
     * 序列化到 NBT。
     * <p>
     * 每种变体存为一个 compound：ItemStack 的 NBT + 一个 Long 类型的 Count。
     */
    public void writeToNBT(@Nonnull NBTTagCompound compound) {
        NBTTagList list = new NBTTagList();
        Map<ItemVariant, Long> snap = snapshot();
        for (Map.Entry<ItemVariant, Long> entry : snap.entrySet()) {
            NBTTagCompound tag = new NBTTagCompound();
            ItemStack stack = entry.getKey().toSingleStack();
            stack.writeToNBT(tag);
            tag.setLong("Count", entry.getValue());
            list.appendTag(tag);
        }
        compound.setTag("Items", list);
    }

    /**
     * 从 NBT 反序列化。
     */
    public synchronized void readFromNBT(@Nonnull NBTTagCompound compound) {
        revision++;
        storage.clear();
        if (!compound.hasKey("Items")) {
            return;
        }
        NBTTagList list = compound.getTagList("Items", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            long count = tag.getLong("Count");
            if (count <= 0) {
                continue;
            }
            // 先把 Count 改回 1，让 new ItemStack(tag) 能正常反序列化物品类型。
            // 必须复制后再改：NBTTagList.getCompoundTagAt 返回的是列表持有的活引用，
            // 就地改写会把调用方的 NBT 也改坏——同一个 compound 第二次读入时
            // 每个变体的数量都会变成 1，超 long/int 上限的大数量随之丢失。
            NBTTagCompound itemTag = tag.copy();
            itemTag.setInteger("Count", 1);
            ItemStack stack = new ItemStack(itemTag);
            if (stack.isEmpty()) {
                continue;
            }
            storage.put(new ItemVariant(stack), count);
        }
    }
}
