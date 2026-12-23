package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.util.FailureDetails;
import com.github.aeddddd.mmceaddition.search.IndexedSearch;
import github.kasuminova.mmce.common.concurrent.RecipeSearchTask;
import hellfirepvp.modularmachinery.common.machine.factory.FactoryRecipeThread;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.tiles.TileFactoryController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/**
 * Mixin：{@code FactoryRecipeSearchTask} 覆写了 {@code computeTask}，
 * 父类上的 {@link RecipeSearchTaskMixin} 不会命中，这里单独捕获。
 * 逻辑与 {@link RecipeSearchTaskMixin} 完全一致。
 */
@Mixin(value = github.kasuminova.mmce.common.concurrent.FactoryRecipeSearchTask.class, remap = false)
public abstract class FactoryRecipeSearchTaskMixin extends RecipeSearchTask {

    private FactoryRecipeSearchTaskMixin() { super(null, null, 0, null, null); }

    @Shadow(remap = false)
    private TileFactoryController factory;

    @Shadow private FactoryRecipeThread thread;
    @Shadow private boolean canCheck(MachineRecipe recipe) { throw new AssertionError(); }

    @Inject(method = "computeTask()Lhellfirepvp/modularmachinery/common/crafting/helper/RecipeCraftingContext;",
            at = @At("HEAD"), cancellable = true)
    private void mmceaddition$searchFactoryIndex(CallbackInfoReturnable<RecipeCraftingContext> cir) {
        RecipeCraftingContext found = IndexedSearch.tryStart(factory, thread, recipeList, maxParallelism, this::canCheck);
        if (found != null) {
            FailureDetails.clear(factory);
            cir.setReturnValue(found);
        }
    }

    @Inject(method = "computeTask()Lhellfirepvp/modularmachinery/common/crafting/helper/RecipeCraftingContext;",
            at = @At(value = "RETURN", ordinal = 0), remap = false)
    private void mmceaddition$clearMissingMachine(CallbackInfoReturnable<RecipeCraftingContext> cir) {
        FailureDetails.clear(factory);
    }

    @Inject(
            method = "computeTask()Lhellfirepvp/modularmachinery/common/crafting/helper/RecipeCraftingContext;",
            at = {@At(value = "RETURN", ordinal = 1), @At(value = "RETURN", ordinal = 2), @At("TAIL")},
            locals = LocalCapture.CAPTURE_FAILSOFT,
            require = 0,
            remap = false)
    private void mmceaddition$captureFailureDetails(CallbackInfoReturnable<RecipeCraftingContext> cir,
                                                    TileFactoryController factory,
                                                    DynamicMachine foundMachine,
                                                    MachineRecipe highestValidity,
                                                    RecipeCraftingContext.CraftingCheckResult highestValidityResult,
                                                    float validity) {
        if (cir.getReturnValue() != null) {
            FailureDetails.clear(this.factory);
            return;
        }
        FailureDetails.record(this.factory, highestValidityResult);
    }
}
