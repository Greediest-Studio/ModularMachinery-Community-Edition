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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
            if (e.layer == ModifierLedger.Layer.OVERCLOCK) {
                buf.writeDouble(e.tickEnergy);
            }
        }
    }

    private static List<ControllerDiagnosticModel.ModifierEntry> readModifiers(ByteBuf buf) {
        int count = buf.readInt();
        if (count < 0 || count > buf.readableBytes() / (1 + Long.BYTES + Integer.BYTES + 3 * Double.BYTES)) {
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
                    layers[ord],
                    buf.readLong(),
                    buf.readInt(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    layers[ord] == ModifierLedger.Layer.OVERCLOCK ? buf.readDouble() : 1));
        }
        return result;
    }

    private static void writeSlots(ByteBuf buf, List<ControllerDiagnosticModel.SlotEntry> entries) {
        // Sparse, sorted indices and a packet-local recipe dictionary keep repeated jobs compact.
        buf.writeInt(entries.size());
        Map<ResourceLocation, Integer> recipes = new HashMap<>();
        for (ControllerDiagnosticModel.SlotEntry slot : entries) {
            writeVarLong(buf, slot.slotIndex);
            writeUtf8(buf, slot.threadName);
            buf.writeByte(slot.state.ordinal());
            if (!slot.active) {
                continue;
            }
            writeVarLong(buf, slot.parallelism);
            writeVarLong(buf, slot.elapsedTicks);
            writeVarLong(buf, slot.durationTicks);
            Integer id = recipes.get(slot.recipeId);
            if (id == null) {
                id = recipes.size();
                recipes.put(slot.recipeId, id);
                writeVarLong(buf, id);
                writeResourceLocation(buf, slot.recipeId);
            } else {
                writeVarLong(buf, id);
            }
        }
    }

    private static List<ControllerDiagnosticModel.SlotEntry> readSlots(ByteBuf buf) {
        int count = buf.readInt();
        // Even an idle named core needs at least an index, a name length and a state.
        if (count < 0 || count > buf.readableBytes() / 3) {
            throw new IllegalArgumentException("Invalid slot count");
        }
        ExecutionSlotPool.SlotState[] states = ExecutionSlotPool.SlotState.values();
        List<ControllerDiagnosticModel.SlotEntry> result = new ArrayList<>(Math.min(count, MAX_ENTRIES));
        List<ResourceLocation> recipes = new ArrayList<>();
        int previous = -1;
        for (int i = 0; i < count; i++) {
            int slotIndex = Math.toIntExact(readVarLong(buf));
            String threadName = readUtf8(buf);
            int ord = buf.readUnsignedByte();
            if (ord >= states.length || slotIndex <= previous) {
                throw new IllegalArgumentException("Invalid slot state");
            }
            previous = slotIndex;
            boolean active = states[ord] != ExecutionSlotPool.SlotState.IDLE;
            int parallel = 0;
            long elapsed = 0L;
            long duration = 0L;
            ResourceLocation recipeId = null;
            if (active) {
                parallel = Math.toIntExact(readVarLong(buf));
                elapsed = readVarLong(buf);
                duration = readVarLong(buf);
                int id = Math.toIntExact(readVarLong(buf));
                if (parallel < 1
                        || elapsed < 0
                        || duration < 1
                        || elapsed > duration
                        || id < 0
                        || id > recipes.size()) {
                    throw new IllegalArgumentException("Invalid slot progress");
                }
                if (id == recipes.size()) {
                    recipes.add(readResourceLocation(buf));
                }
                recipeId = recipes.get(id);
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
                .writeInt(d.maxParallelism)
                .writeInt(d.ordinarySlots);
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
