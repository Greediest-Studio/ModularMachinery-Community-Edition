package com.shiver.mmceu.client.gui.container;

import static com.shiver.mmceu.core.network.PacketBufUtil.*;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.structure.validation.StructureDiagnosticCodec;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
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

public final class PanelSnapshot implements IMessage, IMessageHandler<PanelSnapshot, IMessage> {
    private static final int MAX_ENTRIES = 4096;

    int window;
    BlockPos pos;
    NBTTagCompound hatch;
    ControllerDiagnosticModel diagnostic;

    public PanelSnapshot() {}

    PanelSnapshot(PanelContainer panel) {
        window = panel.windowId;
        pos = panel.tile.getPos();
        if (panel instanceof HatchContainer) {
            hatch = ((HatchContainer) panel).status();
        } else {
            diagnostic = ControllerDiagnosticModel.capture((TileController) panel.tile);
        }
    }

    private static void writeModifiers(ByteBuf buf, List<ControllerDiagnosticModel.ModifierEntry> entries) {
        buf.writeInt(entries.size());
        for (ControllerDiagnosticModel.ModifierEntry e : entries) {
            buf.writeByte(e.layer.ordinal());
            buf.writeLong(e.sourceKey);
            buf.writeInt(e.ordinal);
            buf.writeDouble(e.input);
            buf.writeDouble(e.output);
            buf.writeDouble(e.duration);
        }
    }

    private static List<ControllerDiagnosticModel.ModifierEntry> readModifiers(ByteBuf buf) {
        int count = buf.readInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid modifier count");
        }
        ModifierLedger.Layer[] layers = ModifierLedger.Layer.values();
        List<ControllerDiagnosticModel.ModifierEntry> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int ord = buf.readUnsignedByte();
            if (ord >= layers.length) {
                throw new IllegalArgumentException("Invalid modifier layer");
            }
            result.add(new ControllerDiagnosticModel.ModifierEntry(
                    layers[ord], buf.readLong(), buf.readInt(), buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        return result;
    }

    private static void writeSlots(ByteBuf buf, List<ControllerDiagnosticModel.SlotEntry> entries) {
        buf.writeInt(entries.size());
        for (ControllerDiagnosticModel.SlotEntry s : entries) {
            buf.writeInt(s.slotIndex);
            writeUtf8(buf, s.threadName);
            buf.writeByte(s.state.ordinal());
            buf.writeBoolean(s.active);
            if (s.active) {
                buf.writeInt(s.parallelism);
                buf.writeLong(s.elapsedTicks);
                buf.writeLong(s.durationTicks);
                buf.writeBoolean(s.recipeId != null);
                if (s.recipeId != null) {
                    writeResourceLocation(buf, s.recipeId);
                }
            }
        }
    }

    private static List<ControllerDiagnosticModel.SlotEntry> readSlots(ByteBuf buf) {
        int count = buf.readInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid slot count");
        }
        ExecutionSlotPool.SlotState[] states = ExecutionSlotPool.SlotState.values();
        List<ControllerDiagnosticModel.SlotEntry> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int slotIndex = buf.readInt();
            String threadName = readUtf8(buf);
            int ord = buf.readUnsignedByte();
            if (ord >= states.length) {
                throw new IllegalArgumentException("Invalid slot state");
            }
            boolean active = buf.readBoolean();
            int parallel = 0;
            long elapsed = 0L, duration = 0L;
            ResourceLocation recipeId = null;
            if (active) {
                parallel = buf.readInt();
                elapsed = buf.readLong();
                duration = buf.readLong();
                if (buf.readBoolean()) {
                    recipeId = readResourceLocation(buf);
                }
            }
            result.add(new ControllerDiagnosticModel.SlotEntry(
                    slotIndex, states[ord], active, parallel, elapsed, duration, recipeId, threadName));
        }
        return result;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(window);
        writeBlockPos(buf, pos);
        buf.writeBoolean(hatch != null);
        if (hatch != null) {
            ByteBufUtils.writeTag(buf, hatch);
            return;
        }
        ControllerDiagnosticModel d = diagnostic;
        writeResourceLocation(buf, d.machine);
        buf.writeByte(d.facing.getHorizontalIndex())
                .writeByte(d.state.ordinal())
                .writeByte(d.reason.ordinal());
        buf.writeDouble(d.avgMicros)
                .writeDouble(d.p95Micros)
                .writeDouble(d.p99Micros)
                .writeInt(d.mode)
                .writeInt(d.maxParallelism);
        writeUtf8(buf, d.recipeFailure);
        writeUtf8(buf, d.failureDetail);
        writeVarLong(buf, d.selectedModes.size());
        for (String selection : d.selectedModes) {
            writeUtf8(buf, selection);
        }
        writeModifiers(buf, d.modifierEntries);
        writeSlots(buf, d.slotEntries);
        StructureDiagnosticCodec.write(buf, d.diagnostic);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        window = buf.readInt();
        pos = readBlockPos(buf);
        if (buf.readBoolean()) {
            hatch = ByteBufUtils.readTag(buf);
            return;
        }
        ResourceLocation machine = readResourceLocation(buf);
        EnumFacing facing = EnumFacing.byHorizontalIndex(buf.readUnsignedByte());
        MachineState[] machineStates = MachineState.values();
        int stateOrd = buf.readUnsignedByte();
        if (stateOrd >= machineStates.length) {
            throw new IllegalArgumentException("Invalid machine state");
        }
        BlockingReason[] reasons = BlockingReason.values();
        int reasonOrd = buf.readUnsignedByte();
        if (reasonOrd >= reasons.length) {
            throw new IllegalArgumentException("Invalid blocking reason");
        }
        diagnostic = new ControllerDiagnosticModel(
                pos,
                machine,
                facing,
                machineStates[stateOrd],
                reasons[reasonOrd],
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readInt(),
                buf.readInt(),
                readUtf8(buf),
                readUtf8(buf),
                readModes(buf),
                readModifiers(buf),
                readSlots(buf),
                StructureDiagnosticCodec.read(buf));
    }

    private static List<String> readModes(ByteBuf buf) {
        int count = Math.toIntExact(readVarLong(buf));
        if (count < 0 || count > MAX_ENTRIES || count > buf.readableBytes()) {
            throw new IllegalArgumentException("Invalid modes");
        }
        List<String> modes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            modes.add(readUtf8(buf));
        }
        return modes;
    }

    @Override
    public IMessage onMessage(PanelSnapshot message, MessageContext context) {
        if (context.side == Side.CLIENT) {
            Client.receive(message, context);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void receive(PanelSnapshot data, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.player == null
                        || mc.getConnection() != context.netHandler
                        || !(mc.player.openContainer instanceof PanelContainer)) {
                    return;
                }
                PanelContainer panel = (PanelContainer) mc.player.openContainer;
                if (panel.windowId != data.window || !panel.tile.getPos().equals(data.pos)) {
                    return;
                }
                if (panel instanceof HatchContainer && data.hatch != null) {
                    ((HatchContainer) panel).accept(data.hatch);
                } else if (panel.tile instanceof TileController) {
                    panel.diagnostic = data.diagnostic;
                }
            });
        }
    }
}
