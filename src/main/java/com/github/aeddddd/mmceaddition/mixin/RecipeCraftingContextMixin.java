package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.tile.TileInputAssembly;
import com.github.aeddddd.mmceaddition.tile.TileMEOutputAssembly;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentRequirement;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentSelectorTag;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.crafting.helper.RequirementComponents;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementCatalyst;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mixin：让 {@link TileMEPatternAssembly} 与 {@link TileMEOutputAssembly} 在配方上下文中
 * 同时提供多个输入/输出组件。
 * <p>
 * MMCE 的控制器使用 {@code Map<TileEntity, ProcessingComponent<?>>} 存储组件，
 * 单个 Tile 只能对应一个组件。我们在上下文装配组件时：
 * <ul>
 *   <li>把样板总成的单个物品输入组件展开为"物品输入、物品输出、流体输入、流体输出、
 *       能源输入、能源输出"及可用的网络资源组件；</li>
 *   <li>把输出总成仓的标记组件展开为"物品输出、流体输出、能源输入、能源输出"
 *       四个独立组件。</li>
 * </ul>
 * <p>
 * 在两个版本共用的 updateRequirementComponents 入口读取 typeComponents，
 * 兼容 2.2.2 的平面 Collection 和 2.3.x 按组分桶的 Map。
 */
@Mixin(value = RecipeCraftingContext.class, remap = false)
public class RecipeCraftingContextMixin implements com.github.aeddddd.mmceaddition.search.PatternContext {

    // ==================== 并行门槛（两个版本通用） ====================

    /**
     * 原生并行分支的门槛要求"全部需求都参与并行计算"，但 MMCE 默认把
     * parallelizeUnaffected 的需求（如催化剂 RequirementCatalyst）排除在外，
     * 导致任何带催化剂的配方永远无法进入原生并行。
     * <p>
     * 这类需求的 getMaxParallelism 自身会按 1 倍验证存在性（存在即返回满并行度），
     * 且不随并行度消耗，因此把它们纳入并行计算是完整且安全的——
     * 这也是催化剂配方（及"物品产流体/流体产物品"等混合配方）能够正确并行的前提。
     * <p>
     * 组件列表来源做版本适配：2.3.x 有 getCurrentComponents()，
     * 2.2.2 只有 List 类型的 requirementComponents 字段（2.3.x 该字段已变为按组 Map）。
     */
    @Inject(method = "getAllParallelizableComponents", at = @At("HEAD"), cancellable = true, remap = false)
    private void mmceaddition$includeUnaffectedRequirements(CallbackInfoReturnable<Collection<RequirementComponents>> cir) {
        List<RequirementComponents> all = mmceaddition$currentComponents();
        if (all == null) {
            return;
        }
        List<RequirementComponents> list = new ArrayList<>(all.size());
        for (RequirementComponents rc : all) {
            if (rc.requirement() instanceof ComponentRequirement.Parallelizable) {
                list.add(rc);
            }
        }
        cir.setReturnValue(list);
    }

    private static Method mmceaddition$mGetCurrentComponents;
    private static Field mmceaddition$fRequirementComponents;
    private static volatile boolean mmceaddition$srcInit;
    private static volatile Field mmceaddition$typeComponents;
    private static final java.util.concurrent.atomic.AtomicBoolean mmceaddition$warned = new java.util.concurrent.atomic.AtomicBoolean();

    private static void mmceaddition$warn(Throwable cause) {
        if (mmceaddition$warned.compareAndSet(false, true)) {
            com.github.aeddddd.mmceaddition.MMCEAddition.LOGGER.warn("MMCE 配方组件读取失败，请检查当前版本的字段和方法签名", cause);
        }
    }

