package com.github.aeddddd.mmceaddition.virtual;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer.IngredientGroup;
import com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer.UpgradeInfo;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AssemblyPlanTest extends MinecraftBootstrap {
    private final ItemStack a = stack(Items.STICK, 1), b = stack(Items.COAL, 1);

    @Test void sameItemCannotPayTwice() {
        List<IngredientGroup> groups = Arrays.asList(new IngredientGroup(Arrays.asList(a, b), 1),
                new IngredientGroup(Collections.singletonList(a), 1));
        AssemblyPlan shortPlan = new AssemblyPlan(new ItemStack[]{a, stack(Items.DIAMOND, 3)}, groups, Collections.emptyList());
        assertEquals(0, shortPlan.prepare(1));
        assertEquals(1, a.getCount());
        AssemblyPlan plan = new AssemblyPlan(new ItemStack[]{a, b}, groups, Collections.emptyList());
        assertEquals(1, plan.prepare(Integer.MAX_VALUE));
        assertEquals(1, plan.used(0));
        assertEquals(1, plan.used(1));
    }

    @Test void upgradePerPositionIsSharedAndRecorded() {
        List<IngredientGroup> groups = Collections.singletonList(new IngredientGroup(Collections.singletonList(a), 2));
        List<UpgradeInfo> options = Arrays.asList(
                new UpgradeInfo("first", "", Collections.singletonList(b), 0, BlockPos.ORIGIN),
                new UpgradeInfo("second", "", Collections.singletonList(b), 0, BlockPos.ORIGIN));
        AssemblyPlan plan = new AssemblyPlan(new ItemStack[]{stack(Items.COAL, 12), stack(Items.STICK, 4)}, groups, options);
        assertEquals(4, plan.prepare(100));
        assertEquals(4, plan.used(0));
        assertEquals(4, plan.used(1));
        assertEquals(4, plan.recordedUpgrades().values().stream().mapToInt(i -> i).sum());
        assertEquals(2, plan.prepare(2));
        assertEquals(2, plan.used(0));
    }

    @Test void variantsAndIntLimit() {
        IngredientGroup group = new IngredientGroup(Collections.singletonList(b), 2);
        assertFalse(group.accepts(new ItemStack(Items.COAL, 1, 1)));
        AssemblyPlan plan = new AssemblyPlan(new ItemStack[]{stack(Items.COAL, Integer.MAX_VALUE),
                stack(Items.COAL, Integer.MAX_VALUE)}, Collections.singletonList(group), Collections.emptyList());
        assertEquals(Integer.MAX_VALUE, plan.prepare(Integer.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE, plan.used(1));
    }

    @Test void virtualCapAndOverflow() {
        assertEquals(64, VirtualParallelManager.combine(128, 2, 64));
        assertEquals(128, VirtualParallelManager.combine(128, 0, 64));
        assertEquals(Integer.MAX_VALUE, VirtualParallelManager.combine(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }
}
