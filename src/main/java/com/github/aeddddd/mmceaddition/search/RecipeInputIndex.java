package com.github.aeddddd.mmceaddition.search;

import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentRequirement;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementEnergy;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementFluid;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementItem;
import hellfirepvp.modularmachinery.common.machine.IOType;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 每个配方至多记录一个必需类型，空间随配方数线性增长。编号就是原注册表的遍历次序。 */
public final class RecipeInputIndex {
    private final List<MachineRecipe> ordered = new ArrayList<>();
    private final Map<Object, IntArrayList> byType = new IdentityHashMap<>();
    private final BitSet unconditional = new BitSet();

    private RecipeInputIndex() {}

    /**
     * 带检查事件、动态数量、催化剂或自定义需求的机器整台回退，避免试算产生两次副作用。
     * 矿辞只做原生匹配；同配方另有必需的确定输入时仍可按该输入建立索引。
     */
    static RecipeInputIndex build(Iterable<MachineRecipe> recipes) {
        RecipeInputIndex index = new RecipeInputIndex();
        for (MachineRecipe recipe : recipes) {
            if (recipe.getClass() != MachineRecipe.class || CheckEvents.mayHaveCallbacks(recipe)) return null;
            Object key = null;
            for (ComponentRequirement<?, ?> req : recipe.getCraftingRequirements()) {
                if (req.getTag() != null || req.getTriggerTime() > 0) return null;
                if (req.getClass() == RequirementItem.class) {
                    RequirementItem item = (RequirementItem) req;
                    if (item.itemChecker != null || !item.itemModifierList.isEmpty() || item.minAmount != item.maxAmount
                            || item.consumeDurability > 0) return null;
                    if (req.getActionType() == IOType.INPUT && item.minAmount > 0 && !item.required.isEmpty()
                            && item.requirementType == RequirementItem.ItemRequirementType.ITEMSTACKS && key == null) {
                        key = item.required.getItem();
                    }
                } else if (req.getClass() == RequirementFluid.class) {
                    RequirementFluid fluid = (RequirementFluid) req;
                    if (req.getActionType() == IOType.INPUT && fluid.required.amount > 0 && key == null) {
                        key = fluid.required.getFluid();
                    }
                } else if (req.getClass() != RequirementEnergy.class) {
                    return null;
                }
            }
            int id = index.ordered.size();
            index.ordered.add(recipe);
            if (key == null) index.unconditional.set(id);
            else index.byType.computeIfAbsent(key, k -> new IntArrayList()).add(id);
        }
        return index.byType.isEmpty() ? null : index;
    }

    boolean missingAll(Set<Object> present) {
        if (!unconditional.isEmpty()) return false;
        for (Object type : present) if (byType.containsKey(type)) return false;
        return true;
    }

    /** 只按类型排除确定缺料的配方；数量、meta、NBT、输出空间和并行仍交给 MMCE。 */
    BitSet candidates(Set<Object> present) {
        BitSet candidates = (BitSet) unconditional.clone();
        for (Object type : present) {
            IntArrayList ids = byType.get(type);
            if (ids == null) continue;
            for (int i = 0; i < ids.size(); ++i) candidates.set(ids.getInt(i));
        }
        return candidates;
    }

    MachineRecipe recipe(int id) { return ordered.get(id); }
    int size() { return ordered.size(); }
}
