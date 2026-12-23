package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.util.IAutoIOControllable;
import com.github.aeddddd.mmceaddition.manager.MEInputManager;
import github.kasuminova.mmce.common.tile.base.MEMachineComponent;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MEMachineComponent.class, remap = false)
public abstract class MEAutoIOSaveMixin {
    @Inject(method = "readCustomNBT", at = @At("RETURN"))
    private void mmceaddition$readIO(NBTTagCompound tag, CallbackInfo ci) {
        if (this instanceof IAutoIOControllable && tag.hasKey("mmceAutoIO"))
            ((IAutoIOControllable) this).mmceaddition$setAutoIOEnabled(tag.getBoolean("mmceAutoIO"));
    }

    @Inject(method = "writeCustomNBT", at = @At("RETURN"))
    private void mmceaddition$writeIO(NBTTagCompound tag, CallbackInfo ci) {
        if (this instanceof IAutoIOControllable)
            tag.setBoolean("mmceAutoIO", ((IAutoIOControllable) this).mmceaddition$isAutoIOEnabled());
    }

    @Inject(method = "onChunkUnload", at = @At("HEAD"))
    private void mmceaddition$unloadIO(CallbackInfo ci) {
        TileEntity tile = (TileEntity) (Object) this;
        if (tile.getWorld() != null && !tile.getWorld().isRemote) MEInputManager.INSTANCE.forget(tile);
    }
}
