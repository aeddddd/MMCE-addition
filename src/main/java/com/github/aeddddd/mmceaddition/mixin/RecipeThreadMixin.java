package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.util.FailureDetails;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.search.IdleSearchGate;
import com.github.aeddddd.mmceaddition.search.IndexedSearch;
import hellfirepvp.modularmachinery.common.machine.MachineRecipeThread;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/**
 * Mixin：配方完成检查（{@code canFinishCrafting}，例如输出仓已满）失败时，
 * 同样把完整错误列表缓存到控制器上。
 * <p>
 * {@code onFinished} 失败路径只把第一条错误写入 {@code CraftingStatus} 并进入
 * waitForFinish 重试，这里捕获完整列表；成功路径顺带清除搜索阶段残留的失败详情。
 */
@Mixin(value = hellfirepvp.modularmachinery.common.machine.RecipeThread.class, remap = false)
public abstract class RecipeThreadMixin {

    @Shadow(remap = false)
    protected TileMultiblockMachineController ctrl;

    @Unique private final IdleSearchGate mmceaddition$idle = new IdleSearchGate();

    @Inject(method = "shouldSearchRecipe()Z", at = @At("RETURN"), cancellable = true, require = 0)
    private void mmceaddition$skipMissingInputs(CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !((Object) this instanceof MachineRecipeThread)) return;
        MachineRecipeThread thread = (MachineRecipeThread) (Object) this;
        int limit = MMCEAdditionConfig.idleSearchRetries;
        if (limit <= 0 || ctrl.isSearchRecipeImmediately() || thread.getActiveRecipe() != null
                || thread.getStatus().getStatus() != TileMultiblockMachineController.Type.NO_RECIPE) {
            mmceaddition$idle.skip(null, 0);
            return;
        }
        if (mmceaddition$idle.skip(IndexedSearch.missingInputs(ctrl, thread), limit)) cir.setReturnValue(false);
    }

    @Inject(method = "onFinished()V", at = @At(value = "RETURN", ordinal = 0), remap = false)
    private void mmceaddition$clearMissingRecipe(CallbackInfo ci) {
        FailureDetails.clear(ctrl);
    }

    @Inject(
            method = "onFinished()V",
            at = {@At(value = "RETURN", ordinal = 1), @At("TAIL")},
            locals = LocalCapture.CAPTURE_FAILSOFT,
            require = 0,
            remap = false)
    private void mmceaddition$captureFinishFailureDetails(CallbackInfo ci,
                                                          RecipeCraftingContext.CraftingCheckResult checkResult) {
        if (checkResult == null) {
            return;
        }
        if (checkResult.isFailure()) {
            FailureDetails.record(this.ctrl, checkResult);
        } else {
            FailureDetails.clear(this.ctrl);
        }
    }
}
