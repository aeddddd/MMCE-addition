package com.github.aeddddd.mmceaddition.util;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import net.minecraft.init.Items;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BufferReservationTest extends MinecraftBootstrap {
    @Test void partialReturnAndReentryKeepTheVisibleSlot() {
        LongItemBuffer b = new LongItemBuffer();
        LongInputItemHandler h = new LongInputItemHandler(b);
        ItemVariant v = variantOf(Items.COAL);
        h.insertItem(0, stack(Items.COAL, 40), false);
        assertEquals(25, h.transfer(v, 40, offered -> {
            assertEquals(40, offered);
            assertTrue(h.getStackInSlot(0).isEmpty());
            assertTrue(h.extractItem(0, 1, false).isEmpty());
            assertEquals(0, h.extract(v, 40));
            assertTrue(h.copy().getStackInSlot(0).isEmpty());
            assertEquals(0, h.transfer(v, 40, ignored -> fail()));
            assertTrue(h.insertItem(0, stack(Items.COAL, 5), false).isEmpty());
            return 25;
        }));
        assertEquals(20, h.getStackInSlot(0).getCount());
        assertThrows(IllegalStateException.class, () -> h.transfer(v, 20, offered -> {
            throw new IllegalStateException();
        }));
        assertEquals(20, h.extract(v, 20));
        assertTrue(h.getStackInSlot(0).isEmpty());
    }

    @Test void rejectedTransferPreservesSlotEvenWhenAnObserverReadsIt() {
        LongInputItemHandler h = new LongInputItemHandler(new LongItemBuffer());
        h.insertItem(7, stack(Items.COAL, 12), false);
        assertEquals(0, h.transfer(variantOf(Items.COAL), 12, count -> {
            assertTrue(h.getStackInSlot(7).isEmpty());
            return 0;
        }));
        assertEquals(12, h.getStackInSlot(7).getCount());
    }
}