    @SuppressWarnings("unchecked")
    private List<RequirementComponents> mmceaddition$currentComponents() {
        try {
            if (!mmceaddition$srcInit) {
                Class<?> c = RecipeCraftingContext.class;
                try {
                    mmceaddition$mGetCurrentComponents = c.getMethod("getCurrentComponents");
                } catch (NoSuchMethodException e) {
                    Field field = c.getDeclaredField("requirementComponents");
                    field.setAccessible(true);
                    mmceaddition$fRequirementComponents = field;
                }
                mmceaddition$srcInit = true;
            }
            if (mmceaddition$mGetCurrentComponents != null) {
                return (List<RequirementComponents>) mmceaddition$mGetCurrentComponents.invoke(this);
            }
            return (List<RequirementComponents>) mmceaddition$fRequirementComponents.get(this);
        } catch (ReflectiveOperationException | RuntimeException t) {
            mmceaddition$warn(t);
            return null;
        }
    }

    // 普通机器无样板总成时不分配表。同一总成可能出现在多个组件组中。
    @Unique private Map<TileMEPatternAssembly, TileMEPatternAssembly.RecipeIO> mmceaddition$patternIO;
    @Unique private boolean mmceaddition$running;

    @Inject(method = "canRestartCrafting()Lhellfirepvp/modularmachinery/common/crafting/helper/RecipeCraftingContext$CraftingCheckResult;",
            at = @At("HEAD"), cancellable = true)
    private void mmceaddition$rotate(CallbackInfoReturnable<RecipeCraftingContext.CraftingCheckResult> cir) {
        if (mmceaddition$patternIO == null || mmceaddition$patternIO.size() != 1
                || !com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig.enablePatternRouting
                || !com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig.enableRecipeInputIndex) return;
        TileMEPatternAssembly tile = mmceaddition$patternIO.keySet().iterator().next();
        if (!tile.routing.shouldYield(tile.getSlots())) return;
        RecipeCraftingContext ctx = (RecipeCraftingContext) (Object) this;
        ctx.getMachineController().setSearchRecipeImmediately(true);
        RecipeCraftingContext.CraftingCheckResult result = new RecipeCraftingContext.CraftingCheckResult();
        result.addError("gui.mepatternassembly.rotate");
        cir.setReturnValue(result);
    }

    @Override
    public boolean mmceaddition$select(TileMEPatternAssembly assembly, int index) {
        if (mmceaddition$patternIO == null) return false;
        TileMEPatternAssembly.RecipeIO io = mmceaddition$patternIO.get(assembly);
        return io != null && io.bind(index);
    }

    @Inject(method = {"canStartCrafting()Lhellfirepvp/modularmachinery/common/crafting/helper/RecipeCraftingContext$CraftingCheckResult;",
            "canRestartCrafting()Lhellfirepvp/modularmachinery/common/crafting/helper/RecipeCraftingContext$CraftingCheckResult;"},
            at = @At("RETURN"))
    private void mmceaddition$checked(CallbackInfoReturnable<RecipeCraftingContext.CraftingCheckResult> cir) {
        if (mmceaddition$patternIO != null && !cir.getReturnValue().isSuccess()) {
            mmceaddition$record(cir.getReturnValue().getFirstErrorMessage("gui.mepatternassembly.failed"), false);
        }
    }

    @Inject(method = "startCrafting(J)V", at = @At("RETURN"))
    private void mmceaddition$started(long seed, CallbackInfo ci) {
        if (mmceaddition$patternIO != null && !mmceaddition$running) {
            mmceaddition$running = true;
            mmceaddition$record("", true);
        }
    }

    @Inject(method = "finishCrafting(J)V", at = @At("RETURN"))
    private void mmceaddition$finished(long seed, CallbackInfo ci) {
        mmceaddition$stop();
    }

    @Unique
    private void mmceaddition$stop() {
        if (!mmceaddition$running || mmceaddition$patternIO == null) return;
        mmceaddition$running = false;
        for (Map.Entry<TileMEPatternAssembly, TileMEPatternAssembly.RecipeIO> entry : mmceaddition$patternIO.entrySet()) {
            int i = entry.getValue().resolvedSlot();
            if (i >= 0) entry.getKey().routing.finish(i);
        }
    }

