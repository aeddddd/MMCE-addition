package com.github.aeddddd.mmceaddition.mixin;

import appeng.api.storage.data.IAEFluidStack;
import com.github.aeddddd.mmceaddition.manager.MEInputManager;
import github.kasuminova.mmce.common.tile.MEFluidInputBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MEFluidInputBus.class, remap = false)
public abstract class MEFluidStatsMixin {
    @Inject(method = "extractStackFromAE", at = @At("RETURN"))
    private void mmceaddition$count(CallbackInfoReturnable<IAEFluidStack> cir) {
        IAEFluidStack result = cir.getReturnValue();
        MEInputManager.INSTANCE.extracted(result == null ? 0 : result.getStackSize(), true);
    }
}
