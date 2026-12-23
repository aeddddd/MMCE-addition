package com.github.aeddddd.mmceaddition.util;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class StructureScheduleTest {
    @Test void regularArraysKeepTheirPeriodButAvoidSimultaneousChecks() {
        for (int period : new int[]{30, 50, 100, 150}) {
            int[] bins = new int[period];
            for (int i = 0; i < 3000; i++) {
                BlockPos pos = new BlockPos((i % 60 - 30) * 16, 64, (i / 60 - 25) * 16);
                int first = Math.floorMod(-StructureSchedule.shift(0, pos), period);
                bins[first]++;
                assertEquals(0, StructureSchedule.shift(first, pos) % period);
                assertEquals(0, StructureSchedule.shift(first + period, pos) % period);
            }
            assertEquals(3000, Arrays.stream(bins).sum());
            assertTrue(Arrays.stream(bins).max().getAsInt() < 3 * 3000 / period);
        }
    }
}
