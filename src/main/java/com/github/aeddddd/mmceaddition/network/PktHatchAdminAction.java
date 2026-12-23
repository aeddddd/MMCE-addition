package com.github.aeddddd.mmceaddition.network;

import com.github.aeddddd.mmceaddition.MMCEAddition;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.manager.HatchAdminManager;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/**
 * 客户端 → 服务端：批量操作（自动 IO 全开/全关、清空缓存）。
 * <p>
 * 操作仅作用于服务端下发的快照，selected 为 -1 时选整张列表。
 * 执行后回发一条聊天反馈与一份新的 {@link PktHatchAdminSync} 刷新 GUI。
 * <p>
 * 服务端处理前依次校验：发送者手持仓室管理工具、未被限流、action 为三个合法值之一、
 * 快照必须与玩家及当前维度匹配。
 */
public class PktHatchAdminAction implements IMessage {

    /** 批量开启自动 IO。 */
    public static final int ACTION_IO_ON = 0;
    /** 批量关闭自动 IO。 */
    public static final int ACTION_IO_OFF = 1;
    /** 批量清空缓存。 */
    public static final int ACTION_CLEAR_BUFFERS = 2;

    public byte action;
    public long viewId;
    public int selected;

    public PktHatchAdminAction() {
    }

    public PktHatchAdminAction(int action, long viewId, int selected) {
        this.action = (byte) action;
        this.viewId = viewId;
        this.selected = selected;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        action = buf.readByte();
        viewId = buf.readLong();
        selected = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(action);
        buf.writeLong(viewId);
        buf.writeInt(selected);
    }

    public static class Handler implements IMessageHandler<PktHatchAdminAction, IMessage> {

        @Override
        public IMessage onMessage(PktHatchAdminAction message, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> {
                // 服务端权威校验：只有手持仓室管理工具的玩家才能执行批量操作
                if (!HatchAdminManager.mayManage(player)) {
                    if (MMCEAdditionConfig.debugHatchAdmin) {
                        MMCEAddition.LOGGER.info("拒绝仓室管理批量操作：player={} 未手持工具或权限不足",
                                player.getName());
                    }
                    return;
                }
                // 限流：间隔未到直接丢弃该包（不回包、不执行）
                if (!HatchAdminManager.allowRate(player, HatchAdminManager.RATE_ACTION)) {
                    return;
                }
                HatchAdminManager.Selection view = HatchAdminManager.consume(player, message.viewId);
                if (view == null) {
                    player.sendStatusMessage(new TextComponentTranslation("gui.hatchadmin.expired"), true);
                    return;
                }
                int count;
                String key;
                switch (message.action) {
                    case ACTION_IO_ON:
                        count = view.apply(player.getServerWorld(), message.selected, true);
                        key = "message.mmceaddition.hatch_admin.io_on";
                        break;
                    case ACTION_IO_OFF:
                        count = view.apply(player.getServerWorld(), message.selected, false);
                        key = "message.mmceaddition.hatch_admin.io_off";
                        break;
                    case ACTION_CLEAR_BUFFERS:
                        count = view.apply(player.getServerWorld(), message.selected, null);
                        key = "message.mmceaddition.hatch_admin.cleared";
                        break;
                    default:
                        // 非法 action（含被伪造的任意字节）：拒绝执行，绝不落到任何分支的兜底
                        MMCEAddition.LOGGER.warn("拒绝非法的仓室管理操作 action={}（玩家 {}）",
                                message.action, player.getName());
                        return;
                }
                player.sendMessage(new TextComponentTranslation(key, count));
                PacketHandler.INSTANCE.sendTo(PktHatchAdminSync.build(player, view.mask, view.filter, view.order), player);
            });
            return null;
        }
    }
}
