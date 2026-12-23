package com.github.aeddddd.mmceaddition.network;

import com.github.aeddddd.mmceaddition.util.FluidVariant;
import com.github.aeddddd.mmceaddition.gui.ContainerMEPatternAssembly;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端：同步当前选中样板槽的流体输入/输出缓冲内容。
 * <p>
 * 流体缓冲不参与 Container 的标准物品槽同步，内容（流体种类 + long 数量）
 * 通过本包在变化时全量推送，供 GUI 流体视图绘制。
 */
public class PktMEPatternAssemblyFluidBuffers implements IMessage {

    private String[] inputNames;
    private int windowId;
    private long[] inputAmounts;
    private String[] outputNames;
    private long[] outputAmounts;

    private net.minecraft.nbt.NBTTagCompound[] inputTags, outputTags;

    public PktMEPatternAssemblyFluidBuffers withTags(net.minecraft.nbt.NBTTagCompound[] in, net.minecraft.nbt.NBTTagCompound[] out) {
        inputTags = in;
        outputTags = out;
        return this;
    }

    public PktMEPatternAssemblyFluidBuffers() {
    }

    public PktMEPatternAssemblyFluidBuffers(int windowId, String[] inputNames, long[] inputAmounts,
                                            String[] outputNames, long[] outputAmounts) {
        this.windowId = windowId;
        this.inputNames = inputNames;
        this.inputAmounts = inputAmounts;
        this.outputNames = outputNames;
        this.outputAmounts = outputAmounts;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        windowId = buf.readInt();
        inputNames = new String[buf.readUnsignedShort()];
        inputTags = new net.minecraft.nbt.NBTTagCompound[inputNames.length];
        inputAmounts = new long[inputNames.length];
        for (int i = 0; i < inputNames.length; i++) {
            inputNames[i] = ByteBufUtils.readUTF8String(buf);
            inputAmounts[i] = buf.readLong();
            inputTags[i] = ByteBufUtils.readTag(buf);
        }
        outputNames = new String[buf.readUnsignedShort()];
        outputTags = new net.minecraft.nbt.NBTTagCompound[outputNames.length];
        outputAmounts = new long[outputNames.length];
        for (int i = 0; i < outputNames.length; i++) {
            outputNames[i] = ByteBufUtils.readUTF8String(buf);
            outputAmounts[i] = buf.readLong();
            outputTags[i] = ByteBufUtils.readTag(buf);
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(windowId);
        buf.writeShort(inputNames.length);
        for (int i = 0; i < inputNames.length; i++) {
            ByteBufUtils.writeUTF8String(buf, inputNames[i]);
            buf.writeLong(inputAmounts[i]);
            ByteBufUtils.writeTag(buf, inputTags == null ? null : inputTags[i]);
        }
        buf.writeShort(outputNames.length);
        for (int i = 0; i < outputNames.length; i++) {
            ByteBufUtils.writeUTF8String(buf, outputNames[i]);
            buf.writeLong(outputAmounts[i]);
            ByteBufUtils.writeTag(buf, outputTags == null ? null : outputTags[i]);
        }
    }

    public static class Handler implements IMessageHandler<PktMEPatternAssemblyFluidBuffers, IMessage> {

        @Override
        public IMessage onMessage(PktMEPatternAssemblyFluidBuffers message, MessageContext ctx) {
            Minecraft.getMinecraft().addScheduledTask(() -> {
                if (Minecraft.getMinecraft().player == null) {
                    return;
                }
                if (Minecraft.getMinecraft().player.openContainer instanceof ContainerMEPatternAssembly) {
                    ContainerMEPatternAssembly container =
                            (ContainerMEPatternAssembly) Minecraft.getMinecraft().player.openContainer;
                    if (container.windowId != message.windowId) return;
                    container.setClientFluids(
                            toEntries(message.inputNames, message.inputAmounts, message.inputTags),
                            toEntries(message.outputNames, message.outputAmounts, message.outputTags));
                }
            });
            return null;
        }

        private static List<ContainerMEPatternAssembly.FluidBufferEntry> toEntries(String[] names, long[] amounts, net.minecraft.nbt.NBTTagCompound[] tags) {
            List<ContainerMEPatternAssembly.FluidBufferEntry> list = new ArrayList<>(names.length);
            for (int i = 0; i < names.length; i++) {
                Fluid fluid = FluidRegistry.getFluid(names[i]);
                if (fluid != null && amounts[i] > 0) {
                    list.add(new ContainerMEPatternAssembly.FluidBufferEntry(new FluidVariant(fluid, tags[i]), amounts[i]));
                }
            }
            return list;
        }
    }
}
