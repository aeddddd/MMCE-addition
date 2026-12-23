package com.github.aeddddd.mmceaddition.manager;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MEInputManagerTest {
    @Test void delayIsBoundedAndProgressWakesTheBus() {
        int delay = 0;
        for (int expected : new int[]{10, 20, 40, 80, 80}) {
            delay = MEInputManager.delay(delay, false, 80);
            assertEquals(expected, delay);
        }
        assertEquals(10, MEInputManager.delay(delay, true, 80));
        assertEquals(10, MEInputManager.delay(delay, false, 10));
    }
}
