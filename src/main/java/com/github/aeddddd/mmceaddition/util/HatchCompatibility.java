package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MMCEAddition;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import hellfirepvp.modularmachinery.common.util.IBlockStateDescriptor;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.ResourceLocation;

import java.util.List;

/** 多方块结构兼容：先确定实际仓室可替换的类别，再寻找第一个符合的候选方块。 */
public final class HatchCompatibility {
    private static final int ITEM = 1;
    private static final int FLUID = 2;
    private static final int ENERGY_INPUT = 4;
    private static final int ENERGY_OUTPUT = 8;
    private static final int PATTERN = 16;

    private HatchCompatibility() {}

    public static boolean matches(ResourceLocation actual, List<IBlockStateDescriptor> descriptors) {
        if (actual == null || !MMCEAddition.MODID.equals(actual.getNamespace())) return false;
        int allowed = replacements(actual.getPath());
        if (allowed == 0 || descriptors == null) return false;

        // MMCE 可在装配结构时追加候选，不跨调用缓存列表或结果。同一方块的连续
        // 多个 meta 只需分类一次，因为兼容规则只看方块注册名。
        Block previous = null;
        for (int i = 0, size = descriptors.size(); i < size; i++) {
            IBlockStateDescriptor descriptor = descriptors.get(i);
            if (descriptor == null) continue;
            List<IBlockState> states = descriptor.getApplicable();
            if (states == null) continue;
            for (int j = 0, n = states.size(); j < n; j++) {
                IBlockState state = states.get(j);
                if (state == null) continue;
                Block block = state.getBlock();
                if (block == previous) continue;
                previous = block;
                if ((allowed & category(block.getRegistryName())) != 0) return true;
            }
        }
        return false;
    }

    static int replacements(String path) {
        switch (path) {
            case "me_async_item_output_bus":
                return MMCEAdditionConfig.enableMEItemBusCompat ? ITEM : 0;
            case "me_async_fluid_output_hatch":
                return MMCEAdditionConfig.enableMEFluidBusCompat ? FLUID : 0;
            case "me_pattern_assembly":
                return MMCEAdditionConfig.enableMEPatternAssemblyCompat ? ITEM | FLUID | ENERGY_INPUT | PATTERN : 0;
            case "me_output_assembly":
                return MMCEAdditionConfig.enableMEOutputAssemblyCompat ? ITEM | FLUID | ENERGY_INPUT | ENERGY_OUTPUT : 0;
            case "input_assembly":
                return MMCEAdditionConfig.enableInputAssemblyCompat ? ITEM | FLUID : 0;
            case "virtual_parallel_hatch":
                return MMCEAdditionConfig.enableVirtualHatchCompat ? ITEM | FLUID | ENERGY_INPUT | ENERGY_OUTPUT | PATTERN : 0;
            default:
                return 0;
        }
    }

    static int category(ResourceLocation id) {
        if (id == null || !"modularmachinery".equals(id.getNamespace())) return 0;
        String path = id.getPath();
        switch (path) {
            case "blockmeiteminputbus":
            case "blockmeitemoutputbus":
            case "blockinputbus":
            case "blockoutputbus":
                return ITEM;
            case "blockmefluidinputbus":
            case "blockmefluidoutputbus":
            case "blockfluidinputhatch":
            case "blockfluidoutputhatch":
                return FLUID;
            case "blockenergyinputhatch": return ENERGY_INPUT;
            case "blockenergyoutputhatch": return ENERGY_OUTPUT;
            case "blockmepatternprovider": return PATTERN;
            default:
                if (path.startsWith("blockinputbus_") || path.startsWith("blockoutputbus_")) return ITEM;
                if (path.startsWith("blockfluidinputhatch_") || path.startsWith("blockfluidoutputhatch_")) return FLUID;
                if (path.startsWith("blockenergyinputhatch_")) return ENERGY_INPUT;
                if (path.startsWith("blockenergyoutputhatch_")) return ENERGY_OUTPUT;
                return 0;
        }
    }
}
