package com.shiver.mmceu.compat.magic.tile;

import com.shiver.mmceu.compat.magic.AstralSorceryPlugin;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.TileHatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktStarlight implements IMessage, IMessageHandler<PktStarlight, IMessage> {
    private BlockPos pos;
    private long amount;

    public PktStarlight() {}

    public PktStarlight(BlockPos pos, long amount) {
        this.pos = pos;
        this.amount = amount;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        PacketBufUtil.writeBlockPos(buf, pos);
        PacketBufUtil.writeVarLong(buf, amount);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = PacketBufUtil.readBlockPos(buf);
        amount = PacketBufUtil.readVarLong(buf);
    }

    @Override
    public IMessage onMessage(PktStarlight msg, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) {
            Client.handle(msg);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void handle(PktStarlight msg) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.world == null || !mc.world.isBlockLoaded(msg.pos) || msg.amount < 0) {
                    return;
                }
                if (mc.world.getTileEntity(msg.pos) instanceof TileHatch hatch) {
                    AstralSorceryPlugin.Sky sky = hatch.behavior(AstralSorceryPlugin.Sky.class);
                    if (sky != null && !sky.buffer.type.detector) {
                        long delta = msg.amount - sky.buffer.amount();
                        if (delta > 0) {
                            sky.buffer.fill("", delta, false);
                        }
                        if (delta < 0) {
                            sky.buffer.drain("", -delta, false);
                        }
                    }
                }
            });
        }
    }
}
