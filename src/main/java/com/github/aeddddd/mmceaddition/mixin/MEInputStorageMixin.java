package com.github.aeddddd.mmceaddition.mixin;

import appeng.api.networking.storage.IStorageGrid;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import com.github.aeddddd.mmceaddition.manager.MEInputManager;
import github.kasuminova.mmce.common.tile.MEItemInputBus;
import github.kasuminova.mmce.common.tile.MEFluidInputBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = {MEItemInputBus.class, MEFluidInputBus.class}, remap = false)
public abstract class MEInputStorageMixin {
    @Redirect(method = "tickingRequest", at = @At(value = "INVOKE",
            target = "Lappeng/me/helpers/AENetworkProxy;getStorage()Lappeng/api/networking/storage/IStorageGrid;"))
    private IStorageGrid mmceaddition$storage(AENetworkProxy proxy) throws GridAccessException {
        return MEInputManager.INSTANCE.storage(proxy);
    }
}