    @Unique
    private void mmceaddition$record(String error, boolean started) {
        RecipeCraftingContext ctx = (RecipeCraftingContext) (Object) this;
        for (Map.Entry<TileMEPatternAssembly, TileMEPatternAssembly.RecipeIO> e : mmceaddition$patternIO.entrySet()) {
            int slot = e.getValue().resolvedSlot();
            if (slot >= 0) e.getKey().routing.record(slot, ctx.getParentRecipe(),
                    error, ctx.getActiveRecipe().getParallelism(), started, ctx.getActiveRecipe().getMaxParallelism());
        }
    }

    @Inject(method = {"init", "resetAll"}, at = @At("HEAD"))
    private void mmceaddition$releaseAssemblies(CallbackInfoReturnable<RecipeCraftingContext> cir) {
        mmceaddition$stop();
        mmceaddition$patternIO = null;
    }

    // 普通和工厂线程连做同一配方都会调用 reset，组件本身仍在使用。
    @Inject(method = "reset", at = @At("HEAD"))
    private void mmceaddition$restartAssemblies(CallbackInfoReturnable<RecipeCraftingContext> cir) {
        mmceaddition$stop();
        if (mmceaddition$patternIO != null) {
            for (TileMEPatternAssembly.RecipeIO io : mmceaddition$patternIO.values()) io.reset();
        }
    }

    @Inject(method = "getCopiedRequirementComponents", at = @At("RETURN"), cancellable = true)
    private static void mmceaddition$catalysts(RecipeCraftingContext.ReqCompMap regular,
                                               RecipeCraftingContext.TaggedReqCompMap tagged,
                                               ComponentRequirement<?, ?> requirement, List<ProcessingComponent<?>> components,
                                               CallbackInfoReturnable<List<ProcessingComponent<?>>> cir) {
        if (requirement instanceof RequirementCatalyst) {
            cir.setReturnValue(TileMEPatternAssembly.RecipeIO.catalystView(components, cir.getReturnValue()));
        }
    }

