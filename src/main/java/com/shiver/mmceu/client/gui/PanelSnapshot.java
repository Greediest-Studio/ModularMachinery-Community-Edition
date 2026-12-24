package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.structure.StructureDiagnosticCodec;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.ArrayList;
import java.util.List;

import static com.shiver.mmceu.core.network.PacketBufUtil.*;

public final class PanelSnapshot implements IMessage, IMessageHandler<PanelSnapshot, IMessage> {
    int window;
    BlockPos pos;
    NBTTagCompound hatch;
    ControllerDiagnosticModel diagnostic;

    public PanelSnapshot() {}
    PanelSnapshot(PanelContainer panel) {
        window = panel.windowId;
        pos = panel.tile.getPos();
        if (panel instanceof HatchContainer) hatch = ((HatchContainer) panel).status();
        else diagnostic = ControllerDiagnosticModel.capture((TileController) panel.tile);
    }

    private static void lines(ByteBuf buf, List<String> values) {
        buf.writeInt(values.size());
        for (String value : values) writeUtf8(buf, value);
    }
    private static List<String> lines(ByteBuf buf) {
        int count = buf.readInt();
        if (count < 0 || count > buf.readableBytes()) throw new IllegalArgumentException("Invalid row count");
        List<String> result = new ArrayList<>();
        for (int i = 0; i < count; i++) result.add(readUtf8(buf));
        return result;
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeInt(window);
        writeBlockPos(buf, pos);
        buf.writeBoolean(hatch != null);
        if (hatch != null) {
            ByteBufUtils.writeTag(buf, hatch);
            return;
        }
        ControllerDiagnosticModel d = diagnostic;
        writeResourceLocation(buf, d.machine);
        buf.writeByte(d.facing.getHorizontalIndex()).writeByte(d.state.ordinal()).writeByte(d.reason.ordinal());
        buf.writeDouble(d.avgMicros).writeDouble(d.p95Micros).writeDouble(d.p99Micros).writeInt(d.mode);
        lines(buf, d.modifiers);
        lines(buf, d.slots);
        StructureDiagnosticCodec.write(buf, d.diagnostic);
    }
    @Override public void fromBytes(ByteBuf buf) {
        window = buf.readInt();
        pos = readBlockPos(buf);
        if (buf.readBoolean()) {
            hatch = ByteBufUtils.readTag(buf);
            return;
        }
        ResourceLocation machine = readResourceLocation(buf);
        diagnostic = new ControllerDiagnosticModel(pos, machine, EnumFacing.byHorizontalIndex(buf.readUnsignedByte()),
                MachineState.values()[buf.readUnsignedByte()], BlockingReason.values()[buf.readUnsignedByte()],
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readInt(), lines(buf), lines(buf),
                StructureDiagnosticCodec.read(buf));
    }
    @Override public IMessage onMessage(PanelSnapshot message, MessageContext context) {
        if (context.side == Side.CLIENT) Client.receive(message, context);
        return null;
    }
    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void receive(PanelSnapshot data, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.player == null || mc.getConnection() != context.netHandler
                        || !(mc.player.openContainer instanceof PanelContainer)) return;
                PanelContainer panel = (PanelContainer) mc.player.openContainer;
                if (panel.windowId != data.window || !panel.tile.getPos().equals(data.pos)) return;
                if (panel instanceof HatchContainer && data.hatch != null) ((HatchContainer) panel).accept(data.hatch);
                else if (panel.tile instanceof TileController) panel.diagnostic = data.diagnostic;
            });
        }
    }
}
