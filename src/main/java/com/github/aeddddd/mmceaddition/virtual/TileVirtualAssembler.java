package com.github.aeddddd.mmceaddition.virtual;

import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.parallel.FakeParallelMigrator;
import com.github.aeddddd.mmceaddition.util.ItemVariant;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 虚拟装配台。材料槽按 int 计数，装配计划和自动化共用材料 handler 的锁。 */
public class TileVirtualAssembler extends TileEntity {
    public static final int OUTPUT_SLOTS = 1;
    private final AssemblerBufferHandler buffer = new AssemblerBufferHandler(Math.max(27, MMCEAdditionConfig.virtualAssemblerBufferSlots));
    private final OutputSlotHandler output = new OutputSlotHandler();
    private volatile long revision;

    public long getRevision() { return revision; }
    public AssemblerBufferHandler getBuffer() { return buffer; }
    public OutputSlotHandler getOutput() { return output; }

    private void changed() {
        revision++;
        if (world != null && !world.isRemote) markDirty();
    }

    public int getAssembleCount(@Nullable String machineName) {
        return plan(machineName, Integer.MAX_VALUE, false);
    }

    public int assemble(@Nullable String machineName, int count) {
        return plan(machineName, count, true);
    }

    /** 试算与提交共用分配算法；材料组、升级、候选物品之间不能重复抵扣库存。 */
    private int plan(@Nullable String machineName, int count, boolean commit) {
        if (count <= 0 || !MMCEAdditionConfig.enableVirtualParallel) return 0;
        DynamicMachine machine = ItemMachineData.resolveMachine(machineName);
        if (machine == null || MachineMaterialAnalyzer.isBlacklisted(machine)) return 0;
        List<MachineMaterialAnalyzer.IngredientGroup> groups = MachineMaterialAnalyzer.analyze(machine);
        if (groups.isEmpty()) return 0;
        List<MachineMaterialAnalyzer.UpgradeInfo> upgrades = MachineMaterialAnalyzer.upgradesFor(machine);
        synchronized (buffer) {
            if (!output.stack.isEmpty() && !machineName.equals(ItemMachineData.getMachineName(output.stack))) return 0;
            int existing = output.stack.isEmpty() ? 0 : ItemMachineData.getCount(output.stack);
            if (existing < 0 || existing == Integer.MAX_VALUE) return 0;
            AssemblyPlan plan = new AssemblyPlan(buffer.stacks, groups, upgrades);
            int actual = plan.prepare(Math.min(count, Integer.MAX_VALUE - existing));
            if (!commit || actual == 0) return actual;

            // 先完整创建输出，失败时材料槽与原输出保持不变。
            ItemStack result = output.stack.isEmpty() ? ItemMachineData.createStack(machineName, actual) : output.stack.copy();
            if (result.isEmpty()) return 0;
            ItemMachineData.setCount(result, existing + actual);
            Map<String, Integer> recorded = plan.recordedUpgrades();
            ItemMachineData.addUpgrades(result, recorded);
            Map<String, Integer> snapshot = new LinkedHashMap<>();
            for (String name : recorded.keySet()) snapshot.put(name, FakeParallelMigrator.parallelismFor(machine, name));
            ItemMachineData.addUpgradeParallelism(result, snapshot);
            for (int i = 0; i < buffer.getSlots(); i++) {
                int used = plan.used(i);
                if (used == 0) continue;
                buffer.stacks[i].shrink(used);
                if (buffer.stacks[i].isEmpty()) buffer.stacks[i] = ItemStack.EMPTY;
            }
            output.stack = result;
            changed();
            return actual;
        }
    }

    @Override
    public boolean hasCapability(Capability<?> capability, @Nullable EnumFacing facing) {
        return capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY || super.hasCapability(capability, facing);
    }

