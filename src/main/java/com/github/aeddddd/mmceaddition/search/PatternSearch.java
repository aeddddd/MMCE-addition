package com.github.aeddddd.mmceaddition.search;

import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import github.kasuminova.mmce.common.concurrent.RecipeCraftingContextPool;
import hellfirepvp.modularmachinery.common.crafting.ActiveMachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentRequirement;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.crafting.requirement.*;
import hellfirepvp.modularmachinery.common.machine.IOType;
import hellfirepvp.modularmachinery.common.machine.RecipeThread;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** 只对静态配方做有界试算，任何不确定情况都保留原生搜索。 */
final class PatternSearch {
    private PatternSearch() {}

    static RecipeCraftingContext tryStart(TileMultiblockMachineController controller, RecipeThread thread,
            Iterable<MachineRecipe> recipes, int parallelism, Predicate<MachineRecipe> allowed, BooleanSupplier current,
            Object registry) {
        Map<?, ?> groups = controller.getFoundComponents();
        if (groups.size() != 1 || !(groups.get(0L) instanceof Map)) return null;
        TileMEPatternAssembly assembly = null;
        for (Object tile : ((Map<?, ?>) groups.get(0L)).keySet()) {
            if (!(tile instanceof TileMEPatternAssembly)) continue;
            if (assembly != null) return null;
            assembly = (TileMEPatternAssembly) tile;
        }
        if (assembly == null || assembly.isInvalid() || CheckEvents.mayHaveCallbacks(controller.getFoundMachine())) return null;
        PatternAssemblySlot[] slots = assembly.getSlots();
        java.util.BitSet pending = new java.util.BitSet();
        for (PatternAssemblySlot slot : slots) {
            if (slot.hasPattern() && (!slot.getInputItemBuffer().isEmpty() || !slot.getInputFluidBuffer().isEmpty()))
                pending.set(slot.getIndex());
        }
        if (pending.isEmpty()) return null;
        java.util.List<java.util.List<MachineRecipe>> bySlot = assembly.routing.bySlot(registry,
                controller.getFoundMachine(), recipes, slots, PatternSearch::safe);
        if (bySlot == null) return null;
        int begin = assembly.routing.nextSlot();
        int attempts = 0;
        // 先按槽轮转，再在同槽优先重用上次成功的配方。一次搜索至多额外创建 8 个上下文。
        for (int n = 0; n < slots.length && !pending.isEmpty(); n++) {
            int index = (begin + n) % slots.length;
            if (!pending.get(index)) continue;
            pending.clear(index);
            MachineRecipe preferred = assembly.routing.preferred(index);
            for (int pass = preferred == null ? 1 : 0; pass < 2; pass++) {
                for (MachineRecipe recipe : bySlot.get(index)) {
                    if ((recipe == preferred) != (pass == 0)) continue;
                    if (!assembly.routing.matches(slots, recipe, index)
                            || allowed != null && !allowed.test(recipe)) continue;
                    if (++attempts > 8 || !current.getAsBoolean()) return null;
                    ActiveMachineRecipe active = new ActiveMachineRecipe(recipe, parallelism);
                    RecipeCraftingContext context = thread == null ? controller.createContext(active) : thread.createContext(active);
                    boolean keep = false;
                    try {
                        if (!(context instanceof PatternContext)
                                || !((PatternContext) context).mmceaddition$select(assembly, index)) return null;
                        if (controller.onCheck(context).isSuccess() && current.getAsBoolean()
                                && assembly.routing.matches(slots, recipe, index)) {
                            keep = true;
                            return context;
                        }
                    } finally {
                        if (!keep) RecipeCraftingContextPool.returnCtx(context);
                    }
                }
            }
        }
        return null;
    }

    private static boolean safe(MachineRecipe recipe) {
        if (recipe.getClass() != MachineRecipe.class || CheckEvents.mayHaveCallbacks(recipe)) return false;
        boolean output = false;
        for (ComponentRequirement<?, ?> r : recipe.getCraftingRequirements()) {
            if (r.getTag() != null || r.getTriggerTime() > 0) return false;
            if (r.getClass() == RequirementItem.class) {
                RequirementItem item = (RequirementItem) r;
                if (item.itemChecker != null || !item.itemModifierList.isEmpty()) return false;
                if (r.getActionType() == IOType.OUTPUT && item.required != null && !item.required.isEmpty()) output = true;
            } else if (r.getClass() == RequirementFluid.class) {
                if (r.getActionType() == IOType.OUTPUT) output = true;
            } else if (r.getClass() != RequirementEnergy.class && r.getClass() != RequirementCatalyst.class
                    && r.getClass() != RequirementIngredientArray.class) return false;
        }
        return output;
    }
}
