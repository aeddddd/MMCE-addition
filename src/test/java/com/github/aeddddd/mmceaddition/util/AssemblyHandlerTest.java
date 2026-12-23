package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.util.ItemUtils;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.IItemHandlerModifiable;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class AssemblyHandlerTest extends MinecraftBootstrap {
    @Test
    void mmceCopiesPreserveLastSlotAndReadOnlyCatalyst() {
        LongInputItemHandler input = new LongInputItemHandler(new LongItemBuffer());
        input.insertItem(199, stack(Items.STICK, 12), false);
        input.setCatalystView(new ItemStack[]{stack(Items.DIAMOND, 1)});
        LongItemBuffer outputs = new LongItemBuffer();
        LongBufferItemHandler output = new LongBufferItemHandler(outputs);
        List<ProcessingComponent<?>> components = Arrays.asList(
                new ProcessingComponent<>(null, input, null), new ProcessingComponent<>(null, output, null));

        // 直接经过 MMCE 的普通及快速复制路径，覆盖配方检查和并行试算。
        List<ProcessingComponent<?>> copies = ItemUtils.copyItemHandlerComponents(components);
        List<ProcessingComponent<?>> fast = ItemUtils.fastCopyItemHandlerComponents(copies);
        for (List<ProcessingComponent<?>> group : Arrays.asList(copies, fast)) {
            IItemHandlerModifiable in = (IItemHandlerModifiable) group.get(0).getProvidedComponent();
            IItemHandlerModifiable out = (IItemHandlerModifiable) group.get(1).getProvidedComponent();
            assertEquals(201, in.getSlots());
            assertEquals(12, in.getStackInSlot(199).getCount());
            assertEquals(5, ItemUtils.consumeAll(in, stack(Items.STICK, 5), null));
            assertEquals(7, in.getStackInSlot(199).getCount());
            in.setStackInSlot(200, ItemStack.EMPTY);
            assertEquals(Items.DIAMOND, in.getStackInSlot(200).getItem());
            assertTrue(in.extractItem(200, 1, false).isEmpty());
            assertEquals(200, out.getSlots());
            assertEquals(Integer.MAX_VALUE, out.getSlotLimit(199));
            assertEquals(400, ItemUtils.insertAll(stack(Items.COAL, 1), out, 400));
        }
        assertEquals(12, input.getStackInSlot(199).getCount());
        assertTrue(outputs.isEmpty());
    }

    @Test
    void variantKeepsOriginalHashAndSurvivesSourceMutation() {
        ItemStack stack = taggedStack(Items.COAL, 17, 3);
        ItemVariant key = new ItemVariant(stack);
        int hash = Objects.hash(stack.getItem(), stack.getMetadata(), stack.getTagCompound());
        stack.getTagCompound().setInteger("probe", 18);
        assertEquals(hash, key.hashCode());
        assertEquals(hash, taggedVariant(Items.COAL, 17).hashCode());
        assertEquals(Objects.hash(Items.STICK, 0, null), variantOf(Items.STICK).hashCode());
    }

    @Test
    void tankViewsAreIsolatedAndTrackChangesFromAllWriters() {
        LongFluidBuffer buffer = new LongFluidBuffer();
        LongInputFluidHandler input = new LongInputFluidHandler(buffer);
        LongBufferFluidHandler output = new LongBufferFluidHandler(buffer);
        assertNull(input.getTankProperties()[0].getContents());
        input.fill(new FluidStack(FluidRegistry.WATER, 600), true);
        IFluidTankProperties[] first = input.getTankProperties();
        first[0].getContents().amount = 1;
        first[0] = null;
        assertEquals(600, input.getTankProperties()[0].getContents().amount);
        input.drain(new FluidStack(FluidRegistry.WATER, 100), false);
        assertEquals(600, input.getTankProperties()[0].getContents().amount);
        input.drain(new FluidStack(FluidRegistry.WATER, 100), true);
        assertEquals(500, input.getTankProperties()[0].getContents().amount);
        NBTTagCompound saved = new NBTTagCompound();
        buffer.writeToNBT(saved);
        buffer.clear();
        assertNull(input.getTankProperties()[0].getContents());
        output.fill(new FluidStack(FluidRegistry.LAVA, 400), true);
        assertEquals(FluidRegistry.LAVA, output.getTankProperties()[0].getContents().getFluid());
        buffer.readFromNBT(saved);
        assertEquals(FluidRegistry.WATER, output.getTankProperties()[0].getContents().getFluid());
        buffer.extract(FluidRegistry.WATER, 20);
        assertEquals(480, output.getTankProperties()[0].getContents().amount);
        assertEquals(480, input.getTankProperties()[0].getContents().amount);
    }
}
