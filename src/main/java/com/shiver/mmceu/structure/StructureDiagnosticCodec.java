package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureDiagnostic.Fault;
import com.shiver.mmceu.api.structure.StructureDiagnostic.FaultKind;
import com.shiver.mmceu.core.network.PacketBufUtil;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Keep the API independent of the network implementation. The entry count follows from the total. */
public final class StructureDiagnosticCodec {
    private static final FaultKind[] KINDS = FaultKind.values();
    private StructureDiagnosticCodec() {}

    public static void write(ByteBuf buf, StructureDiagnostic diagnostic) {
        PacketBufUtil.writeVarLong(buf, diagnostic.totalFaults);
        for (Fault fault : diagnostic.faults) {
            buf.writeInt(fault.x).writeInt(fault.y).writeInt(fault.z).writeByte(fault.kind.ordinal());
            PacketBufUtil.writeUtf8(buf, fault.expectedSummary);
        }
    }

    public static StructureDiagnostic read(ByteBuf buf) {
        long total = PacketBufUtil.readVarLong(buf);
        if (total < 0 || total > Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid fault count");
        int size = Math.min((int) total, StructureDiagnostic.LIMIT);
        List<Fault> first = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            if (buf.readableBytes() < 13) throw new IllegalArgumentException("Truncated fault");
            int x = buf.readInt(), y = buf.readInt(), z = buf.readInt(), kind = buf.readUnsignedByte();
            if (kind >= KINDS.length) throw new IllegalArgumentException("Invalid fault kind");
            first.add(new Fault(x, y, z, KINDS[kind], PacketBufUtil.readUtf8(buf)));
        }
        return new StructureDiagnostic((int) total, first);
    }
}
