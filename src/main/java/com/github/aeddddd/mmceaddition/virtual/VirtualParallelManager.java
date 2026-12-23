package com.github.aeddddd.mmceaddition.virtual;

import com.github.aeddddd.mmceaddition.MMCEAddition;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 虚拟并行管理器。
 * <p>
 * 与伪并行迁移（FakeParallelMigrator）并行存在的第二条并行轴：
 * 最终并行度 = 其他并行 × (1 + 虚拟并行仓并行)，
 * 其中虚拟并行仓并行为仓内匹配机器的机器数据数量之和，
 * 再经全局上限（int）钳制。无仓室时加数为 0，不放大。
 * <p>
 * 机器注册时（由 {@code MachineRegistryMixin} 触发）为所有非黑名单机器
 * 打开原生并行开关并抬高机器级并行上限（MMCE 内部钳制的兜底），
 * 配方级并行开关在首次查询时懒强制。
 */
public final class VirtualParallelManager {

    /**
     * 抬高机器级上限时的封顶值。
     * 这只是 MMCE 内部钳制的兜底值（最终值由 getMaxParallelism 覆写按配置上限钳制），
     * 避免把 Integer.MAX_VALUE 写进机器对象后在 MMCE 内部运算中溢出。
     */
    private static final int MACHINE_CAP_HEDGE = 65536;

    /** 已成功强制打开配方并行开关的机器对象（按身份；配方晚于机器加载，需懒重试）。 */
    private static final Set<DynamicMachine> FORCED_RECIPES = Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static void invalidateRecipes() {
        synchronized (FORCED_RECIPES) { FORCED_RECIPES.clear(); }
    }

    public static int combine(int base, int factor, int cap) {
        return factor <= 0 ? base : (int) Math.min((long) base * (1L + factor), Math.max(1, cap));
    }

