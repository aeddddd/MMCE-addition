package com.github.aeddddd.mmceaddition.network;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import com.github.aeddddd.mmceaddition.gui.ContainerBufferView;
import com.github.aeddddd.mmceaddition.manager.HatchAdminManager;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class GuiPacketTest extends MinecraftBootstrap {
    private static <T extends IMessage> T roundTrip(T original, T decoded) {
        ByteBuf data = Unpooled.buffer(), copy = Unpooled.buffer();
        try {
            original.toBytes(data);
            decoded.fromBytes(data.duplicate());
            decoded.toBytes(copy);
            assertEquals(data, copy);
            return decoded;
        } finally {
            data.release();
            copy.release();
        }
    }

    @Test void adminScopeAndSelectionSurviveRoundTrip() {
        PktHatchAdminSync sync = new PktHatchAdminSync();
        sync.viewId = 1L << 44;
        sync.dimension = -1;
        sync.mask = 65537;
        sync.order = HatchAdminManager.SORT_TICK_TIME;
        sync.filter = HatchAdminManager.NET_OFFLINE;
        sync.profilerNanosHistory = new long[]{1, Long.MAX_VALUE};
        sync.inputStats[4] = Long.MAX_VALUE;
        PktHatchAdminSync copy = roundTrip(sync, new PktHatchAdminSync());
        assertArrayEquals(sync.inputStats, copy.inputStats);
        assertEquals(sync.viewId, copy.viewId);
        assertEquals(sync.mask, copy.mask);
        assertEquals(sync.filter, copy.filter);
        for (int selected : new int[]{-1, 0, 511}) {
            PktHatchAdminAction action = new PktHatchAdminAction(PktHatchAdminAction.ACTION_CLEAR_BUFFERS, sync.viewId, selected);
            PktHatchAdminAction received = roundTrip(action, new PktHatchAdminAction());
            assertEquals(selected, received.selected);
            assertEquals(sync.viewId, received.viewId);
        }
    }

    @Test void selectedPatternAndTaggedFluidsSurviveRoundTrip() {
        PktPatternStatus status = new PktPatternStatus();
        status.window = 23;
        status.slot = 359;
        status.parallel = Integer.MAX_VALUE;
        status.recipe = "example:test";
        status.error = "缺少催化剂";
        status.elapsed = 123;
        status.running = true;
        assertEquals(359, roundTrip(status, new PktPatternStatus()).slot);
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setInteger("grade", 12);
        String[] names = {"water"};
        long[] counts = {Long.MAX_VALUE};
        net.minecraft.nbt.NBTTagCompound[] tags = {tag};
        roundTrip(new PktMEPatternAssemblyFluidBuffers(1, names, counts, names, counts).withTags(tags, tags),
                new PktMEPatternAssemblyFluidBuffers());
        com.github.aeddddd.mmceaddition.util.FluidVariant key = new com.github.aeddddd.mmceaddition.util.FluidVariant(
                net.minecraftforge.fluids.FluidRegistry.WATER, tag);
        roundTrip(new PktBufferViewSync(1, 123, 0, 1, 0,
                Collections.singletonList(ContainerBufferView.Entry.fluid(key, Long.MAX_VALUE))), new PktBufferViewSync());
    }

    @Test void bufferWindowAndLargeFluidListRoundTrip() {
        int id = 53;
        BlockPos pos = new BlockPos(-45, 77, 98);
        roundTrip(new PktBufferViewClick(pos, id, Long.MAX_VALUE, 35, 1, true), new PktBufferViewClick());
        roundTrip(new PktBufferViewSync(id, 3435L, 9, 37, 1L << 45,
                Collections.singletonList(ContainerBufferView.Entry.clientFluid(net.minecraftforge.fluids.FluidRegistry.WATER, Long.MAX_VALUE))),
                new PktBufferViewSync());
        String[] names = new String[256];
        Arrays.fill(names, "water");
        roundTrip(new PktMEPatternAssemblyFluidBuffers(id, names, new long[256], names, new long[256]),
                new PktMEPatternAssemblyFluidBuffers());
        roundTrip(new PktMEPatternAssemblyBufferCounts(id, new long[36]), new PktMEPatternAssemblyBufferCounts());
        roundTrip(new PktVirtualAssemblerCounts(id, new int[18]), new PktVirtualAssemblerCounts());
        roundTrip(new PktMEPatternAssemblySelect(35, pos, id), new PktMEPatternAssemblySelect());
        roundTrip(new PktMEPatternAssemblyScroll(12, pos, id), new PktMEPatternAssemblyScroll());
        roundTrip(new PktMEPatternAssemblyReturn(pos, id), new PktMEPatternAssemblyReturn());
        roundTrip(new PktBufferViewReturn(pos, id), new PktBufferViewReturn());
        roundTrip(new PktBufferViewScroll(pos, id, 18), new PktBufferViewScroll());
        roundTrip(new PktVirtualAssemblerSelect(pos, id, "modularmachinery:test"), new PktVirtualAssemblerSelect());
        roundTrip(new PktVirtualAssemblerScroll(pos, id, 9), new PktVirtualAssemblerScroll());
        roundTrip(new PktVirtualAssemble(pos, id, true), new PktVirtualAssemble());
    }
}
