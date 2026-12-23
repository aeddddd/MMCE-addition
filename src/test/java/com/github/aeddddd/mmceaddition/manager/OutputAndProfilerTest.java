package com.github.aeddddd.mmceaddition.manager;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import net.minecraft.tileentity.TileEntity;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class OutputAndProfilerTest extends MinecraftBootstrap {
    @Test void retriesCannotStarveLaterTilesOrLoseNewNotifications() {
        OutputQueue<Integer> q = new OutputQueue<>();
        for (int i = 0; i < 5; i++) { q.register(i); q.offer(i); q.offer(i); }
        assertEquals(5, q.backlog());
        assertEquals(Arrays.asList(0, 1), q.drain(2));
        q.offer(0);
        q.offer(1);
        assertEquals(Arrays.asList(2, 3), q.drain(2));
        q.unregister(1);
        q.offer(1);
        assertEquals(Arrays.asList(4, 0), q.drain(0));
        q.offer(0);
        assertEquals(Collections.singletonList(0), q.drain(0));
        q.clear();
        assertEquals(0, q.size());
    }

    @Test void fallbackScanIsSpreadAcrossTicks() {
        OutputQueue<Integer> q = new OutputQueue<>();
        for (int i = 0; i < 200; i++) q.register(i);
        q.rescan(i -> true);
        assertEquals(2, q.backlog());
        for (int tick = 1; tick < 100; tick++) q.rescan(i -> true);
        assertEquals(200, q.backlog());
    }

    @Test void historyAndTileStatisticsResetTogether() throws Exception {
        HatchProfiler h = HatchProfiler.INSTANCE;
        TileEntity tile = new TileEntity() {};
        h.setEnabled(true);
        try {
            h.record(tile, 1234);
            java.lang.reflect.Field clock = HatchProfiler.class.getDeclaredField("secondStartMs");
            clock.setAccessible(true);
            clock.setLong(h, System.currentTimeMillis() - 2000);
            h.onServerTick();
            assertEquals(1234, Arrays.stream(h.historySecondNanosChronological()).sum());
            assertEquals(1234, h.avgNanos(tile));
            h.begin(0);
            h.setEnabled(false);
            h.setEnabled(true);
            assertEquals(0, h.avgNanos(tile));
            assertEquals(0, Arrays.stream(h.historySecondNanosChronological()).sum());
            assertEquals(0, Arrays.stream(h.historySecondCallsChronological()).sum());
            assertEquals(-1, h.end(0));
        } finally { h.setEnabled(false); }
    }

    @Test void onlineFilterExcludesUnconnectedHatches() {
        assertFalse(HatchAdminManager.matchesNetwork(HatchAdminManager.NET_ONLINE, 0));
        assertFalse(HatchAdminManager.matchesNetwork(HatchAdminManager.NET_OFFLINE, -1));
        assertTrue(HatchAdminManager.matchesNetwork(HatchAdminManager.NET_ALL, -1));
        assertTrue(HatchAdminManager.matchesNetwork(HatchAdminManager.NET_ONLINE, 1));
    }
}