    /** 只缓存结构成员。仓内数据每次读取，避免替换机器数据后仍使用旧倍率。 */
    public static TileVirtualParallelHatch[] findHatches(TileMultiblockMachineController controller) {
        Set<TileVirtualParallelHatch> found = new java.util.LinkedHashSet<>();
        Map<?, ?> map = controller.getFoundComponents();
        if (map != null) for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof TileVirtualParallelHatch) found.add((TileVirtualParallelHatch) entry.getKey());
            if (entry.getValue() instanceof Map) {
                for (Object tile : ((Map<?, ?>) entry.getValue()).keySet()) {
                    if (tile instanceof TileVirtualParallelHatch) found.add((TileVirtualParallelHatch) tile);
                }
            }
        }
        return found.toArray(new TileVirtualParallelHatch[0]);
    }

    public static TileVirtualParallelHatch[] hatches(TileMultiblockMachineController controller) {
        if (controller instanceof com.github.aeddddd.mmceaddition.parallel.IMigratedParallelismHolder) {
            TileVirtualParallelHatch[] cached = ((com.github.aeddddd.mmceaddition.parallel.IMigratedParallelismHolder) controller).mmceaddition$virtualHatches();
            if (cached != null) return cached;
        }
        return findHatches(controller);
    }

    /** MachineRecipe#parallelized 的反射句柄（MMCE 未提供 setter）。 */
    private static Field recipeParallelizedField;

    private VirtualParallelManager() {
    }

    /**
     * 机器注册/重载入口：打开并行开关并抬高机器级上限（兜底 MMCE 内部可能的二次钳制）。
     */
    public static void onMachinesRegistered(Collection<DynamicMachine> machines) {
        if (!MMCEAdditionConfig.enableVirtualParallel || machines == null) {
            return;
        }
        int hedge = Math.min(Math.max(1, MMCEAdditionConfig.virtualParallelCap), MACHINE_CAP_HEDGE);
        for (DynamicMachine machine : machines) {
            if (machine == null || MachineMaterialAnalyzer.isBlacklisted(machine)) {
                continue;
            }
            try {
                machine.setParallelizable(true);
                if (machine.getMaxParallelism() < hedge) {
                    machine.setMaxParallelism(hedge);
                }
                ensureRecipesParallelized(machine);
            } catch (Exception e) {
                MMCEAddition.LOGGER.error("虚拟并行: 机器 {} 初始化失败", machine.getRegistryName(), e);
            }
        }
    }

    /**
     * 计算控制器当前的虚拟并行加数（公式中的 N：最终并行 = 其他并行 × (1 + N)）。
     * <p>
     * 遍历控制器的 foundComponents，找到全部虚拟并行仓，
     * 把其中"机器数据与当前机器匹配"的 count 求和（long 累加防溢出），
     * 钳制到配置的全局上限。无仓室或无匹配数据时返回 0（不放大）。
     * <p>
     * 每次调用实时计算，仓室存取/结构变化天然即时生效，无需缓存失效通道。
     * 可在异步配方搜索线程调用：只读地图与物品 NBT，异常时保守返回 0。
     */
    public static int computeVirtualFactor(TileMultiblockMachineController controller) {
        if (!MMCEAdditionConfig.enableVirtualParallel) {
            return 0;
        }
        DynamicMachine machine = controller.getFoundMachine();
        if (machine == null || MachineMaterialAnalyzer.isBlacklisted(machine)) {
            return 0;
        }
        int cap = Math.max(1, MMCEAdditionConfig.virtualParallelCap);
        try {
            TileVirtualParallelHatch[] hatches = hatches(controller);
            if (hatches.length == 0) return 0;
            String machineName = machine.getRegistryName().toString();
            long sum = 0;
            for (TileVirtualParallelHatch hatch : hatches) {
                if (!hatch.isInvalid()) sum += matchParallelism(hatch, machineName, machine);
                if (sum >= cap) {
                    return cap;
                }
            }
            return (int) Math.min(sum, cap);
        } catch (Exception e) {
            // 异步线程与主线程并发读写集合的极端情况：保守不放大
            return 0;
        }
    }

    /** 单个 Tile 的并行贡献：是虚拟并行仓且数据匹配时返回有效并行度，否则 0。 */
    private static long matchParallelism(TileEntity tile, String machineName, DynamicMachine machine) {
        if (!(tile instanceof TileVirtualParallelHatch)) {
            return 0;
        }
        ItemStack data = ((TileVirtualParallelHatch) tile).getDataStack();
        if (data.isEmpty() || !machineName.equals(ItemMachineData.getMachineName(data))) {
            return 0;
        }
        return effectiveParallelism(machine, data);
    }

    /**
     * 单份机器数据的有效并行贡献：
     * 记录了升级时 N = Σ(升级数量 × 升级并行度)（替代机器数量）；
     * 并行度优先取装配时的快照（免疫 /mm reload 后自动命名漂移），
     * 无快照的旧数据回退到按名称实时查询迁移授权表；
     * 无升级记录时 N = 内部存储的机器数量（向后兼容）。
     * 非并行类升级对 N 贡献 0；其中产出类（输出乘法）modifier 不生效，
     * 速度/能耗等其余 modifier 由 {@code DynamicMachineMixin} 每种注入一次。
     */
    public static long effectiveParallelism(DynamicMachine machine, ItemStack data) {
        if (!ItemMachineData.hasUpgrades(data)) return ItemMachineData.getCount(data);
        long sum = 0;
        for (String name : ItemMachineData.upgradeNames(data)) {
            int count = ItemMachineData.upgradeCount(data, name);
            if (count <= 0) continue;
            int parallelism = ItemMachineData.getUpgradeParallelism(data, name);
            if (parallelism <= 0) {
                parallelism = com.github.aeddddd.mmceaddition.parallel.FakeParallelMigrator
                        .parallelismFor(machine, name);
            }
            if (parallelism <= 0) continue;
            sum += (long) count * parallelism;
            if (sum >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return sum;
    }

    /**
     * 强制打开该机器所有配方的并行开关（幂等，可反复调用直到配方加载完成）。
     */
    public static void ensureRecipesParallelized(DynamicMachine machine) {
        if (machine == null) {
            return;
        }
        synchronized (FORCED_RECIPES) {
            if (FORCED_RECIPES.contains(machine)) {
                return;
            }
            if (forceRecipesParallelized(machine) > 0) {
                FORCED_RECIPES.add(machine);
            }
        }
    }

    private static int forceRecipesParallelized(DynamicMachine machine) {
        int flagged = 0;
        try {
            if (recipeParallelizedField == null) {
                recipeParallelizedField = MachineRecipe.class.getDeclaredField("parallelized");
                recipeParallelizedField.setAccessible(true);
            }
            for (MachineRecipe recipe : machine.getAvailableRecipes()) {
                recipeParallelizedField.setBoolean(recipe, true);
                flagged++;
            }
        } catch (Exception e) {
            MMCEAddition.LOGGER.warn("虚拟并行: 无法设置机器 {} 的配方并行标志", machine.getRegistryName(), e);
        }
        return flagged;
    }
}
