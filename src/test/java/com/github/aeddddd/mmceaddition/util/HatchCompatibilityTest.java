package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import hellfirepvp.modularmachinery.common.util.IBlockStateDescriptor;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.util.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HatchCompatibilityTest extends MinecraftBootstrap {
    @Test
    void replacementCategoriesKeepOriginalBoundaries() {
        check("me_async_item_output_bus", true, false, false, false, false);
        check("me_async_fluid_output_hatch", false, true, false, false, false);
        check("me_pattern_assembly", true, true, true, false, true);
        check("me_output_assembly", true, true, true, true, false);
        check("input_assembly", true, true, false, false, false);
        check("virtual_parallel_hatch", true, true, true, true, true);
        check("virtual_assembler", false, false, false, false, false);
        assertEquals(0, HatchCompatibility.category(new ResourceLocation("other", "blockinputbus")));
        assertEquals(0, HatchCompatibility.category(new ResourceLocation("modularmachinery", "blockinputbusother")));
    }

    private static void check(String path, boolean item, boolean fluid, boolean powerIn, boolean powerOut, boolean pattern) {
        int mask = HatchCompatibility.replacements(path);
        String[] names = {"blockinputbus", "blockoutputbus_huge", "blockmeiteminputbus", "blockmeitemoutputbus",
                "blockfluidinputhatch_small", "blockfluidoutputhatch", "blockmefluidinputbus", "blockmefluidoutputbus",
                "blockenergyinputhatch", "blockenergyoutputhatch_tiny", "blockmepatternprovider"};
        boolean[] expected = {item, item, item, item, fluid, fluid, fluid, fluid, powerIn, powerOut, pattern};
        for (int i = 0; i < names.length; i++) {
            int kind = HatchCompatibility.category(new ResourceLocation("modularmachinery", names[i]));
            assertEquals(expected[i], (kind & mask) != 0, path + " / " + names[i]);
        }
    }

    @Test
    void matchesReadsCurrentCandidatesAndConfiguration() {
        ResourceLocation id = new ResourceLocation("mmceaddition", "input_assembly");
        List<IBlockStateDescriptor> states = new ArrayList<>();
        states.add(new IBlockStateDescriptor(Blocks.STONE));
        assertFalse(HatchCompatibility.matches(id, states));
        Block bus = new Block(Material.IRON).setRegistryName("modularmachinery", "blockinputbus");
        states.add(new IBlockStateDescriptor(bus.getDefaultState()));
        assertTrue(HatchCompatibility.matches(id, states));
        assertFalse(HatchCompatibility.matches(new ResourceLocation("other", "input_assembly"), states));
        boolean previous = MMCEAdditionConfig.enableInputAssemblyCompat;
        try {
            MMCEAdditionConfig.enableInputAssemblyCompat = false;
            assertFalse(HatchCompatibility.matches(id, states));
        } finally {
            MMCEAdditionConfig.enableInputAssemblyCompat = previous;
        }
        assertTrue(HatchCompatibility.matches(id, states));
        states.remove(1);
        assertFalse(HatchCompatibility.matches(id, states));
    }
}
