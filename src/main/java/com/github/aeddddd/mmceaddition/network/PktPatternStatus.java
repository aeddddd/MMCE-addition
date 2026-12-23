package com.github.aeddddd.mmceaddition.network;

import com.github.aeddddd.mmceaddition.gui.ContainerMEPatternAssembly;
import com.github.aeddddd.mmceaddition.tile.PatternRouting;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.inventory.Container;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** 仅同步当前查看的槽，避免每次打开界面传输全部样板的诊断。 */
public final class PktPatternStatus implements IMessage {
    public int window, slot, parallel, failures;
    public int maximum, catalysts;
    public String product = "";
    public String recipe = "", error = "";
    public long elapsed = -1;
    public boolean hasPattern, stocked, blocked, running;

    public PktPatternStatus() {}

    public PktPatternStatus(ContainerMEPatternAssembly view) {
        window = view.windowId;
        slot = view.getSelectedSlot();
        com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot target = view.getOwner().getSlots()[slot];
        hasPattern = target.hasPattern();
        appeng.api.networking.crafting.ICraftingPatternDetails details = target.getPatternDetails();
        if (details != null) {
            for (appeng.api.storage.data.IAEItemStack output : details.getCondensedOutputs()) {
                if (output == null) continue;
                product = output.createItemStack().getDisplayName() + " ×" + output.getStackSize();
                break;
            }
        }
        for (net.minecraft.item.ItemStack stack : target.copyCatalysts())
            if (stack != null && !stack.isEmpty()) catalysts++;
        running = view.getOwner().routing.running(slot);
        stocked = !target.getInputItemBuffer().isEmpty() || !target.getInputFluidBuffer().isEmpty();
        blocked = !target.getOutputItemBuffer().isEmpty() || !target.getOutputFluidBuffer().isEmpty();
        PatternRouting.Status status = view.getOwner().routing.status(slot);
        if (status != null) {
            recipe = status.recipe;
            error = status.error;
            parallel = status.parallel;
            maximum = status.maximum;
            failures = status.failures;
            if (status.lastSuccess > 0) elapsed = Math.max(0, (System.currentTimeMillis() - status.lastSuccess) / 1000);
        }
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeInt(window).writeShort(slot).writeInt(parallel).writeInt(failures).writeLong(elapsed);
        buf.writeBoolean(hasPattern).writeBoolean(stocked).writeBoolean(blocked).writeBoolean(running);
        ByteBufUtils.writeUTF8String(buf, recipe);
        buf.writeInt(maximum).writeByte(catalysts);
        ByteBufUtils.writeUTF8String(buf, product.substring(0, Math.min(256, product.length())));
        ByteBufUtils.writeUTF8String(buf, error.substring(0, Math.min(512, error.length())));
    }

    @Override public void fromBytes(ByteBuf buf) {
        window = buf.readInt();
        slot = buf.readUnsignedShort();
        parallel = buf.readInt();
        failures = buf.readInt();
        elapsed = buf.readLong();
        hasPattern = buf.readBoolean();
        stocked = buf.readBoolean();
        blocked = buf.readBoolean();
        running = buf.readBoolean();
        recipe = ByteBufUtils.readUTF8String(buf);
        maximum = buf.readInt();
        catalysts = buf.readUnsignedByte();
        product = ByteBufUtils.readUTF8String(buf);
        error = ByteBufUtils.readUTF8String(buf);
    }

    public static final class Handler implements IMessageHandler<PktPatternStatus, IMessage> {
        @Override public IMessage onMessage(PktPatternStatus message, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.player == null) return;
                Container open = mc.player.openContainer;
                if (open instanceof ContainerMEPatternAssembly && open.windowId == message.window
                        && ((ContainerMEPatternAssembly) open).getSelectedSlot() == message.slot)
                    ((ContainerMEPatternAssembly) open).status = message;
            });
            return null;
        }
    }
}
