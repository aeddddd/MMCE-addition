package com.github.aeddddd.mmceaddition.virtual;

import com.github.aeddddd.mmceaddition.MMCEAddition;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.MachineRegistry;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

/**
 * 机器数据物品。
 * <p>
 * 由虚拟装配台消耗材料产出，NBT 记录：
 * <ul>
 *   <li>{@code machine}：MMCE 机器注册名（如 modularmachinery:xxx）</li>
 *   <li>{@code count}：内部存储的该种多方块机器数量（int 上限）</li>
 * </ul>
 * 放入对应多方块机器的虚拟并行仓后，按 count 提供独立乘区并行度。
 * 不进入创造物品栏，只能通过虚拟装配台获得。
 */
public class ItemMachineData extends Item {

    private static final String TAG_MACHINE = "machine";
    private static final String TAG_COUNT = "count";
    /** 升级记录：modifier 名 → 数量（装配时缓存槽中的升级方块替换式载入）。 */
    private static final String TAG_UPGRADES = "upgrades";
    /** 升级并行度快照：modifier 名 → 装配时解析的迁移并行度（免疫 reload 后自动命名漂移）。 */
    private static final String TAG_UPGRADE_PARALLELISM = "upgradeParallelism";

    public ItemMachineData() {
        setTranslationKey(MMCEAddition.MODID + ".machine_data");
        setRegistryName(MMCEAddition.MODID, "machine_data");
        // 堆叠语义与内部 count 冲突，固定不可堆叠
        setMaxStackSize(1);
    }

    /**
     * 创建一份机器数据。
     *
     * @param machineName 机器注册名（modid:path）
     * @param count       内部存储的机器数量
     */
    @Nonnull
    public static ItemStack createStack(String machineName, int count) {
        ItemStack stack = new ItemStack(RegistryHandlerHolder.MACHINE_DATA);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString(TAG_MACHINE, machineName);
        tag.setInteger(TAG_COUNT, Math.max(1, count));
        stack.setTagCompound(tag);
        return stack;
    }

