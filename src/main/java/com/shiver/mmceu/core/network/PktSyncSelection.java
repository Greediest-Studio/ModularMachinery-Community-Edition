package com.shiver.mmceu.core.network;

import com.shiver.mmceu.core.item.ConstructSelection;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktSyncSelection implements IMessage, IMessageHandler<PktSyncSelection, IMessage> {
    private BlockPos pos1;
    private BlockPos pos2;
    private int dimension;

    public PktSyncSelection() {}

    public PktSyncSelection(ConstructSelection.Selection selection) {
        if (selection != null) {
            this.pos1 = selection.pos1;
            this.pos2 = selection.pos2;
            this.dimension = selection.dimension;
        }
    }

    public BlockPos pos1() {
        return pos1;
    }

    public BlockPos pos2() {
        return pos2;
    }

    public int dimension() {
        return dimension;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(dimension);
        buf.writeBoolean(pos1 != null);
        if (pos1 != null) {
            PacketBufUtil.writeBlockPos(buf, pos1);
        }
        buf.writeBoolean(pos2 != null);
        if (pos2 != null) {
            PacketBufUtil.writeBlockPos(buf, pos2);
        }
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        dimension = buf.readInt();
        pos1 = buf.readBoolean() ? PacketBufUtil.readBlockPos(buf) : null;
        pos2 = buf.readBoolean() ? PacketBufUtil.readBlockPos(buf) : null;
    }

    @Override
    public IMessage onMessage(PktSyncSelection message, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) {
            Client.apply(message);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void apply(PktSyncSelection msg) {
            Minecraft.getMinecraft()
                    .addScheduledTask(() -> ConstructSelection.setClientSelection(
                            new ConstructSelection.Selection(msg.pos1, msg.pos2, msg.dimension)));
        }
    }
}
