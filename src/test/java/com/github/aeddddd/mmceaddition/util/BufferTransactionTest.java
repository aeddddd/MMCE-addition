package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BufferTransactionTest extends MinecraftBootstrap {
    @Test void emptyMappingCanBeReclaimedWithoutReadingTheSlot() {
        LongItemBuffer buffer = new LongItemBuffer();
        LongInputItemHandler handler = new LongInputItemHandler(buffer);
        for (int i = 0; i < 200; i++) assertTrue(handler.insertItem(0, taggedStack(Items.STICK, i, 1), false).isEmpty());
        assertEquals(1, buffer.extract(taggedVariant(Items.STICK, 0), 1));
        assertEquals(199, buffer.size());
        ItemStack[] more = {stack(Items.COAL, 3)};
        assertTrue(handler.wouldAcceptAll(more));
        assertTrue(handler.insertAll(more));
        assertEquals(3, handler.extract(variantOf(Items.COAL), 9));
        assertTrue(handler.insertAll(more));
        handler.clear();
        assertTrue(buffer.isEmpty());
        assertTrue(handler.insertAll(more));
    }

    @Test void mixedPushRejectsBothSidesWhenFluidWouldOverflow() {
        PatternAssemblySlot slot = new PatternAssemblySlot(0, null);
        NBTTagCompound root = new NBTTagCompound(), water = new NBTTagCompound();
        NBTTagList list = new NBTTagList();
        water.setString("FluidName", FluidRegistry.WATER.getName());
        water.setLong("Amount", Long.MAX_VALUE - 1);
        list.appendTag(water);
        root.setTag("Fluids", list);
        slot.getInputFluidBuffer().readFromNBT(root);
        ItemStack[] inputs = {stack(Items.STICK, 3)};
        FluidStack one = new FluidStack(FluidRegistry.WATER, 1);
        assertFalse(slot.tryPush(inputs, new FluidStack[]{one, one}));
        assertFalse(slot.pushPatternFluid(new FluidStack[]{one, one}));
        assertTrue(slot.getInputItemBuffer().isEmpty());
        assertEquals(Long.MAX_VALUE - 1, slot.getInputFluidBuffer().getTotalAmount());
        assertTrue(slot.tryPush(inputs, new FluidStack[]{one}));
        assertEquals(3, slot.getInputItemBuffer().getTotalAmount());
        assertEquals(Long.MAX_VALUE, slot.getInputFluidBuffer().getTotalAmount());
    }

    @Test void outputWakeupsAndPersistenceAreIndependent() {
        class Observer implements IBufferObserver {
            int wakeups, changes;
            @Override public void onBufferNonEmpty() { wakeups++; }
            @Override public void onBufferChanged() { changes++; }
        }
        Observer observer = new Observer();
        LongItemBuffer items = new LongItemBuffer(observer);
        items.insert(stack(Items.STICK, 4));
        items.insert(stack(Items.STICK, 5));
        items.copy().clear();
        items.extract(variantOf(Items.STICK), 2);
        items.clear();
        items.clear();
        assertEquals(1, observer.wakeups);
        assertEquals(4, observer.changes);
        LongFluidBuffer fluids = new LongFluidBuffer(observer);
        fluids.fill(new FluidStack(FluidRegistry.WATER, 500), false);
        fluids.fill(new FluidStack(FluidRegistry.WATER, 500), true);
        fluids.extract(FluidRegistry.WATER, 500);
        assertEquals(2, observer.wakeups);
        assertEquals(6, observer.changes);
    }
}
