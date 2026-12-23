package com.github.aeddddd.mmceaddition.gui;

import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.util.LongItemBuffer;
import com.github.aeddddd.mmceaddition.virtual.TileVirtualAssembler;
import com.mojang.authlib.GameProfile;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.inventory.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.SaveHandlerMP;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BufferInteractionTest extends MinecraftBootstrap {
    private static class TestWorld extends World {
        TestWorld() { this(false); }
        TestWorld(boolean client) {
            super(new SaveHandlerMP(), new WorldInfo(new WorldSettings(1L, GameType.SURVIVAL, false, false,
                    WorldType.DEFAULT), "test"), new WorldProviderSurface(), new Profiler(), client);
        }
        protected IChunkProvider createChunkProvider() { return null; }
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) { return false; }
        public BlockPos getSpawnPoint() { return BlockPos.ORIGIN; }
    }

    private final EntityPlayer player = new EntityPlayer(new TestWorld(), new GameProfile(UUID.randomUUID(), "test")) {
        public boolean isCreative() { return false; }
        public boolean isSpectator() { return false; }
    };

    private ContainerVirtualAssembler assembler() {
        TileVirtualAssembler tile = new TileVirtualAssembler() { @Override public void markDirty() {} };
        tile.setWorld(player.world);
        return new ContainerVirtualAssembler(tile, player);
    }

    @Test void hotbarExtractAndReturnAreConservative() {
        ContainerVirtualAssembler c = assembler();
        TileVirtualAssembler.AssemblerBufferHandler buffer = c.getOwner().getBuffer();
        buffer.insertItem(0, stack(Items.STICK, 12), false);
        c.slotClick(0, 0, ClickType.SWAP, player);
        assertTrue(buffer.getStackInSlot(0).isEmpty());
        assertEquals(12, player.inventory.getStackInSlot(0).getCount());
        c.slotClick(0, 0, ClickType.SWAP, player);
        assertTrue(player.inventory.getStackInSlot(0).isEmpty());
        assertEquals(12, buffer.getStackInSlot(0).getCount());
    }

    @Test void incompatibleHotbarItemsAreNotOverwritten() {
        ContainerVirtualAssembler c = assembler();
        c.getOwner().getBuffer().insertItem(0, stack(Items.STICK, 120), false);
        player.inventory.setInventorySlotContents(0, stack(Items.COAL, 12));
        c.slotClick(0, 0, ClickType.SWAP, player);
        assertEquals(120, c.getBufferView().getTrueCount(0));
        assertEquals(12, player.inventory.getStackInSlot(0).getCount());
        c.slotClick(0, 0, ClickType.PICKUP, player);
        assertEquals(64, player.inventory.getItemStack().getCount());
        assertEquals(56, c.getBufferView().getTrueCount(0));
        c.slotClick(0, 0, ClickType.PICKUP, player);
        assertEquals(120, c.getBufferView().getTrueCount(0));
    }

    @Test void lastPartialRowAccessibleAndPaddingRefusesInsertion() {
        int original = MMCEAdditionConfig.virtualAssemblerBufferSlots;
        try {
            MMCEAdditionConfig.virtualAssemblerBufferSlots = 28;
            ContainerVirtualAssembler c = assembler();
            c.detectAndSendChanges();
            c.setBufferScrollOffset(Integer.MAX_VALUE);
            assertEquals(18, c.getBufferScrollOffset());
            player.inventory.setInventorySlotContents(0, stack(Items.STICK, 7));
            c.slotClick(10, 0, ClickType.SWAP, player);
            assertEquals(7, player.inventory.getStackInSlot(0).getCount());
            c.slotClick(9, 0, ClickType.SWAP, player);
            assertEquals(7, c.getOwner().getBuffer().getStackInSlot(27).getCount());
        } finally {
            MMCEAdditionConfig.virtualAssemblerBufferSlots = original;
        }
    }

    private static class TestBuffer extends TileEntity implements IBufferViewProvider {
        final LongItemBuffer items = new LongItemBuffer();
        public LongItemBuffer getViewItemBuffer() { return items; }
        public void markDirty() {}
    }

    @Test void shiftDepositAndPartiallyFullBackpackConserveTheSameVariant() {
        TestBuffer tile = new TestBuffer();
        tile.setWorld(player.world);
        ContainerBufferView view = new ContainerBufferView(tile, player);
        player.inventory.setInventorySlotContents(9, taggedStack(Items.STICK, 7, 55));
        assertTrue(view.slotClick(0, 0, ClickType.QUICK_MOVE, player).isEmpty());
        assertTrue(player.inventory.getStackInSlot(9).isEmpty());
        assertEquals(55, tile.items.getAmount(taggedVariant(Items.STICK, 7)));
        for (int i = 0; i < 36; i++) player.inventory.setInventorySlotContents(i, stack(Items.COAL, 64));
        view.detectAndSendChanges();
        view.handleCellClick(view.getWindowRevision(), 0, 0, true, player);
        assertEquals(55, tile.items.getAmount(taggedVariant(Items.STICK, 7)));
        player.inventory.setInventorySlotContents(12, taggedStack(Items.STICK, 7, 61));
        view.detectAndSendChanges();
        view.handleCellClick(view.getWindowRevision(), 0, 0, true, player);
        assertEquals(64, player.inventory.getStackInSlot(12).getCount());
        assertEquals(52, tile.items.getAmount(taggedVariant(Items.STICK, 7)));
        assertTrue(player.inventory.getItemStack().isEmpty());
    }

    @Test void staleReadOnlyStackCannotGrowCursorByMoreThanActuallyTaken() {
        ItemStackHandler handler = new ItemStackHandler(1) {
            @Override public ItemStack getStackInSlot(int slot) { return stack(Items.STICK, 12); }
        };
        handler.setStackInSlot(0, stack(Items.STICK, 3));
        player.inventory.setItemStack(stack(Items.STICK, 5));
        BufferClicks.pickup(handler, 0, player, 0);
        assertEquals(8, player.inventory.getItemStack().getCount());
        BufferClicks.pickup(handler, 0, player, 1);
        assertEquals(8, player.inventory.getItemStack().getCount());
    }

    @Test void clientCatalystWindowKeepsUnchangedSlotsAcrossSelectionChanges() {
        IItemHandlerModifiable a = ContainerMEPatternAssembly.catalystInventory(true, null);
        IItemHandlerModifiable b = ContainerMEPatternAssembly.catalystInventory(true, null);
        SlotItemHandler first = new SlotItemHandler(a, 0, 0, 0);
        SlotItemHandler second = new SlotItemHandler(a, 1, 0, 0);
        first.putStack(stack(Items.DIAMOND, 5));
        second.putStack(stack(Items.COAL, 2));
        // 两次切换都只收到发生变化的第二格，第一格应保持显示。
        second.putStack(ItemStack.EMPTY);
        second.putStack(stack(Items.STICK, 4));
        assertEquals(5, first.getStack().getCount());
        assertSame(Items.STICK, second.getStack().getItem());
        assertTrue(b.getStackInSlot(0).isEmpty());
    }

    @Test void clientCannotPredictAwayServerOwnedLargeStacks() {
        EntityPlayer client = new EntityPlayer(new TestWorld(true), new GameProfile(UUID.randomUUID(), "client")) {
            public boolean isCreative() { return false; }
            public boolean isSpectator() { return false; }
        };
        TileVirtualAssembler tile = new TileVirtualAssembler();
        tile.setWorld(client.world);
        ContainerVirtualAssembler view = new ContainerVirtualAssembler(tile, client);
        view.getBufferView().setStackInSlot(0, stack(Items.COAL, 1));
        view.getBufferView().setClientTrueCounts(new int[]{Integer.MAX_VALUE});
        client.inventory.setInventorySlotContents(0, stack(Items.COAL, 7));
        view.slotClick(0, 0, ClickType.SWAP, client);
        view.slotClick(0, 0, ClickType.PICKUP, client);
        assertEquals(7, client.inventory.getStackInSlot(0).getCount());
        assertTrue(client.inventory.getItemStack().isEmpty());
        assertEquals(Integer.MAX_VALUE, view.getBufferView().getTrueCount(0));
        assertEquals(1, view.getBufferView().getStackInSlot(0).getCount());
    }

    @Test void staleClickCannotRetargetNextItem() {
        TestBuffer tile = new TestBuffer();
        tile.setWorld(player.world);
        ContainerBufferView view = new ContainerBufferView(tile, player);
        tile.items.insert(stack(Items.COAL, 4));
        tile.items.insert(stack(Items.STICK, 4));
        view.detectAndSendChanges();
        long rev = view.getWindowRevision();
        tile.items.extract(variantOf(Items.COAL), 4);
        view.handleCellClick(rev, 0, 0, false, player);
        view.detectAndSendChanges();
        view.handleCellClick(rev, 0, 0, false, player);
        assertEquals(4, tile.items.getAmount(variantOf(Items.STICK)));
        assertTrue(player.inventory.getItemStack().isEmpty());
    }

    @Test void sameCountDifferentNbtChangesRevision() {
        TestBuffer tile = new TestBuffer();
        tile.setWorld(player.world);
        ContainerBufferView view = new ContainerBufferView(tile, player);
        tile.items.insert(taggedStack(Items.STICK, 1, 5));
        view.detectAndSendChanges();
        long rev = view.getWindowRevision();
        view.detectAndSendChanges();
        assertEquals(rev, view.getWindowRevision());
        tile.items.clear();
        tile.items.insert(taggedStack(Items.STICK, 2, 5));
        view.detectAndSendChanges();
        assertNotEquals(rev, view.getWindowRevision());
        view.handleCellClick(view.getWindowRevision(), 0, 0, false, player);
        assertEquals(2, player.inventory.getItemStack().getTagCompound().getInteger("probe"));
    }

    @Test void headerAndOutsideEdgesAreNotCells() {
        assertEquals(-1, GuiBufferView.cellAt(8, 6));
        assertEquals(-1, GuiBufferView.cellAt(6, 17));
        assertEquals(0, GuiBufferView.cellAt(7, 17));
        assertEquals(35, GuiBufferView.cellAt(168, 88));
        assertEquals(-1, GuiBufferView.cellAt(169, 89));
    }

    @Test void fullBackpackReturnsShiftClickAndPreservesLargeCount() {
        ContainerVirtualAssembler c = assembler();
        for (int i = 0; i < 36; i++) player.inventory.setInventorySlotContents(i, stack(Items.COAL, 64));
        c.getOwner().getBuffer().insertItem(0, taggedStack(Items.STICK, 3, Integer.MAX_VALUE), false);
        c.slotClick(0, 0, ClickType.QUICK_MOVE, player);
        assertEquals(Integer.MAX_VALUE, c.getBufferView().getTrueCount(0));
        player.inventory.setInventorySlotContents(9, taggedStack(Items.STICK, 3, 62));
        c.slotClick(0, 0, ClickType.QUICK_MOVE, player);
        assertEquals(64, player.inventory.getStackInSlot(9).getCount());
        assertEquals(Integer.MAX_VALUE - 2, c.getBufferView().getTrueCount(0));
    }

    @Test void restoreLastSlotWhenConfigurationShrinks() {
        int original = MMCEAdditionConfig.virtualAssemblerBufferSlots;
        try {
            MMCEAdditionConfig.virtualAssemblerBufferSlots = 28;
            ContainerVirtualAssembler c = assembler();
            c.getOwner().getBuffer().insertItem(27, taggedStack(Items.STICK, 9, Integer.MAX_VALUE), false);
            net.minecraft.nbt.NBTTagList saved = c.getOwner().getBuffer().serialize();
            MMCEAdditionConfig.virtualAssemblerBufferSlots = 27;
            TileVirtualAssembler.AssemblerBufferHandler restored = assembler().getOwner().getBuffer();
            restored.deserialize(saved);
            assertEquals(28, restored.getSlots());
            assertEquals(Integer.MAX_VALUE, restored.getStackInSlot(27).getCount());
            assertEquals(taggedVariant(Items.STICK, 9), new com.github.aeddddd.mmceaddition.util.ItemVariant(restored.getStackInSlot(27)));
        } finally { MMCEAdditionConfig.virtualAssemblerBufferSlots = original; }
    }

    @Test void oneSnapshotPerChangedBuffer() {
        class CountingBuffer extends LongItemBuffer {
            int snapshots;
            @Override public synchronized java.util.Map<com.github.aeddddd.mmceaddition.util.ItemVariant, Long> snapshot() {
                snapshots++;
                return super.snapshot();
            }
        }
        CountingBuffer buffer = new CountingBuffer();
        SelectedSlotBufferHandler.View view = new SelectedSlotBufferHandler.View();
        for (int i = 0; i < 200; i++) buffer.insert(taggedStack(Items.STICK, i, 1));
        for (int t = 0; t < 100; t++) {
            view.refresh(buffer);
            for (int i = 0; i < 36; i++) assertNotNull(view.get(i % 18));
        }
        assertEquals(1, buffer.snapshots);
        buffer.clear();
        view.refresh(buffer);
        assertNull(view.get(0));
        assertEquals(2, buffer.snapshots);
    }
}
