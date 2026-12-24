package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.TileHatch;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import io.netty.buffer.ByteBuf;

public final class PktStarlight implements IMessage, IMessageHandler<PktStarlight, IMessage> {
    private BlockPos pos;
    private long amount;
    public PktStarlight() {}
    PktStarlight(BlockPos pos, long amount) { this.pos = pos; this.amount = amount; }
    @Override public void toBytes(ByteBuf buf) {
        PacketBufUtil.writeBlockPos(buf, pos);
        PacketBufUtil.writeVarLong(buf, amount);
    }
    @Override public void fromBytes(ByteBuf buf) {
        pos = PacketBufUtil.readBlockPos(buf);
        amount = PacketBufUtil.readVarLong(buf);
    }
    @Override public IMessage onMessage(PktStarlight msg, MessageContext ctx) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.world == null || !mc.world.isBlockLoaded(msg.pos) || msg.amount < 0) return;
            if (mc.world.getTileEntity(msg.pos) instanceof TileHatch hatch) {
                AstralSorceryPlugin.Sky sky = hatch.behavior(AstralSorceryPlugin.Sky.class);
                if (sky != null && !sky.buffer.type.detector) {
                    long delta = msg.amount - sky.buffer.amount();
                    if (delta > 0) sky.buffer.fill("", delta, false);
                    if (delta < 0) sky.buffer.drain("", -delta, false);
                }
            }
        });
        return null;
    }
}
