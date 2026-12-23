package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.virtual.ItemMachineData;
import com.github.aeddddd.mmceaddition.virtual.TileVirtualParallelHatch;
import com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer;
import com.github.aeddddd.mmceaddition.virtual.VirtualParallelManager;
import hellfirepvp.modularmachinery.common.crafting.ActiveMachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.IOType;
import hellfirepvp.modularmachinery.common.modifier.AbstractModifierReplacement;
import hellfirepvp.modularmachinery.common.modifier.RecipeModifier;
import hellfirepvp.modularmachinery.common.modifier.SingleBlockModifierReplacement;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Mixin：把虚拟并行仓中机器数据记录的非并行类升级 modifier 真实注入配方上下文。
 * <p>
 * 机器数据在装配时按"替换式"记录升级（modifier 名 → 数量）。
 * 并行类升级已由迁移授权折算进 x(1+N) 的 N；产出类升级（物品/流体输出乘法）
 * 不注入——与并行放大相乘会指数膨胀；其余升级（速度/能耗等）每种只应用一次，
 * 记录数量可经合并无限累积，按数量连乘同样会指数膨胀。
 * <p>
 * 注入点选择 {@code createContext} 的 RETURN：此时上下文已由 MMCE 完成
 * 结构 modifier 的常规应用，我们只需追加数据记录的部分。
 */
@Mixin(value = DynamicMachine.class, remap = false)
public abstract class DynamicMachineMixin {

    /** 同名机器可原地重载，使用注册代数使索引失效。 */
    private static final Map<DynamicMachine, Map<String, List<RecipeModifier>>> MODIFIER_INDEX = new WeakHashMap<>();
    private static long mmceaddition$indexGeneration;

    @Inject(method = "createContext", at = @At("RETURN"), remap = false)
    private void mmceaddition$injectRecordedUpgrades(ActiveMachineRecipe recipe, TileMultiblockMachineController controller,
                                                     CallbackInfoReturnable<RecipeCraftingContext> cir) {
        if (!MMCEAdditionConfig.enableVirtualParallel) {
            return;
        }
        DynamicMachine machine = (DynamicMachine) (Object) this;
        RecipeCraftingContext context = cir.getReturnValue();
        if (context == null || MachineMaterialAnalyzer.isBlacklisted(machine)) {
            return;
        }
        try {
            TileVirtualParallelHatch[] hatches = VirtualParallelManager.hatches(controller);
            if (hatches.length == 0) return;
            String machineName = null;
            java.util.Set<String> applied = null;
            Map<String, List<RecipeModifier>> index = null;
            for (TileVirtualParallelHatch hatch : hatches) {
                if (hatch.isInvalid()) continue;
                ItemStack data = hatch.getDataStack();
                if (data.isEmpty() || !ItemMachineData.hasUpgrades(data)) continue;
                if (machineName == null) machineName = machine.getRegistryName().toString();
                if (!machineName.equals(ItemMachineData.getMachineName(data))) continue;
                if (index == null) index = modifierIndex(machine);
                if (hatches.length > 1 && applied == null) applied = new java.util.HashSet<>();
                for (String name : ItemMachineData.upgradeNames(data)) {
                    List<RecipeModifier> modifiers = index.get(name);
                    if (modifiers == null || modifiers.isEmpty() || (applied != null && !applied.add(name))) continue;
                    context.addModifier(modifiers);
                }
            }
        } catch (Exception e) {
            com.github.aeddddd.mmceaddition.MMCEAddition.LOGGER.warn("应用虚拟升级失败：{}", machine.getRegistryName(), e);
        }
    }

    /**
     * 建立 modifier 名 → modifier 列表的索引（含单方块与多方块元件）。
     * 产出类 modifier（物品/流体输出乘法、放大数量）在建索引时剔除，
     * 这类效果与并行放大相乘会指数膨胀，虚拟升级中不生效。
     */
    private static Map<String, List<RecipeModifier>> modifierIndex(DynamicMachine machine) {
        synchronized (MODIFIER_INDEX) {
            long generation = MachineMaterialAnalyzer.generation();
            if (mmceaddition$indexGeneration != generation) {
                MODIFIER_INDEX.clear();
                mmceaddition$indexGeneration = generation;
            }
            Map<String, List<RecipeModifier>> cached = MODIFIER_INDEX.get(machine);
            if (cached != null) {
                return cached;
            }
            Map<String, List<RecipeModifier>> index = new LinkedHashMap<>();
            for (List<SingleBlockModifierReplacement> list : machine.getModifiers().values()) {
                for (SingleBlockModifierReplacement rep : list) {
                    if (rep != null && rep.getModifiers() != null) {
                        index.putIfAbsent(rep.getModifierName(), stripOutputMultipliers(rep.getModifiers()));
                    }
                }
            }
            for (AbstractModifierReplacement rep : machine.getMultiBlockModifiers()) {
                if (rep != null && rep.getModifiers() != null) {
                    index.putIfAbsent(rep.getModifierName(), stripOutputMultipliers(rep.getModifiers()));
                }
            }
            MODIFIER_INDEX.put(machine, Collections.unmodifiableMap(index));
            return index;
        }
    }

    /** 剔除产出类 modifier：OUTPUT 方向的非概率乘法放大。 */
    private static List<RecipeModifier> stripOutputMultipliers(List<RecipeModifier> modifiers) {
        List<RecipeModifier> filtered = null;
        for (int i = 0; i < modifiers.size(); i++) {
            RecipeModifier m = modifiers.get(i);
            boolean outputMultiplier = m != null
                    && m.getIOTarget() == IOType.OUTPUT
                    && m.getOperation() == RecipeModifier.OPERATION_MULTIPLY
                    && !m.affectsChance()
                    && m.getModifier() > 1.0f;
            if (outputMultiplier && filtered == null) {
                filtered = new java.util.ArrayList<>(modifiers.subList(0, i));
            } else if (!outputMultiplier && filtered != null) {
                filtered.add(m);
            }
        }
        return filtered != null ? Collections.unmodifiableList(filtered) : modifiers;
    }
}
