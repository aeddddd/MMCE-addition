package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import hellfirepvp.modularmachinery.common.util.ItemUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SparseItemLookupTest extends MinecraftBootstrap {
    @Test void realSlotsAndCatalystsKeepNativeConsumptionOrder() {
        LongInputItemHandler input = new LongInputItemHandler(new LongItemBuffer());
        for (int i : new int[]{1, 49, 73, 199}) input.insertItem(i, taggedStack(Items.COAL, i, 7), false);
        input.setCatalystView(new ItemStack[]{stack(Items.DIAMOND, 1), stack(Items.COAL, 1)});
        ItemStack match = stack(Items.COAL, 1);
        Int2ObjectMap<ItemStack> nativeMatches = ItemUtils.findItemsIndexedInInventory(input, match, false, null);
        Int2ObjectMap<ItemStack> sparse = SparseItemLookup.find(input, match, false, null, null);
        assertArrayEquals(nativeMatches.keySet().toIntArray(), sparse.keySet().toIntArray());
        assertTrue(sparse.containsKey(199));
        assertTrue(sparse.containsKey(201));
        for (int slot : sparse.keySet()) assertTrue(ItemStack.areItemStacksEqual(nativeMatches.get(slot), sparse.get(slot)));
        ItemStack exact = taggedStack(Items.COAL, 49, 1);
        assertArrayEquals(new int[]{49}, SparseItemLookup.find(input, exact, true, null, exact.getTagCompound()).keySet().toIntArray());
        input.setStackInSlot(49, ItemStack.EMPTY);
        assertTrue(SparseItemLookup.find(input, exact, true, null, null).isEmpty());
    }

    @Test void onlyMappedSlotsAreReadAndDrainedSlotsDisappear() {
        LongItemBuffer buffer = new LongItemBuffer();
        class CountingHandler extends LongInputItemHandler {
            int reads;
            CountingHandler(LongItemBuffer b) { super(b); }
            @Override public ItemStack getStackInSlot(int slot) { reads++; return super.getStackInSlot(slot); }
        }
        CountingHandler handler = new CountingHandler(buffer);
        ItemStack match = stack(Items.STICK, 1);
        handler.insertItem(199, match, false);
        assertEquals(1, SparseItemLookup.find(handler, match, false, null, null).size());
        assertEquals(1, handler.reads);
        buffer.clear();
        assertTrue(SparseItemLookup.find(handler, match, false, null, null).isEmpty());
        assertEquals(-1, handler.nextMappedSlot(0));
    }

    @Test void onlyNewKindsWakeBlockedOutput() {
        class Observer implements IBufferObserver {
            int wakes;
            @Override public void onBufferNonEmpty() { wakes++; }
            @Override public void onNewVariant() { wakes++; }
        }
        Observer observer = new Observer();
        LongItemBuffer items = new LongItemBuffer(observer);
        items.insert(stack(Items.COAL, 1));
        items.insert(stack(Items.COAL, 2));
        items.insert(taggedStack(Items.COAL, 1, 1));
        assertEquals(2, observer.wakes);
        LongFluidBuffer fluids = new LongFluidBuffer(observer);
        fluids.fill(new FluidStack(FluidRegistry.WATER, 1), true);
        fluids.fill(new FluidStack(FluidRegistry.WATER, 2), true);
        fluids.fill(new FluidStack(FluidRegistry.LAVA, 1), false);
        fluids.fill(new FluidStack(FluidRegistry.LAVA, 1), true);
        assertEquals(4, observer.wakes);
    }
}
