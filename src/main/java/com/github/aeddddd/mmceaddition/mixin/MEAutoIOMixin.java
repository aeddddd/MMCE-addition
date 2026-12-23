package com.github.aeddddd.mmceaddition.mixin;

import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.me.helpers.IGridProxyable;
import com.github.aeddddd.mmceaddition.manager.MEInputManager;
import com.github.aeddddd.mmceaddition.util.IAutoIOControllable;
import github.kasuminova.mmce.common.tile.*;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = {MEItemInputBus.class, MEFluidInputBus.class, MEItemOutputBus.class, MEFluidOutputBus.class}, remap = false)
public abstract class MEAutoIOMixin implements IAutoIOControllable {
    @Unique private volatile boolean mmceaddition$disabled;

    @Override public boolean mmceaddition$isAutoIOEnabled() { return !mmceaddition$disabled; }

    @Override public void mmceaddition$setAutoIOEnabled(boolean enabled) {
        boolean changed = enabled == mmceaddition$disabled;
        mmceaddition$disabled = !enabled;
        TileEntity tile = (TileEntity) (Object) this;
        if (!changed || tile.getWorld() == null || tile.getWorld().isRemote) return;
        if (enabled) MEInputManager.wake(((IGridProxyable) this).getProxy());
        else MEInputManager.INSTANCE.forget(tile);
    }

    @Inject(method = "tickingRequest", at = @At("HEAD"), cancellable = true)
    private void mmceaddition$gate(IGridNode node, int ticks, CallbackInfoReturnable<TickRateModulation> cir) {
        TileEntity tile = (TileEntity) (Object) this;
        if (mmceaddition$disabled || ((tile instanceof MEItemInputBus || tile instanceof MEFluidInputBus)
                && MEInputManager.INSTANCE.enqueue(tile))) cir.setReturnValue(TickRateModulation.SLEEP);
    }
}
