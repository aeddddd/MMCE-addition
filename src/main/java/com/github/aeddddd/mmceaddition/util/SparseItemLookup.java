package com.github.aeddddd.mmceaddition.util;

import github.kasuminova.mmce.common.util.OredictCache;
import hellfirepvp.modularmachinery.common.util.ItemUtils;
import hellfirepvp.modularmachinery.common.util.nbt.NBTMatchingHelper;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

/** 与 MMCE 的普通物品、矿辞查询共用匹配规则，只遍历有映射的槽。 */
public final class SparseItemLookup {
    private SparseItemLookup() {}

    public static Int2ObjectMap<ItemStack> find(LongInputItemHandler input, ItemStack match, boolean strict,
                                               String ore, NBTTagCompound tag) {
        int firstSlot = -1;
        ItemStack first = ItemStack.EMPTY;
        Int2ObjectOpenHashMap<ItemStack> matches = null;
        for (int slot = input.nextMappedSlot(0); slot >= 0; slot = input.nextMappedSlot(slot + 1)) {
            ItemStack stack = input.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            if (ore != null ? !matchesOre(stack, ore)
                    : !(strict ? ItemUtils.matchStacks(stack, match) : ItemUtils.matchStackLoosely(stack, match))) continue;
            if (!NBTMatchingHelper.matchNBTCompound(tag, stack.getTagCompound())) continue;
            if (firstSlot < 0) {
                firstSlot = slot;
                first = stack;
                continue;
            }
            if (matches == null) {
                // 多个命中时必须按原容量及原顺序插入，fastutil 的迭代顺序决定矿辞消耗优先级。
                matches = new Int2ObjectOpenHashMap<>(input.getSlots() * 2);
                matches.put(firstSlot, first);
            }
            matches.put(slot, stack);
        }
        if (matches != null) return matches;
        matches = new Int2ObjectOpenHashMap<>(1);
        if (firstSlot >= 0) matches.put(firstSlot, first);
        return matches;
    }

    private static boolean matchesOre(ItemStack stack, String ore) {
        for (int id : OredictCache.getOreIDsFast(stack)) if (OreDictionary.getOreName(id).equals(ore)) return true;
        return false;
    }
}
