package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.network.simpleimpl.*;

public abstract class TileRequest<T extends TileRequest<T>> implements IMessage, IMessageHandler<T, IMessage> {
    protected BlockPos pos;
    protected int action;

    protected TileRequest() {}

    protected TileRequest(BlockPos pos, int action) {
        this.pos = pos;
        this.action = action;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        PacketBufUtil.writeBlockPos(buf, pos);
        buf.writeInt(action);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = PacketBufUtil.readBlockPos(buf);
        action = buf.readInt();
    }

    @Override
    public final IMessage onMessage(T request, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().player;
        WorldServer world = player.getServerWorld();
        world.addScheduledTask(() -> {
            BlockPos target = request.pos;
            if (player.world != world
                    || !player.isEntityAlive()
                    || player.isSpectator()
                    || !world.isBlockLoaded(target)
                    || player.getDistanceSqToCenter(target) > 64
                    || !world.isBlockModifiable(player, target)
                    || !player.canPlayerEdit(target, EnumFacing.UP, player.getHeldItemMainhand())) {
                return;
            }
            TileEntity tile = world.getTileEntity(target);
            if (tile instanceof com.shiver.mmceu.hatch.TileHatch hatch && !hatch.canOpenPanel(player)) return;
            request.apply(player, tile);
        });
        return null;
    }

    protected abstract void apply(EntityPlayerMP player, TileEntity tile);
}
