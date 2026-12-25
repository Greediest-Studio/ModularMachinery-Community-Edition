package com.shiver.mmceu.core.network;

import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.structure.validation.StructureDiagnosticCodec;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktStructureDiagnostic implements IMessage, IMessageHandler<PktStructureDiagnostic, IMessage> {
    private BlockPos controllerPos;
    private ResourceLocation machineId;
    private EnumFacing facing;
    private StructureDiagnostic diagnostic;

    public PktStructureDiagnostic() {}

    public PktStructureDiagnostic(
            BlockPos controllerPos, ResourceLocation machineId, EnumFacing facing, StructureDiagnostic diagnostic) {
        if (!facing.getAxis().isHorizontal()) {
            throw new IllegalArgumentException("Expected horizontal facing");
        }
        this.controllerPos = controllerPos.toImmutable();
        this.machineId = machineId;
        this.facing = facing;
        this.diagnostic = diagnostic;
    }

    public BlockPos controllerPos() {
        return controllerPos;
    }

    public ResourceLocation machineId() {
        return machineId;
    }

    public EnumFacing facing() {
        return facing;
    }

    public StructureDiagnostic diagnostic() {
        return diagnostic;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        PacketBufUtil.writeBlockPos(buf, controllerPos);
        PacketBufUtil.writeResourceLocation(buf, machineId);
        buf.writeByte(facing.getHorizontalIndex());
        StructureDiagnosticCodec.write(buf, diagnostic);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        controllerPos = PacketBufUtil.readBlockPos(buf);
        machineId = PacketBufUtil.readResourceLocation(buf);
        int direction = buf.readUnsignedByte();
        if (direction > 3) {
            throw new IllegalArgumentException("Invalid diagnostic facing");
        }
        facing = EnumFacing.byHorizontalIndex(direction);
        diagnostic = StructureDiagnosticCodec.read(buf);
    }

    @Override
    public IMessage onMessage(PktStructureDiagnostic message, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) {
            Client.receive(message, ctx);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void receive(PktStructureDiagnostic message, MessageContext ctx) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.world == null || mc.player == null || mc.getConnection() != ctx.netHandler) {
                    return;
                }
                WorldPreviewManager.INSTANCE.applyServerDiagnostic(
                        message.controllerPos, message.machineId, message.facing, message.diagnostic);
            });
        }
    }
}
