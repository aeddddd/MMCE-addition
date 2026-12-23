package com.github.aeddddd.mmceaddition.search;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentRequirement;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementFluid;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementItem;
import hellfirepvp.modularmachinery.common.machine.IOType;
import net.minecraft.init.Items;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class RecipeInputIndexTest extends MinecraftBootstrap {
    private static MachineRecipe recipe(int id, ComponentRequirement<?, ?> input) {
        MachineRecipe recipe = new MachineRecipe("test", new ResourceLocation("test", "r" + id),
                new ResourceLocation("test", "machine"), 20, 0, false, false);
        recipe.addRequirement(input);
        return recipe;
    }

    @Test void lateCandidatesKeepPriorityAndDoNotAssumeMetaNbtOrAmount() {
        List<MachineRecipe> recipes = new ArrayList<>();
        for (int i = 0; i < 500; i++) recipes.add(recipe(i, new RequirementItem(IOType.INPUT,
                taggedStack(i == 401 || i == 490 ? Items.COAL : Items.STICK, i, 64))));
        RecipeInputIndex index = RecipeInputIndex.build(recipes);
        assertNotNull(index);
        BitSet matches = index.candidates(Collections.singleton(Items.COAL));
        assertEquals(2, matches.cardinality());
        assertSame(recipes.get(401), index.recipe(matches.nextSetBit(0)));
        assertSame(recipes.get(490), index.recipe(matches.nextSetBit(402)));
        assertTrue(index.missingAll(Collections.singleton(Items.DIAMOND)));
    }

    @Test void fluidAndUnindexedRecipesRemainEligible() {
        MachineRecipe water = recipe(1, new RequirementFluid(IOType.INPUT, new FluidStack(FluidRegistry.WATER, 1000)));
        MachineRecipe ore = recipe(2, new RequirementItem(IOType.INPUT, "oreCopper", 1));
        MachineRecipe passive = recipe(3, new RequirementItem(IOType.OUTPUT, stack(Items.STICK, 1)));
        RecipeInputIndex index = RecipeInputIndex.build(Arrays.asList(water, ore, passive));
        assertNotNull(index);
        assertFalse(index.missingAll(Collections.emptySet()));
        assertEquals(2, index.candidates(Collections.emptySet()).cardinality());
        assertEquals(3, index.candidates(Collections.singleton(FluidRegistry.WATER)).cardinality());
    }

    @Test void dynamicRequirementsDisableSpeculation() {
        RequirementItem item = new RequirementItem(IOType.INPUT, stack(Items.STICK, 2));
        item.minAmount = 0;
        assertNull(RecipeInputIndex.build(Collections.singletonList(recipe(1, item))));
        item.minAmount = 2;
        item.setTriggerTime(5);
        assertNull(RecipeInputIndex.build(Collections.singletonList(recipe(1, item))));
    }

    @Test void idleGateRechecksAfterBoundAndResetsOnWakeOrReload() {
        MachineRecipe recipe = recipe(1, new RequirementItem(IOType.INPUT, stack(Items.STICK, 1)));
        RecipeInputIndex index = RecipeInputIndex.build(Collections.singletonList(recipe));
        IdleSearchGate gate = new IdleSearchGate();
        assertFalse(gate.skip(index, 2));
        assertTrue(gate.skip(index, 2));
        assertTrue(gate.skip(index, 2));
        assertFalse(gate.skip(index, 2));
        assertFalse(gate.skip(null, 2));
        assertFalse(gate.skip(index, 2));
        assertFalse(gate.skip(RecipeInputIndex.build(Collections.singletonList(recipe)), 2));
        assertFalse(gate.skip(index, 0));
    }
}
