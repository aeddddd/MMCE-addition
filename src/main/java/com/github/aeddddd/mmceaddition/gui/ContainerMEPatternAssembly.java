package com.github.aeddddd.mmceaddition.gui;

import com.github.aeddddd.mmceaddition.util.FluidVariant;
import appeng.api.implementations.ICraftingPatternItem;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.IContainerListener;
import com.github.aeddddd.mmceaddition.network.PktPatternStatus;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.SlotItemHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * ME 样板总成容器。
 * <p>
 * 布局与 MMCE 的 ME 样板供应器 GUI（textures/gui/mepatternprovider.png，256x188 主区域）对齐：
 * <ul>
 *   <li>36 个样板槽：9x4，起始 (8, 28)，与 MMCE 一致</li>
 *   <li>玩家背包：起始 (8, 114)，快捷栏 y=172，与 MMCE 一致</li>
 *   <li>右侧缓冲面板：输入、输出各 18 槽，四列排列</li>
 *   <li>12 个催化剂槽：6x2，起始 (8, 200)，位于向下扩展的面板区域</li>
 * </ul>
 * 选中样板槽的状态保存在容器实例上（每个玩家独立），
 * 通过 window property 同步到客户端，避免了多名玩家同时打开时互相干扰。
 */
public class ContainerMEPatternAssembly extends Container {

    public static final int PATTERNS = TileMEPatternAssembly.PAGE_SIZE;
    public static final int CATALYST_SLOTS = TileMEPatternAssembly.SLOT_CATALYST_COUNT;
    public static final int BUFFER_SLOTS = SelectedSlotBufferHandler.TOTAL_SLOTS;
    public static final int PLAYER_START = PATTERNS + CATALYST_SLOTS + BUFFER_SLOTS;

    private final TileMEPatternAssembly owner;
    private final SelectedSlotBufferHandler bufferHandler;

    /** 当前选中的样板槽索引（每个容器实例独立，服务端权威）。 */
    private int selectedSlot = 0;
    public PktPatternStatus status;
    private int statusTick;

    /** 缓冲面板的滚动偏移（变体数，服务端权威；输入/输出缓冲共用）。 */
    private int bufferScrollOffset = 0;

    /** 当前选中槽缓冲的最大滚动偏移（服务端计算，window property 同步给客户端）。 */
    private int maxBufferScrollOffset = 0;

    // 客户端同步用：上次已同步的选中槽索引/滚动偏移/最大滚动偏移
    private int lastSyncedSelectedSlot = -1;
    private int lastSyncedScrollOffset = -1;
    private int lastSyncedMaxOffset = -1;

    // 服务端同步用：上次已推送的缓冲真实数量
    private final long[] lastSentBufferCounts = new long[BUFFER_SLOTS];

