package com.github.aeddddd.mmceaddition.manager;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OutputBackoffTest {
    private final OutputQueue<Integer> queue = new OutputQueue<>();

    private void enqueue(int tile) {
        queue.register(tile);
        queue.offer(tile);
    }

    @Test void rejectedTileBacksOffWithoutBeingWokenByFallbackScans() {
        enqueue(1);
        List<Integer> attempts = new ArrayList<>();
        for (int cycle = 1; cycle <= 24; cycle++) {
            for (int tick = 0; tick < 100; tick++) queue.rescan(tile -> true);
            for (int tile : queue.drain(1, 8)) {
                attempts.add(cycle);
                queue.complete(tile, true, false);
            }
            assertEquals(1, queue.backlog());
        }
        assertEquals(Arrays.asList(1, 2, 4, 8, 16, 24), attempts);
    }

    @Test void delayedTileDoesNotConsumeBudgetAndCanBeWokenOrUnloaded() {
        enqueue(1);
        for (int i = 0; i < 2; i++) queue.complete(queue.drain(1, 8).get(0), true, false);
        enqueue(2);
        assertEquals(Collections.singletonList(2), queue.drain(1, 8));
        queue.offer(1);
        assertEquals(Collections.singletonList(1), queue.drain(1, 8));
        queue.complete(1, true, false);
        queue.complete(queue.drain(1, 8).get(0), true, false);
        queue.unregister(1);
        for (int i = 0; i < 10; ++i) assertTrue(queue.drain(0, 8).isEmpty());
        assertEquals(0, queue.backlog());
    }

    @Test void progressOrConcurrentNotificationResetsDelay() {
        enqueue(1);
        for (int i = 0; i < 12; i++) {
            assertEquals(Collections.singletonList(1), queue.drain(1, 8));
            if (i % 4 == 1) queue.offer(1);
            queue.complete(1, true, i % 4 == 3);
        }
        queue.complete(queue.drain(1, 8).get(0), true, false);
        queue.complete(queue.drain(1, 8).get(0), true, false);
        assertEquals(Collections.singletonList(1), queue.drain(1, 0));
        queue.complete(1, false, false);
        assertEquals(0, queue.backlog());
    }
}