    @Nullable
    @Override
    public <T> T getCapability(Capability<T> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(buffer);
        return super.getCapability(capability, facing);
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        super.readFromNBT(compound);
        synchronized (buffer) {
            buffer.deserialize(compound.getTagList("buffer", Constants.NBT.TAG_COMPOUND));
            output.stack = compound.hasKey("output") ? readStack(compound.getCompoundTag("output")) : ItemStack.EMPTY;
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        super.writeToNBT(compound);
        synchronized (buffer) {
            compound.setTag("buffer", buffer.serialize());
            if (!output.stack.isEmpty()) compound.setTag("output", writeStack(output.stack));
            else compound.removeTag("output");
        }
        return compound;
    }

    /** 保留 Forge 附加数据及旧存档的整型 Count；原版读取时只接受 byte 数量。 */
    private static NBTTagCompound writeStack(ItemStack stack) {
        NBTTagCompound tag = stack.writeToNBT(new NBTTagCompound());
        tag.setInteger("Count", stack.getCount());
        return tag;
    }

    private static ItemStack readStack(NBTTagCompound tag) {
        int count = tag.getInteger("Count");
        if (count <= 0) return ItemStack.EMPTY;
        NBTTagCompound copy = tag.copy();
        copy.setByte("Count", (byte) 1);
        ItemStack stack = new ItemStack(copy);
        if (!stack.isEmpty()) stack.setCount(count);
        return stack;
    }

    public class AssemblerBufferHandler implements IItemHandlerModifiable {
        private ItemStack[] stacks;

        public AssemblerBufferHandler(int slots) {
            stacks = new ItemStack[slots];
            Arrays.fill(stacks, ItemStack.EMPTY);
        }

        @Override public int getSlots() { return stacks.length; }
        @Override public int getSlotLimit(int slot) { return Integer.MAX_VALUE; }

        @Nonnull @Override
        public synchronized ItemStack getStackInSlot(int slot) {
            return slot >= 0 && slot < stacks.length ? stacks[slot] : ItemStack.EMPTY;
        }

        @Override
        public synchronized void setStackInSlot(int slot, @Nonnull ItemStack stack) {
            if (slot < 0 || slot >= stacks.length || stack.getItem() instanceof ItemMachineData) return;
            stacks[slot] = stack.copy();
            changed();
        }

        @Nonnull @Override
        public synchronized ItemStack insertItem(int slot, @Nonnull ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || slot < 0 || slot >= stacks.length || stack.getItem() instanceof ItemMachineData) return stack;
            ItemStack current = stacks[slot];
            if (current.isEmpty()) {
                if (!simulate) setStackInSlot(slot, stack);
                return ItemStack.EMPTY;
            }
            if (!new ItemVariant(current).equals(new ItemVariant(stack))) return stack;
            int accepted = Math.min(Integer.MAX_VALUE - current.getCount(), stack.getCount());
            if (accepted <= 0) return stack;
            if (!simulate) {
                current.grow(accepted);
                changed();
            }
            if (accepted == stack.getCount()) return ItemStack.EMPTY;
            ItemStack remainder = stack.copy();
            remainder.shrink(accepted);
            return remainder;
        }

        @Nonnull
        public synchronized ItemStack insertAnywhere(@Nonnull ItemStack stack, boolean simulate) {
            ItemStack remaining = stack;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < stacks.length && !remaining.isEmpty(); i++) {
                    if (stacks[i].isEmpty() == (pass == 1)) remaining = insertItem(i, remaining, simulate);
                }
            }
            return remaining;
        }

        @Nonnull @Override
        public synchronized ItemStack extractItem(int slot, int amount, boolean simulate) {
            ItemStack current = getStackInSlot(slot);
            if (amount <= 0 || current.isEmpty()) return ItemStack.EMPTY;
            ItemStack result = current.copy();
            result.setCount(Math.min(amount, current.getCount()));
            if (!simulate) {
                current.shrink(result.getCount());
                if (current.isEmpty()) stacks[slot] = ItemStack.EMPTY;
                changed();
            }
            return result;
        }

        public synchronized NBTTagList serialize() {
            NBTTagList list = new NBTTagList();
            for (int i = 0; i < stacks.length; i++) {
                if (stacks[i].isEmpty()) continue;
                NBTTagCompound tag = writeStack(stacks[i]);
                tag.setInteger("Slot", i);
                list.appendTag(tag);
            }
            return list;
        }

        public synchronized void deserialize(NBTTagList list) {
            int size = Math.max(stacks.length, Math.max(27, MMCEAdditionConfig.virtualAssemblerBufferSlots));
            // 缩小配置后仍允许取出原存档末尾的材料。
            for (int i = 0; i < list.tagCount(); i++) {
                int slot = list.getCompoundTagAt(i).getInteger("Slot");
                if (slot >= size && slot < 1024) size = slot + 1;
            }
            stacks = new ItemStack[size];
            Arrays.fill(stacks, ItemStack.EMPTY);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound tag = list.getCompoundTagAt(i);
                int slot = tag.getInteger("Slot");
                if (slot >= 0 && slot < size) stacks[slot] = readStack(tag);
            }
            revision++;
        }
    }

    /** 输出槽仅用于容器，玩家只能取出。 */
    public class OutputSlotHandler implements IItemHandlerModifiable {
        private ItemStack stack = ItemStack.EMPTY;
        public ItemStack getStack() { return stack; }
        public void setStack(@Nonnull ItemStack stack) {
            synchronized (buffer) {
                this.stack = stack.copy();
                changed();
            }
        }

        @Override public int getSlots() { return OUTPUT_SLOTS; }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Nonnull @Override public ItemStack getStackInSlot(int slot) { return slot == 0 ? stack : ItemStack.EMPTY; }
        @Override public void setStackInSlot(int slot, @Nonnull ItemStack value) { if (slot == 0) setStack(value); }
        @Nonnull @Override public ItemStack insertItem(int slot, @Nonnull ItemStack value, boolean simulate) { return value; }

        @Nonnull @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            synchronized (buffer) {
                if (slot != 0 || stack.isEmpty() || amount <= 0) return ItemStack.EMPTY;
                ItemStack result = stack.copy();
                result.setCount(1);
                if (!simulate) setStack(ItemStack.EMPTY);
                return result;
            }
        }
    }
}