    /**
     * 读取机器注册名；无数据时返回 null。
     */
    @Nullable
    public static String getMachineName(@Nonnull ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(TAG_MACHINE)) {
            return null;
        }
        return tag.getString(TAG_MACHINE);
    }

    /**
     * 读取内部存储的机器数量；无数据时返回 0。
     */
    public static int getCount(@Nonnull ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(TAG_COUNT)) {
            return 0;
        }
        return tag.getInteger(TAG_COUNT);
    }

    /**
     * 读取升级记录（modifier 名 → 数量）；无记录时返回空 map。
     */
    @Nonnull
    public static java.util.Map<String, Integer> getUpgrades(@Nonnull ItemStack stack) {
        java.util.Map<String, Integer> result = new java.util.LinkedHashMap<>();
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(TAG_UPGRADES)) {
            return result;
        }
        NBTTagCompound upgrades = tag.getCompoundTag(TAG_UPGRADES);
        for (String key : upgrades.getKeySet()) {
            result.put(key, upgrades.getInteger(key));
        }
        return result;
    }

    /**
     * 合并写入升级记录（数量相加）。
     */
    public static void addUpgrades(@Nonnull ItemStack stack, @Nonnull java.util.Map<String, Integer> toAdd) {
        if (toAdd.isEmpty()) {
            return;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        NBTTagCompound upgrades = tag.getCompoundTag(TAG_UPGRADES);
        for (java.util.Map.Entry<String, Integer> entry : toAdd.entrySet()) {
            long merged = (long) upgrades.getInteger(entry.getKey()) + entry.getValue();
            upgrades.setInteger(entry.getKey(), (int) Math.min(merged, Integer.MAX_VALUE));
        }
        tag.setTag(TAG_UPGRADES, upgrades);
    }

    /**
     * 是否记录了升级（记录存在时，x(1+N) 的 N = Σ升级贡献，替代机器数量）。
     */
    public static boolean hasUpgrades(@Nonnull ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag != null && tag.hasKey(TAG_UPGRADES) && !tag.getCompoundTag(TAG_UPGRADES).isEmpty();
    }

    /** 热路径只遍历升级名，不为每个候选配方复制升级表。返回视图不能用于修改 NBT。 */
    public static java.util.Set<String> upgradeNames(@Nonnull ItemStack stack) {
        if (!hasUpgrades(stack)) return java.util.Collections.emptySet();
        return java.util.Collections.unmodifiableSet(stack.getTagCompound().getCompoundTag(TAG_UPGRADES).getKeySet());
    }

    static int upgradeCount(ItemStack stack, String name) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null ? 0 : tag.getCompoundTag(TAG_UPGRADES).getInteger(name);
    }

    /**
     * 清空升级记录与并行度快照（保留机器名与内部存储数量）。
     * 机器数据单独放入合成台进行一次合成即可触发，见 RecipeMachineDataClearUpgrades。
     */
    public static void clearUpgrades(@Nonnull ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            return;
        }
        tag.removeTag(TAG_UPGRADES);
        tag.removeTag(TAG_UPGRADE_PARALLELISM);
    }

    /**
     * 合并写入升级并行度快照（同名取最大值）。
     */
    public static void addUpgradeParallelism(@Nonnull ItemStack stack, @Nonnull java.util.Map<String, Integer> snapshot) {
        if (snapshot.isEmpty()) {
            return;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        NBTTagCompound map = tag.getCompoundTag(TAG_UPGRADE_PARALLELISM);
        for (java.util.Map.Entry<String, Integer> entry : snapshot.entrySet()) {
            map.setInteger(entry.getKey(), Math.max(map.getInteger(entry.getKey()), entry.getValue()));
        }
        tag.setTag(TAG_UPGRADE_PARALLELISM, map);
    }

    /**
     * 读取某升级在装配时快照的并行度；未快照（旧数据）返回 0。
     */
    public static int getUpgradeParallelism(@Nonnull ItemStack stack, @Nonnull String modifierName) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(TAG_UPGRADE_PARALLELISM)) {
            return 0;
        }
        return tag.getCompoundTag(TAG_UPGRADE_PARALLELISM).getInteger(modifierName);
    }

    /**
     * 读取整份升级并行度快照（modifier 名 → 并行度）；无快照返回空 map。
     */
    @Nonnull
    public static java.util.Map<String, Integer> getUpgradeParallelismMap(@Nonnull ItemStack stack) {
        java.util.Map<String, Integer> result = new java.util.LinkedHashMap<>();
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(TAG_UPGRADE_PARALLELISM)) {
            return result;
        }
        NBTTagCompound map = tag.getCompoundTag(TAG_UPGRADE_PARALLELISM);
        for (String key : map.getKeySet()) {
            result.put(key, map.getInteger(key));
        }
        return result;
    }
    /**
     * 设置内部存储的机器数量（钳制到 [1, Integer.MAX_VALUE]）。
     */
    public static void setCount(@Nonnull ItemStack stack, int count) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        tag.setInteger(TAG_COUNT, Math.max(1, count));
    }

    /**
     * 按机器注册名解析机器对象；未找到时返回 null。
     */
    @Nullable
    public static DynamicMachine resolveMachine(@Nullable String machineName) {
        if (machineName == null) {
            return null;
        }
        return MachineRegistry.getRegistry().getMachine(new ResourceLocation(machineName));
    }

    /**
     * 取机器的显示名（解析失败时退回注册名原文）。
     * <p>
     * 部分 MMCE 分支/版本的 {@code AbstractMachine} 没有 getLocalizedName，
     * 直接调用会在排序/渲染显示名时抛 NoSuchMethodError 崩服务端，
     * 这里对链接错误做兜底，缺失时退回注册名原文。
     */
    @Nonnull
    public static String machineDisplayName(@Nullable String machineName) {
        if (machineName == null) {
            return "?";
        }
        try {
            DynamicMachine machine = resolveMachine(machineName);
            if (machine != null) {
                String localized = machine.getLocalizedName();
                if (localized != null && !localized.isEmpty()) {
                    return localized;
                }
            }
        } catch (Throwable ignored) {
            // NoSuchMethodError 等链接错误：当前 MMCE 版本无此 API，退回注册名
        }
        return machineName;
    }

    @Nonnull
    @Override
    public String getItemStackDisplayName(@Nonnull ItemStack stack) {
        String machineName = getMachineName(stack);
        // 服务端安全的翻译接口（本类不涉及客户端专有类）
        String base = net.minecraft.util.text.translation.I18n.translateToLocal("item.mmceaddition.machine_data.name");
        if (machineName == null) {
            return base;
        }
        return net.minecraft.util.text.translation.I18n.translateToLocalFormatted(
                "item.mmceaddition.machine_data.named", base, machineDisplayName(machineName));
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addInformation(@Nonnull ItemStack stack, @Nullable World world, @Nonnull List<String> tooltip, @Nonnull ITooltipFlag flag) {
        String machineName = getMachineName(stack);
        if (machineName != null) {
            tooltip.add(I18n.format("tooltip.mmceaddition.machine_data.machine", machineDisplayName(machineName)));
            tooltip.add(I18n.format("tooltip.mmceaddition.machine_data.count", getCount(stack)));
        }
        // 升级记录明细：modifier 名 ×数量
        java.util.Map<String, Integer> upgrades = getUpgrades(stack);
        if (!upgrades.isEmpty()) {
            tooltip.add(I18n.format("tooltip.mmceaddition.machine_data.upgrades"));
            int shown = 0;
            for (java.util.Map.Entry<String, Integer> entry : upgrades.entrySet()) {
                if (shown++ >= 6) {
                    tooltip.add(I18n.format("tooltip.mmceaddition.machine_data.upgrades_more", upgrades.size() - 6));
                    break;
                }
                tooltip.add("  §7" + entry.getKey() + " §ex" + entry.getValue());
            }
            tooltip.add(I18n.format("tooltip.mmceaddition.machine_data.clear_hint"));
        }
        tooltip.add(I18n.format("tooltip.mmceaddition.machine_data.usage"));
    }

    /**
     * 客户端染色：按机器注册名 hash 生成稳定色调，同机器同色、不同机器可区分。
     * 叠加层为白色电路走线贴图，染色乘法生效。
     */
    public static int tintFor(@Nullable String machineName) {
        if (machineName == null) {
            return 0xFFFFFFFF;
        }
        int hash = machineName.hashCode();
        float hue = (hash & 0xFFFF) / 65535.0f;
        // 高饱和高亮度，保证染色后电路走线清晰可辨
        return java.awt.Color.HSBtoRGB(hue, 0.75f, 1.0f) | 0xFF000000;
    }

    /**
     * 延迟初始化持有者：避免 ItemMachineData 类加载早于 RegistryHandler 静态实例创建。
     */
    private static final class RegistryHandlerHolder {
        private static final Item MACHINE_DATA = com.github.aeddddd.mmceaddition.RegistryHandler.MACHINE_DATA;
    }
}
