package com.github.aeddddd.mmceaddition.virtual;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class UpgradeLookupTest extends MinecraftBootstrap {
    @Test void changingUpgradesIsVisibleWithoutRebuildingTheMachine() {
        ItemStack data = stack(Items.STICK, 1);
        ItemMachineData.setCount(data, 7);
        assertEquals(7, VirtualParallelManager.effectiveParallelism(null, data));
        ItemMachineData.addUpgrades(data, Collections.singletonMap("tier", 3));
        ItemMachineData.addUpgradeParallelism(data, Collections.singletonMap("tier", 8));
        assertEquals(24, VirtualParallelManager.effectiveParallelism(null, data));
        assertThrows(UnsupportedOperationException.class, () -> ItemMachineData.upgradeNames(data).clear());
        ItemMachineData.addUpgrades(data, Collections.singletonMap("tier", 1));
        assertEquals(32, VirtualParallelManager.effectiveParallelism(null, data));
        ItemMachineData.clearUpgrades(data);
        assertEquals(7, VirtualParallelManager.effectiveParallelism(null, data));
    }
}
