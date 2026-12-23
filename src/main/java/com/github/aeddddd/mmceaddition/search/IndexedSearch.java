package com.github.aeddddd.mmceaddition.search;

import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer;
import github.kasuminova.mmce.common.concurrent.RecipeCraftingContextPool;
import hellfirepvp.modularmachinery.common.crafting.ActiveMachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.RecipeRegistry;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.RecipeThread;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import net.minecraft.util.ResourceLocation;

import java.util.BitSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** 只加速来自 MMCE 完整注册表的任务，工厂专属配方集合和第三方提供的子集不参与。 */
public final class IndexedSearch {
    private static volatile Map<ResourceLocation, Optional<RecipeInputIndex>> cache = new ConcurrentHashMap<>();

    private IndexedSearch() {}

    public static void invalidate() {
        // 正在构造的旧索引只能写回旧表，不能污染重载后的新表。
        cache = new ConcurrentHashMap<>();
    }

    public static Iterable<MachineRecipe> markRegistryList(DynamicMachine machine, Iterable<MachineRecipe> recipes) {
        return MMCEAdditionConfig.enableRecipeInputIndex ? new RegistryList(machine, recipes) : recipes;
    }

    private static final class RegistryList implements Iterable<MachineRecipe> {
        final DynamicMachine machine;
        final Iterable<MachineRecipe> source;
        final Map<ResourceLocation, Optional<RecipeInputIndex>> registry = cache;
        final long generation = MachineMaterialAnalyzer.generation();

        RegistryList(DynamicMachine machine, Iterable<MachineRecipe> source) {
            this.machine = machine;
            this.source = source;
        }

        @Override public Iterator<MachineRecipe> iterator() { return source.iterator(); }

        boolean current(DynamicMachine actual) {
            return machine == actual && registry == cache && generation == MachineMaterialAnalyzer.generation();
        }
    }

    private static RecipeInputIndex index(RegistryList list, DynamicMachine machine) {
        if (!list.current(machine)) return null;
        ResourceLocation key = machine.getRegistryName();
        Optional<RecipeInputIndex> existing = list.registry.get(key);
        if (existing != null) return existing.orElse(null);
        return list.registry.computeIfAbsent(key, ignored -> Optional.ofNullable(RecipeInputIndex.build(list.source))).orElse(null);
    }

    /** 返回 null 让原任务完整执行，保留原排序、失败有效度和详细错误。仅找到成功上下文才接管。 */
    public static RecipeCraftingContext tryStart(TileMultiblockMachineController controller, RecipeThread thread,
                                                 Iterable<MachineRecipe> recipes, int parallelism,
                                                 Predicate<MachineRecipe> allowed) {
        if (!MMCEAdditionConfig.enableRecipeInputIndex || !(recipes instanceof RegistryList)) return null;
        RegistryList list = (RegistryList) recipes;
        if (MMCEAdditionConfig.enablePatternRouting && list.current(controller.getFoundMachine())) {
            RecipeCraftingContext routed = PatternSearch.tryStart(controller, thread, list.source, parallelism, allowed,
                    () -> list.current(controller.getFoundMachine()), list.registry);
            if (routed != null) return routed;
        }
        RecipeInputIndex index = index(list, controller.getFoundMachine());
        if (index == null || index.size() < 8) return null;
        Set<Object> types = SearchInputs.collect(controller, thread);
        if (types == null) return null;
        BitSet candidates = index.candidates(types);
        // 输出堵塞等原因会让试探失败，限制额外试算量。第一条已可能匹配时直接走原循环。
        if (candidates.isEmpty() || candidates.get(0) || candidates.cardinality() > index.size() / 4) return null;
        for (int i = candidates.nextSetBit(0); i >= 0; i = candidates.nextSetBit(i + 1)) {
            MachineRecipe recipe = index.recipe(i);
            if (allowed != null && !allowed.test(recipe)) continue;
            if (!list.current(controller.getFoundMachine())) return null;
            ActiveMachineRecipe active = new ActiveMachineRecipe(recipe, parallelism);
            RecipeCraftingContext context = thread == null ? controller.createContext(active) : thread.createContext(active);
            boolean keep = false;
            try {
                if (controller.onCheck(context).isSuccess() && list.current(controller.getFoundMachine())) {
                    keep = true;
                    return context;
                }
            } finally {
                if (!keep) RecipeCraftingContextPool.returnCtx(context);
            }
        }
        return null;
    }

    /** 仅在原生搜索到期时调用。遇到不可判断的输入、显式唤醒或注册表变化时放行。 */
    public static RecipeInputIndex missingInputs(TileMultiblockMachineController controller, RecipeThread thread) {
        DynamicMachine machine = controller.getFoundMachine();
        if (machine == null || !MMCEAdditionConfig.enableRecipeInputIndex) return null;
        Iterable<MachineRecipe> recipes = RecipeRegistry.getRecipesFor(machine);
        if (!(recipes instanceof RegistryList)) return null;
        RegistryList list = (RegistryList) recipes;
        RecipeInputIndex index = index(list, machine);
        if (index == null) return null;
        Set<Object> present = SearchInputs.collect(controller, thread);
        return present != null && index.missingAll(present) && list.current(controller.getFoundMachine()) ? index : null;
    }
}
