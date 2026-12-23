package com.github.aeddddd.mmceaddition.gui;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import net.minecraft.init.Items;
import net.minecraftforge.items.ItemStackHandler;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PatternPageTest extends MinecraftBootstrap {
    @Test void twoWindowsUseIndependentOffsets() {
        ItemStackHandler all = new ItemStackHandler(360);
        ContainerMEPatternAssembly.PatternPage first = new ContainerMEPatternAssembly.PatternPage(all, () -> 0);
        ContainerMEPatternAssembly.PatternPage last = new ContainerMEPatternAssembly.PatternPage(all, () -> 324);
        first.setStackInSlot(35, stack(Items.COAL, 1));
        last.insertItem(35, stack(Items.STICK, 2), false);
        assertEquals(Items.STICK, all.getStackInSlot(359).getItem());
        assertEquals(Items.STICK, last.extractItem(35, 1, false).getItem());
        assertEquals(Items.COAL, first.getStackInSlot(35).getItem());
        assertThrows(IndexOutOfBoundsException.class, () -> first.getStackInSlot(36));
    }
}
