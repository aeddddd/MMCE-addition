package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.manager.HatchProfiler;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.util.StructureSchedule;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import github.kasuminova.mmce.common.util.concurrent.ActionExecutor;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin：机器控制器 tick 耗时采样。
 * <p>
 * 控制器是 MMCE 机器 tick 开销的主要来源（配方检查、组件轮询等），
 * 在公共入口 {@code doRestrictedTick} 计时，把耗时记入 {@link HatchProfiler}，
 * 供仓室管理工具的性能分析页按"哪台机器最贵"排序。
 * 耗时按 {@link HatchProfiler#POINT_MACHINE_CONTROLLER} 独立计时。
 * <p>
 * 普通和工厂控制器均在下一次调用时读取上一轮已完成任务的微秒计数。
 */
@Mixin(value = TileMultiblockMachineController.class, remap = false)
public abstract class TileMachineControllerMixin {
    @Shadow(remap = false) protected ActionExecutor tickExecutor;
    @Unique private ActionExecutor mmceaddition$lastTask;
    @Unique private long mmceaddition$asyncNanos;

    // 只给 canCheckStructure 的三处取模加相位，绝不改 ticksExisted 字段本身。
    // doStructureCheck、checkStructure 和 updateComponents 同一轮内必须使用同一相位。
    @Redirect(method = "canCheckStructure()Z", at = @At(value = "FIELD",
            target = "Lhellfirepvp/modularmachinery/common/tiles/base/TileMultiblockMachineController;ticksExisted:I"),
            remap = false, require = 0)
    private int mmceaddition$structureClock(TileMultiblockMachineController controller) {
        int tick = controller.getTicksExisted();
        return MMCEAdditionConfig.staggerStructureChecks ? StructureSchedule.shift(tick, controller.getPos()) : tick;
    }

    @Inject(method = "doRestrictedTick()V", at = @At("HEAD"), remap = false)
    private void mmceaddition$profileHead(CallbackInfo ci) {
        if (!HatchProfiler.INSTANCE.isEnabled() || ((TileEntity) (Object) this).getWorld().isRemote) return;
        ActionExecutor task = tickExecutor;
        mmceaddition$asyncNanos = 0;
        if (task != null && task != mmceaddition$lastTask && task.isCompleted) {
            mmceaddition$lastTask = task;
            mmceaddition$asyncNanos = Math.max(0L, task.usedTime) * 1000L;
        }
        HatchProfiler.INSTANCE.begin(HatchProfiler.POINT_MACHINE_CONTROLLER);
    }

    @Inject(method = "doRestrictedTick()V", at = @At("RETURN"), remap = false)
    private void mmceaddition$profileReturn(CallbackInfo ci) {
        if (!HatchProfiler.INSTANCE.isEnabled() || ((TileEntity) (Object) this).getWorld().isRemote) return;
        long elapsedNanos = HatchProfiler.INSTANCE.end(HatchProfiler.POINT_MACHINE_CONTROLLER);
        if (elapsedNanos >= 0) {
            HatchProfiler.INSTANCE.record((TileEntity) (Object) this, elapsedNanos + mmceaddition$asyncNanos);
        }
    }
}