    /**
     * 2.3.x 的 updateComponents 接收按组分桶的 Map，并物化成私有字段
     * {@code typeComponents: Map<Long, Collection<ProcessingComponent<?>>>}。
     * 单个 Tile 在桶里仍然只有一个组件，展开时复制桶，控制器继续持有原始组件。
     * <p>
     * 注入点必须是 {@code updateRequirementComponents} 的 HEAD 而不是
     * {@code updateComponents} 的 TAIL：2.3.x 的 updateComponents 在 return 前
     * 就会调用 updateRequirementComponents 把 typeComponents 物化成
     * requirementComponents，TAIL 处再改 typeComponents 已来不及，
     * 需求侧永远看不到展开后的组件（实测失效）。
     * updateRequirementComponents 也会被其他路径调用，故处理器保持幂等。
     */
    @Inject(method = "updateRequirementComponents()V", at = @At("HEAD"), remap = false)
    @SuppressWarnings("unchecked")
    private void mmceaddition$expandComponentsGrouped(CallbackInfo ci) {
        try {
            Field f = mmceaddition$typeComponents;
            if (f == null) {
                f = RecipeCraftingContext.class.getDeclaredField("typeComponents");
                f.setAccessible(true);
                mmceaddition$typeComponents = f;
            }
            Object tc = f.get(this);
            if (tc instanceof Collection) {
                List<ProcessingComponent<?>> expanded = mmceaddition$expand((Collection<ProcessingComponent<?>>) tc);
                if (expanded != null) f.set(this, expanded);
            } else if (tc instanceof Map) {
                Map<Long, Collection<ProcessingComponent<?>>> groups = (Map<Long, Collection<ProcessingComponent<?>>>) tc;
                for (Map.Entry<Long, Collection<ProcessingComponent<?>>> entry : groups.entrySet()) {
                    List<ProcessingComponent<?>> expanded = mmceaddition$expand(entry.getValue());
                    if (expanded != null) groups.put(entry.getKey(), expanded);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            mmceaddition$warn(e);
        }
    }

    private List<ProcessingComponent<?>> mmceaddition$expand(Collection<ProcessingComponent<?>> group) {
        List<ProcessingComponent<?>> expanded = null;
        java.util.Set<Object> seen = null;
        int index = -1;
        for (ProcessingComponent<?> pc : group) {
            index++;
            Object component = pc.getComponent();
            if (!(component instanceof TileMEPatternAssembly.PatternAssemblyItemInputBus)
                    && !(component instanceof TileMEOutputAssembly.OutputAssemblyItemOutputBus)
                    && !(component instanceof TileInputAssembly.InputAssemblyItemInputBus)) continue;
            if (seen == null) seen = mmceaddition$expandedTiles(group);
            if (component instanceof TileMEPatternAssembly.PatternAssemblyItemInputBus) {
                TileMEPatternAssembly assembly = ((TileMEPatternAssembly.PatternAssemblyItemInputBus) component).getAssembly();
                if (!seen.add(assembly)) continue;
                if (expanded == null) expanded = new ArrayList<>(group);
                if (mmceaddition$patternIO == null) mmceaddition$patternIO = new IdentityHashMap<>();
                TileMEPatternAssembly.RecipeIO io = mmceaddition$patternIO.get(assembly);
                if (io == null) {
                    io = assembly.bindRecipe(((RecipeCraftingContext) (Object) this).getParentRecipe());
                    mmceaddition$patternIO.put(assembly, io);
                }
                io.expand(assembly, index, expanded);
                mmceaddition$add(expanded, assembly.createEnergyInputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createEnergyOutputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createManaInputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createStarlightInputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createAspectInputProcessingComponent(), pc.getTag());
            } else if (component instanceof TileMEOutputAssembly.OutputAssemblyItemOutputBus) {
                TileMEOutputAssembly assembly = ((TileMEOutputAssembly.OutputAssemblyItemOutputBus) component).getAssembly();
                if (!seen.add(assembly)) continue;
                if (expanded == null) expanded = new ArrayList<>(group);
                mmceaddition$add(expanded, assembly.createFluidOutputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createEnergyInputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createEnergyOutputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createManaInputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createStarlightInputProcessingComponent(), pc.getTag());
                mmceaddition$add(expanded, assembly.createAspectInputProcessingComponent(), pc.getTag());
            } else {
                TileInputAssembly assembly = ((TileInputAssembly.InputAssemblyItemInputBus) component).getAssembly();
                if (!seen.add(assembly)) continue;
                if (expanded == null) expanded = new ArrayList<>(group);
                mmceaddition$add(expanded, assembly.createFluidInputProcessingComponent(), pc.getTag());
            }
        }
        return expanded;
    }

    private static java.util.Set<Object> mmceaddition$expandedTiles(Collection<ProcessingComponent<?>> list) {
        java.util.Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ProcessingComponent<?> q : list) {
            Object component = q.getComponent();
            if (component instanceof TileMEPatternAssembly.PatternAssemblyItemOutputBus) {
                seen.add(((TileMEPatternAssembly.PatternAssemblyItemOutputBus) component).getAssembly());
            } else if (component instanceof TileMEOutputAssembly.OutputAssemblyFluidOutputHatch) {
                seen.add(((TileMEOutputAssembly.OutputAssemblyFluidOutputHatch) component).getAssembly());
            } else if (component instanceof TileInputAssembly.InputAssemblyFluidInputHatch) {
                seen.add(((TileInputAssembly.InputAssemblyFluidInputHatch) component).getAssembly());
            }
        }
        return seen;
    }

    /** 同一结构位置的附加组件继承原选择标签。无标签时直接复用组件模板。 */
    private static <T> void mmceaddition$add(List<ProcessingComponent<?>> list, ProcessingComponent<T> component,
                                             ComponentSelectorTag tag) {
        if (component == null) return;
        list.add(tag == null ? component : new ProcessingComponent<>(component.getComponent(), component.getProvidedComponent(), tag));
    }
}
