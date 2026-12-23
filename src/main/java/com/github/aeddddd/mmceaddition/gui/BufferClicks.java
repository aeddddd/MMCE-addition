package com.github.aeddddd.mmceaddition.gui;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/** 大容量槽展示的是副本，快捷栏操作只能经真实 handler 转移，禁止原版直接替换显示堆。 */
final class BufferClicks {
    private BufferClicks() {}

    /** 原版只读槽合并会先增加光标堆，再扣减库存。异步消耗后必须以实际取出量为准。 */
    static void pickup(IItemHandler buffer, int slot, EntityPlayer player, int button) {
        if (button != 0 && button != 1) return;
        ItemStack shown = buffer.getStackInSlot(slot);
        if (shown.isEmpty()) return;
        ItemStack cursor = player.inventory.getItemStack();
        if (cursor.isEmpty()) {
            int count = button == 0 ? shown.getCount() : (shown.getCount() + 1) / 2;
            player.inventory.setItemStack(buffer.extractItem(slot, count, false));
        } else if (ItemStack.areItemsEqual(cursor, shown) && ItemStack.areItemStackTagsEqual(cursor, shown)
                && shown.getCount() <= cursor.getMaxStackSize() - cursor.getCount()) {
            ItemStack taken = buffer.extractItem(slot, shown.getCount(), false);
            cursor.grow(taken.getCount());
        }
    }

    static ItemStack hotbar(IItemHandler buffer, int slot, EntityPlayer player, int key) {
        if (key < 0 || key >= 9) return ItemStack.EMPTY;
        ItemStack held = player.inventory.getStackInSlot(key);
        if (held.isEmpty()) {
            ItemStack taken = buffer.extractItem(slot, 64, false);
            if (!taken.isEmpty()) player.inventory.setInventorySlotContents(key, taken);
        } else {
            // 已有物品只尝试存入；不同种类或只读槽由 handler 原样退回。
            ItemStack remainder = buffer.insertItem(slot, held, false);
            if (remainder.getCount() != held.getCount()) player.inventory.setInventorySlotContents(key, remainder);
        }
        return ItemStack.EMPTY;
    }

    /** 原版确认点击时抑制普通槽同步。服务端在返回前主动推送本次变化和光标。 */
    static void sync(Container container, EntityPlayer player) {
        if (player instanceof EntityPlayerMP && player.openContainer == container) {
            container.detectAndSendChanges();
            ((EntityPlayerMP) player).updateHeldItem();
        }
    }
}
