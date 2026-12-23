package com.github.aeddddd.mmceaddition.util;

import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/** 只检查本次传输的本地库存，不缓存相邻仓室或跨 tick 的空满状态。 */
public final class ItemBusTransfer {
    private ItemBusTransfer() {}

    public static boolean canPush(IItemHandler inventory) {
        for (int i = 0, slots = inventory.getSlots(); i < slots; i++) {
            if (!inventory.getStackInSlot(i).isEmpty()) return true;
        }
        return false;
    }

    public static boolean canPull(IItemHandler inventory) {
        for (int i = 0, slots = inventory.getSlots(); i < slots; i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            // 与 MMCE inputFromExternal 一致：空槽或未达物品自身堆叠上限就可能接收。
            if (stack.isEmpty() || stack.getCount() < stack.getMaxStackSize()) return true;
        }
        return false;
    }
}
