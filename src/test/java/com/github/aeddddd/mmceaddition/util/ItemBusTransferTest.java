package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ItemBusTransferTest extends MinecraftBootstrap {
    @Test
    void outputResumesAsSoonAsAnySlotHasItems() {
        ItemStackHandler bus = new ItemStackHandler(54);
        assertFalse(ItemBusTransfer.canPush(bus));
        bus.setStackInSlot(53, stack(Items.COAL, 1));
        assertTrue(ItemBusTransfer.canPush(bus));
        assertEquals(1, bus.extractItem(53, 1, false).getCount());
        assertFalse(ItemBusTransfer.canPush(bus));
    }

    @Test
    void inputUsesItemStackLimitsAndAcceptsAnyAvailableSlot() {
        ItemStackHandler bus = new ItemStackHandler(3);
        bus.setStackInSlot(0, stack(Items.IRON_PICKAXE, 1));
        bus.setStackInSlot(1, stack(Items.STICK, 64));
        bus.setStackInSlot(2, stack(Items.ENDER_PEARL, 16));
        assertFalse(ItemBusTransfer.canPull(bus));
        bus.setStackInSlot(2, stack(Items.ENDER_PEARL, 15));
        assertTrue(ItemBusTransfer.canPull(bus));
        bus.setStackInSlot(2, stack(Items.ENDER_PEARL, 17));
        assertFalse(ItemBusTransfer.canPull(bus));
        bus.setStackInSlot(1, ItemStack.EMPTY);
        assertTrue(ItemBusTransfer.canPull(bus));
    }
}
