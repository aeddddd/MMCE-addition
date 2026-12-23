package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.util.IAutoIOControllable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 只拦截主动从龙之研究核心抽取的路径，保留 IC2 注册和外部被动输入。 */
@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "hellfirepvp.modularmachinery.common.tiles.TileEnergyInputHatch", remap = false)
public abstract class TileEnergyInputHatchMixin {
    @Inject(method = "attemptDECoreTransfer(J)J", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void mmceaddition$gateCore(long limit, CallbackInfoReturnable<Long> cir) {
        if (!((IAutoIOControllable) this).mmceaddition$isAutoIOEnabled()) cir.setReturnValue(0L);
    }
}
