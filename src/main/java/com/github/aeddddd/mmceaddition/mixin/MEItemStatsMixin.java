package com.github.aeddddd.mmceaddition.mixin;

import net.minecraft.item.ItemStack;
import com.github.aeddddd.mmceaddition.manager.MEInputManager;
import github.kasuminova.mmce.common.tile.MEItemInputBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MEItemInputBus.class, remap = false)
public abstract class MEItemStatsMixin {
    @Inject(method = "extractStackFromAE", at = @At("RETURN"))
    private void mmceaddition$count(CallbackInfoReturnable<ItemStack> cir) {
        ItemStack result = cir.getReturnValue();
        MEInputManager.INSTANCE.extracted(result == null ? 0 : result.getCount(), false);
    }
}
