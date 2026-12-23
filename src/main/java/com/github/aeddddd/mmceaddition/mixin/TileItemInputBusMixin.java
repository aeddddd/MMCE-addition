package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.manager.HatchProfiler;
import com.github.aeddddd.mmceaddition.util.IAutoIOControllable;
import com.github.aeddddd.mmceaddition.util.ItemBusTransfer;
import hellfirepvp.modularmachinery.common.tiles.TileItemInputBus;
import hellfirepvp.modularmachinery.common.tiles.base.TileItemBus;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin：物品输入总线的自动 IO 门控 + tick 耗时采样。
 * <p>
 * MMCE 的物品输入总线在 {@code doRestrictedTick} 中从邻接容器抽取物品；
 * 开关关闭时在方法头部直接取消，跳过本 tick 的自动抽取。
 * 耗时按 {@link HatchProfiler#POINT_ITEM_INPUT_BUS} 独立计时，RETURN 处把本 tick
 * 耗时记入 {@link HatchProfiler}（采样关闭时只有一次 volatile 读）；
 * HEAD 被取消时显式放弃本次计时，等价于该 tick 零耗时。
 */
@Mixin(value = TileItemInputBus.class, remap = false)
public abstract class TileItemInputBusMixin extends TileItemBus {

    // 只在 canWork 已放行、找到邻接容器后检查。每个方向沿用原版失败退避计数。
    @Inject(method = "inputFromExternal(Lnet/minecraftforge/items/IItemHandler;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void mmceaddition$skipFullInput(IItemHandler external, CallbackInfo ci) {
        if (inventory != null && !ItemBusTransfer.canPull(inventory)) {
            decrementSuccessCounter();
            ci.cancel();
        }
    }

    @Inject(method = "doRestrictedTick", at = @At("HEAD"), cancellable = true, remap = false)
    private void mmceaddition$gateAutoIO(CallbackInfo ci) {
        if (getWorld().isRemote) return;
        HatchProfiler.INSTANCE.begin(HatchProfiler.POINT_ITEM_INPUT_BUS);
        if (!((IAutoIOControllable) this).mmceaddition$isAutoIOEnabled()) {
            HatchProfiler.INSTANCE.abort(HatchProfiler.POINT_ITEM_INPUT_BUS);
            ci.cancel();
        }
    }

    @Inject(method = "doRestrictedTick", at = @At("RETURN"), remap = false)
    private void mmceaddition$profileTick(CallbackInfo ci) {
        if (getWorld().isRemote) return;
        long elapsedNanos = HatchProfiler.INSTANCE.end(HatchProfiler.POINT_ITEM_INPUT_BUS);
        if (elapsedNanos >= 0) {
            HatchProfiler.INSTANCE.record(this, elapsedNanos);
        }
    }
}
