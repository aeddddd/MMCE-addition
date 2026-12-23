package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.parallel.FakeParallelMigrator;
import com.github.aeddddd.mmceaddition.sum.RecipeOutputSummator;
import com.github.aeddddd.mmceaddition.virtual.VirtualParallelManager;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.MachineRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.Collections;

/**
 * Mixin：在 MMCE 机器注册（含 /mm reload 重注册）完成后，
 * 触发伪并行迁移扫描（{@link FakeParallelMigrator}）与虚拟并行初始化。
 * <p>
 * 迁移是幂等的：迁移器内部按机器对象身份去重，
 * reload 可更新现有机器，须重新读取注册表中的实际实例。
 * <p>
 * 注：registerMachines/reloadMachine 在 2.2.2 与 2.3.x 的签名一致（均为 Collection），
 * 无需版本适配。
 */
@Mixin(value = MachineRegistry.class, remap = false)
public class MachineRegistryMixin {

    @Inject(method = "registerMachines", at = @At("RETURN"), remap = false)
    private static void mmceaddition$onRegister(Collection<DynamicMachine> machines, CallbackInfo ci) {
        mmceaddition$afterRegister(machines);
    }

    @Inject(method = "reloadMachine", at = @At("RETURN"), remap = false)
    private static void mmceaddition$onReload(Collection<DynamicMachine> machines, CallbackInfo ci) {
        java.util.List<DynamicMachine> updated = new java.util.ArrayList<>();
        for (DynamicMachine machine : machines) {
            DynamicMachine actual = MachineRegistry.getRegistry().getMachine(machine.getRegistryName());
            if (actual != null) updated.add(actual);
        }
        FakeParallelMigrator.invalidateReloaded(updated);
        VirtualParallelManager.invalidateRecipes();
        mmceaddition$afterRegister(updated);
    }

    private static void mmceaddition$afterRegister(Collection<DynamicMachine> machines) {
        if (machines == null) {
            machines = Collections.emptyList();
        }
        if (MMCEAdditionConfig.enableFakeParallelMigration) {
            FakeParallelMigrator.migrateMachines(machines);
        }
        // 虚拟并行：为所有非黑名单机器打开原生并行开关并抬高机器级上限兜底
        VirtualParallelManager.onMachinesRegistered(machines);
        // 配方加和：清空可加和配方缓存，下次配方完成时按最新配方重新识别
        RecipeOutputSummator.onMachinesRegistered();
        com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer.invalidateAll();
        com.github.aeddddd.mmceaddition.search.IndexedSearch.invalidate();
    }
}