    public ContainerMEPatternAssembly(TileMEPatternAssembly owner, EntityPlayer player) {
        this.owner = owner;
        this.bufferHandler = new SelectedSlotBufferHandler(this);

        // 客户端只保留当前窗口，避免跨页同一位置的相同物品被增量同步跳过。
        IItemHandlerModifiable page = player.world.isRemote
                ? new net.minecraftforge.items.ItemStackHandler(PATTERNS)
                : new PatternPage(owner.getPatterns(), this::pageStart);
        for (int i = 0; i < PATTERNS; i++) {
            final int slotIndex = i;
            int x = 8 + (i % 9) * 18;
            int y = 28 + (i / 9) * 18;
            addSlotToContainer(new SlotItemHandler(page, slotIndex, x, y) {
                @Override public boolean canTakeStack(EntityPlayer player) {
                    return !owner.routing.running(pageStart() + slotIndex) && super.canTakeStack(player);
                }

                @Override
                public boolean isItemValid(ItemStack stack) {
                    return !stack.isEmpty() && stack.getItem() instanceof ICraftingPatternItem;
                }
            });
        }

        // 催化剂区与右侧缓冲区均适配 240 像素高的窗口。
        // 原版只同步发生变化的格子。即便两个样板的催化剂完全相同，客户端也必须
        // 沿用上一次显示的内容，不能改读另一个尚未同步的 Tile 槽。
        IItemHandlerModifiable catalystHandler = catalystInventory(player.world.isRemote, this);
        for (int i = 0; i < CATALYST_SLOTS; i++) {
            int x = 8 + (i % 6) * 18;
            int y = 200 + (i / 6) * 18;
            addSlotToContainer(new SlotItemHandler(catalystHandler, i, x, y) {
                @Override
                public boolean isItemValid(ItemStack stack) {
                    return !stack.isEmpty();
                }

                @Override
                public void onSlotChanged() {
                    super.onSlotChanged();
                    if (!player.world.isRemote) owner.markDirty();
                }
            });
        }

        // 右侧各四列，末行显示两个槽。
        for (int i = 0; i < BUFFER_SLOTS; i++) {
            int x = 181 + ((i % 18) % 4) * 18;
            int y = (i < 18 ? 25 : 134) + ((i % 18) / 4) * 18;
            addSlotToContainer(new BufferSlot(bufferHandler, i, x, y));
        }

        // 玩家背包：起始 (8, 114)
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 9; j++) {
                addSlotToContainer(new Slot(player.inventory, j + i * 9 + 9, 8 + j * 18, 114 + i * 18));
            }
        }

        // 玩家快捷栏
        for (int i = 0; i < 9; i++) {
            addSlotToContainer(new Slot(player.inventory, i, 8 + i * 18, 172));
        }
    }

    public TileMEPatternAssembly getOwner() {
        return owner;
    }

    static IItemHandlerModifiable catalystInventory(boolean client, ContainerMEPatternAssembly container) {
        return client ? new net.minecraftforge.items.ItemStackHandler(CATALYST_SLOTS) : new CatalystItemHandler(container);
    }

    public SelectedSlotBufferHandler getBufferHandler() {
        return bufferHandler;
    }

    public int getSelectedSlot() {
        return selectedSlot;
    }

    public int pageStart() { return selectedSlot / PATTERNS * PATTERNS; }

    static final class PatternPage implements IItemHandlerModifiable {
        private final IItemHandlerModifiable inventory;
        private final java.util.function.IntSupplier offset;

        PatternPage(IItemHandlerModifiable inventory, java.util.function.IntSupplier offset) {
            this.inventory = inventory;
            this.offset = offset;
        }

        private int index(int cell) {
            if (cell < 0 || cell >= PATTERNS) throw new IndexOutOfBoundsException();
            return offset.getAsInt() + cell;
        }

        public int getSlots() { return PATTERNS; }
        public int getSlotLimit(int cell) { return inventory.getSlotLimit(index(cell)); }
        public ItemStack getStackInSlot(int cell) { return inventory.getStackInSlot(index(cell)); }
        public void setStackInSlot(int cell, ItemStack stack) { inventory.setStackInSlot(index(cell), stack); }
        public ItemStack insertItem(int cell, ItemStack stack, boolean simulate) {
            return inventory.insertItem(index(cell), stack, simulate);
        }
        public ItemStack extractItem(int cell, int amount, boolean simulate) {
            return inventory.extractItem(index(cell), amount, simulate);
        }
    }

    /**
     * 设置当前选中的样板槽（带范围校验）。
     * 服务端由网络包处理器调用，客户端按窗口属性同步。
     */
    public void setSelectedSlot(int slot) {
        if (slot >= 0 && slot < TileMEPatternAssembly.PATTERNS) {
            if (slot != selectedSlot) status = null;
            this.selectedSlot = slot;
            // 切换槽位时回到顶部，避免沿用上一个槽的滚动位置。
            this.bufferScrollOffset = 0;
            if (owner.getWorld() != null && !owner.getWorld().isRemote) lastSyncedScrollOffset = -1;
        }
    }

    public int getBufferScrollOffset() {
        return bufferScrollOffset;
    }

    /** 设置缓冲面板滚动偏移（下限 0；上限由服务端按缓冲实际变体数钳制）。 */
    public void setBufferScrollOffset(int offset) {
        this.bufferScrollOffset = Math.min(maxBufferScrollOffset, Math.max(0, offset));
    }

    public int getMaxBufferScrollOffset() {
        return maxBufferScrollOffset;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return player.world == owner.getWorld() && !owner.isInvalid() && owner.getWorld().getTileEntity(owner.getPos()) == owner &&
                player.getDistanceSq(owner.getPos().add(0.5, 0.5, 0.5)) <= 64.0;
    }

    @Override
    public void detectAndSendChanges() {
        if (owner.getWorld() == null || owner.getWorld().isRemote) return;
        maxBufferScrollOffset = computeMaxBufferScrollOffset();
        bufferScrollOffset = Math.min(bufferScrollOffset, maxBufferScrollOffset);
        bufferHandler.refresh();
        // 先同步选中索引，再发送本次显示窗口内变化的格子。
        boolean sendStatus = lastSyncedSelectedSlot != selectedSlot || ++statusTick >= 20;
        if (lastSyncedSelectedSlot != selectedSlot) {
            for (IContainerListener listener : listeners) {
                listener.sendWindowProperty(this, 0, selectedSlot);
            }
            lastSyncedSelectedSlot = selectedSlot;
        }
        super.detectAndSendChanges();
        if (sendStatus) {
            statusTick = 0;
            PktPatternStatus packet = new PktPatternStatus(this);
            for (IContainerListener listener : listeners) {
                if (listener instanceof net.minecraft.entity.player.EntityPlayerMP)
                    com.github.aeddddd.mmceaddition.network.PacketHandler.INSTANCE.sendTo(
                            packet, (net.minecraft.entity.player.EntityPlayerMP) listener);
            }
        }

        // 滚动偏移上限随缓冲内容变化，超过上限时把偏移钳制回来并同步给客户端。
        if (lastSyncedScrollOffset != bufferScrollOffset) {
            for (IContainerListener listener : listeners) {
                listener.sendWindowProperty(this, 1, bufferScrollOffset);
            }
            lastSyncedScrollOffset = bufferScrollOffset;
        }
        if (lastSyncedMaxOffset != maxBufferScrollOffset) {
            for (IContainerListener listener : listeners) {
                listener.sendWindowProperty(this, 2, maxBufferScrollOffset);
            }
            lastSyncedMaxOffset = maxBufferScrollOffset;
        }

        // 缓冲槽的真实数量（long）无法随 ItemStack 同步（数量被钳制到 maxStackSize），
        // 变化时单独推送，供客户端绘制大数量显示。
        long[] counts = new long[BUFFER_SLOTS];
        boolean changed = false;
        for (int i = 0; i < BUFFER_SLOTS; i++) {
            counts[i] = bufferHandler.getTrueCount(i);
            if (counts[i] != lastSentBufferCounts[i]) {
                changed = true;
            }
        }
        if (changed) {
            System.arraycopy(counts, 0, lastSentBufferCounts, 0, BUFFER_SLOTS);
            com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyBufferCounts pkt =
                    new com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyBufferCounts(windowId, counts);
            for (IContainerListener listener : listeners) {
                if (listener instanceof net.minecraft.entity.player.EntityPlayerMP) {
                    com.github.aeddddd.mmceaddition.network.PacketHandler.INSTANCE.sendTo(
                            pkt, (net.minecraft.entity.player.EntityPlayerMP) listener);
                }
            }
        }

        // 流体缓冲不参与物品槽同步：按内容签名比对，变化时全量推送流体种类与真实数量
        if (owner.getWorld() != null && !owner.getWorld().isRemote) {
            PatternAssemblySlot fluidSlot = owner.getSlots()[selectedSlot];
            long inSig = fluidSlot.getInputFluidBuffer().revision();
            long outSig = fluidSlot.getOutputFluidBuffer().revision();
            if (lastFluidSlot != selectedSlot || inSig != lastFluidInSig || outSig != lastFluidOutSig) {
                lastFluidSlot = selectedSlot;
                lastFluidInSig = inSig;
                lastFluidOutSig = outSig;
                com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyFluidBuffers pkt =
                        buildFluidPacket(fluidSlot);
                for (IContainerListener listener : listeners) {
                    if (listener instanceof net.minecraft.entity.player.EntityPlayerMP) {
                        com.github.aeddddd.mmceaddition.network.PacketHandler.INSTANCE.sendTo(
                                pkt, (net.minecraft.entity.player.EntityPlayerMP) listener);
                    }
                }
            }
        }
    }

    /** 最近一次流体缓冲同步的内容签名（初始值强制首次推送）。 */
    private long lastFluidInSig = -1;
    private long lastFluidOutSig = -1;
    private int lastFluidSlot = -1;

    /** 客户端缓存：选中槽的流体缓冲（由 PktMEPatternAssemblyFluidBuffers 同步）。 */
    private final List<FluidBufferEntry> clientFluidInput = new ArrayList<>();
    private final List<FluidBufferEntry> clientFluidOutput = new ArrayList<>();

    public List<FluidBufferEntry> getClientFluidInput() {
        return clientFluidInput;
    }

    public List<FluidBufferEntry> getClientFluidOutput() {
        return clientFluidOutput;
    }

    public void setClientFluids(List<FluidBufferEntry> input, List<FluidBufferEntry> output) {
        clientFluidInput.clear();
        clientFluidInput.addAll(input);
        clientFluidOutput.clear();
        clientFluidOutput.addAll(output);
    }

    /** 流体缓冲条目：流体 + 真实数量（long，mB）。 */
    public static class FluidBufferEntry {
        public final FluidVariant variant;
        public final net.minecraftforge.fluids.Fluid fluid;
        public final long amount;

        public FluidBufferEntry(net.minecraftforge.fluids.Fluid fluid, long amount) {
            this(new FluidVariant(fluid, null), amount);
        }

        public FluidBufferEntry(FluidVariant variant, long amount) {
            this.variant = variant;
            this.fluid = variant.fluid;
            this.amount = amount;
        }
    }

    private com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyFluidBuffers buildFluidPacket(
            PatternAssemblySlot slot) {
        net.minecraft.nbt.NBTTagCompound[] inTags, outTags;
        String[] inNames;
        long[] inAmounts;
        String[] outNames;
        long[] outAmounts;
        java.util.Map<FluidVariant, Long> inMap = slot.getInputFluidBuffer().variants();
        java.util.Map<FluidVariant, Long> outMap = slot.getOutputFluidBuffer().variants();
        inNames = new String[inMap.size()];
        inTags = new net.minecraft.nbt.NBTTagCompound[inMap.size()];
        inAmounts = new long[inMap.size()];
        int i = 0;
        for (java.util.Map.Entry<FluidVariant, Long> e : inMap.entrySet()) {
            inNames[i] = e.getKey().fluid.getName();
            inTags[i] = e.getKey().stack(1).tag;
            inAmounts[i] = e.getValue();
            i++;
        }
        outNames = new String[outMap.size()];
        outTags = new net.minecraft.nbt.NBTTagCompound[outMap.size()];
        outAmounts = new long[outMap.size()];
        i = 0;
        for (java.util.Map.Entry<FluidVariant, Long> e : outMap.entrySet()) {
            outNames[i] = e.getKey().fluid.getName();
            outTags[i] = e.getKey().stack(1).tag;
            outAmounts[i] = e.getValue();
            i++;
        }
        return new com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyFluidBuffers(
                windowId, inNames, inAmounts, outNames, outAmounts).withTags(inTags, outTags);
    }

    /** 服务端：按当前选中槽输入/输出缓冲的变体数计算最大滚动偏移。 */
    private int computeMaxBufferScrollOffset() {
        if (owner.getWorld() == null || owner.getWorld().isRemote) {
            return maxBufferScrollOffset;
        }
        PatternAssemblySlot slot = owner.getSlots()[selectedSlot];
        int max = Math.max(slot.getInputItemBuffer().size(), slot.getOutputItemBuffer().size());
        // 流体视图的条目数同样参与滚动上限
        max = Math.max(max, Math.max(slot.getInputFluidBuffer().size(), slot.getOutputFluidBuffer().size()));
        return Math.max(0, Math.min(32767, max - SelectedSlotBufferHandler.SLOTS_PER_BUFFER));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void updateProgressBar(int id, int data) {
        if (id == 0) {
            setSelectedSlot(data);
        } else if (id == 1) {
            bufferScrollOffset = data;
        } else if (id == 2) {
            maxBufferScrollOffset = data;
        }
    }

    @Override
    public ItemStack slotClick(int slotId, int button, ClickType type, EntityPlayer player) {
        if (slotId >= 0 && slotId < PATTERNS && owner.routing.running(pageStart() + slotId)) return ItemStack.EMPTY;
        if (slotId >= PATTERNS + CATALYST_SLOTS && slotId < PLAYER_START) {
            if (player.world.isRemote) return ItemStack.EMPTY;
            int cell = slotId - PATTERNS - CATALYST_SLOTS;
            try {
                if (type == ClickType.SWAP) BufferClicks.hotbar(bufferHandler, cell, player, button);
                else if (type == ClickType.QUICK_MOVE) transferStackInSlot(player, slotId);
                else if (type == ClickType.PICKUP) BufferClicks.pickup(bufferHandler, cell, player, button);
                else if (type == ClickType.THROW) super.slotClick(slotId, button, type, player);
                return ItemStack.EMPTY;
            } finally {
                BufferClicks.sync(this, player);
            }
        }
        return super.slotClick(slotId, button, type, player);
    }

    @Override
    public boolean canMergeSlot(ItemStack stack, Slot slot) {
        return !(slot instanceof BufferSlot) && super.canMergeSlot(stack, slot);
    }

    private void restore(EntityPlayer player, int bufferIndex, ItemStack stack) {
        bufferHandler.returnToBuffer(bufferIndex, stack);
        if (!player.world.isRemote && !stack.isEmpty()) player.dropItem(stack, false);
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (index < 0 || index >= inventorySlots.size()) return ItemStack.EMPTY;
        if (index < PATTERNS && owner.routing.running(pageStart() + index)) return ItemStack.EMPTY;
        Slot slot = inventorySlots.get(index);
        if (slot == null || !slot.getHasStack()) {
            return ItemStack.EMPTY;
        }

        // 缓冲槽 shift 取出：getStackInSlot 返回的只是显示用合成副本，
        // 直接 mergeItemStack 不会扣减服务端 Long 缓冲（会刷物品），
        // 必须经 extractItem 真实扣减，背包放不下的部分退回缓冲。
        if (index >= PATTERNS + CATALYST_SLOTS && index < PLAYER_START) {
            int bufferIndex = index - PATTERNS - CATALYST_SLOTS;
            ItemStack extracted = bufferHandler.extractItem(bufferIndex, 64, false);
            if (extracted.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack result = extracted.copy();
            if (!mergeItemStack(extracted, PLAYER_START, PLAYER_START + 36, false)) {
                // 一个都放不进背包：整组退回缓冲，避免吞物品。
                restore(player, bufferIndex, extracted);
                return ItemStack.EMPTY;
            }
            if (!extracted.isEmpty()) {
                restore(player, bufferIndex, extracted);
            }
            slot.onSlotChanged();
            return result;
        }

        ItemStack stack = slot.getStack();
        ItemStack copy = stack.copy();

        if (index < PLAYER_START) {
            // 从样板槽/催化剂槽/缓冲槽取出：移到玩家背包
            if (!mergeItemStack(stack, PLAYER_START, PLAYER_START + 36, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            // 从玩家背包：样板优先放入样板槽，否则放入催化剂槽
            if (!stack.isEmpty() && stack.getItem() instanceof ICraftingPatternItem) {
                if (!mergeItemStack(stack, 0, PATTERNS, false)) {
                    return ItemStack.EMPTY;
                }
            } else {
                if (!mergeItemStack(stack, PATTERNS, PATTERNS + CATALYST_SLOTS, false)) {
                    return ItemStack.EMPTY;
                }
            }
        }

        if (stack.isEmpty()) {
            slot.putStack(ItemStack.EMPTY);
        } else {
            slot.onSlotChanged();
        }

        return copy;
    }

    /**
     * 缓冲槽：只显示当前选中样板槽的输入/输出缓冲，允许玩家取出。
     */
    public static class BufferSlot extends SlotItemHandler {
        boolean hidden;
        @Override @SideOnly(Side.CLIENT)
        public boolean isEnabled() { return !hidden; }

        private final SelectedSlotBufferHandler handler;

        public BufferSlot(SelectedSlotBufferHandler handler, int slotIndex, int x, int y) {
            super(handler, slotIndex, x, y);
            this.handler = handler;
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            return false;
        }

        @Override
        public boolean canTakeStack(EntityPlayer player) {
            return !getStack().isEmpty();
        }

        @Override
        public ItemStack onTake(EntityPlayer player, ItemStack stack) {
            // 实际的抽取已经在 decrStackSize 中通过 handler.extractItem 完成，
            // 这里只需要通知 TileEntity 保存数据。
            if (!handler.getOwner().getWorld().isRemote) {
                handler.getOwner().markDirty();
            }
            return stack;
        }

        @Override
        public void onSlotChanged() {
            super.onSlotChanged();
            if (!handler.getOwner().getWorld().isRemote) {
                handler.getOwner().markDirty();
            }
        }
    }

    /**
     * 服务端的催化剂槽随本容器的选中项切换。原版合并会直接修改槽内已有堆，
     * 由 Slot.onSlotChanged 通知保存；新放入的堆在 setCatalyst 时复制。
     */
    private static class CatalystItemHandler implements IItemHandlerModifiable {

        private final ContainerMEPatternAssembly container;

        CatalystItemHandler(ContainerMEPatternAssembly container) {
            this.container = container;
        }

        private PatternAssemblySlot slot() {
            return container.getOwner().getSlots()[container.getSelectedSlot()];
        }

        private void save() {
            if (!container.getOwner().getWorld().isRemote) {
                container.getOwner().markDirty();
            }
        }

        @Override
        public int getSlots() {
            return CATALYST_SLOTS;
        }

        @Nonnull
        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot().getCatalyst(slot);
        }

        @Override
        public void setStackInSlot(int slot, @Nonnull ItemStack stack) {
            slot().setCatalyst(slot, stack);
            save();
        }

        @Nonnull
        @Override
        public ItemStack insertItem(int slot, @Nonnull ItemStack stack, boolean simulate) {
            if (stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack current = slot().getCatalyst(slot);
            if (current.isEmpty()) {
                int accepted = Math.min(stack.getCount(), stack.getMaxStackSize());
                if (!simulate) {
                    ItemStack placed = stack.copy();
                    placed.setCount(accepted);
                    setStackInSlot(slot, placed);
                }
                ItemStack remainder = stack.copy();
                remainder.shrink(accepted);
                return remainder;
            }
            if (ItemStack.areItemsEqual(current, stack) && ItemStack.areItemStackTagsEqual(current, stack)) {
                int accepted = Math.min(stack.getCount(), current.getMaxStackSize() - current.getCount());
                if (accepted <= 0) {
                    return stack;
                }
                if (!simulate) {
                    ItemStack grown = current.copy();
                    grown.grow(accepted);
                    setStackInSlot(slot, grown);
                }
                ItemStack remainder = stack.copy();
                remainder.shrink(accepted);
                return remainder;
            }
            return stack;
        }

        @Nonnull
        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            ItemStack current = slot().getCatalyst(slot);
            if (current.isEmpty() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            int extracted = Math.min(amount, current.getCount());
            ItemStack result = current.copy();
            result.setCount(extracted);
            if (!simulate) {
                if (extracted >= current.getCount()) {
                    setStackInSlot(slot, ItemStack.EMPTY);
                } else {
                    ItemStack shrunk = current.copy();
                    shrunk.shrink(extracted);
                    setStackInSlot(slot, shrunk);
                }
            }
            return result;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }
    }
}
