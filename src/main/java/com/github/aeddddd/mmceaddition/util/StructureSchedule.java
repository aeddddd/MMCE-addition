package com.github.aeddddd.mmceaddition.util;

import net.minecraft.util.math.BlockPos;

/** 同时加载的控制器常排成等间距阵列，混合三个坐标，避免间距和检查周期有公因数。 */
public final class StructureSchedule {
    private StructureSchedule() {}

    public static int shift(int tick, BlockPos pos) {
        int h = pos.getX() * 73428767 ^ pos.getZ() * 912931 ^ pos.getY() * 19349663;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        return tick + ((h ^ (h >>> 15)) & 0xffff);
    }
}
