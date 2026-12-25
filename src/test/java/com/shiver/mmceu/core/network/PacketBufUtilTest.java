package com.shiver.mmceu.core.network;

import static com.shiver.mmceu.core.network.PacketBufUtil.*;
import static org.junit.Assert.*;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.After;
import org.junit.Test;

public class PacketBufUtilTest {
    private final ByteBuf buf = Unpooled.buffer();

    @After
    public void releaseBuffer() {
        buf.release();
    }

    @Test
    public void varLongBoundariesAndWidth() {
        long[] values = {0, 1, 127, 128, 16383, 16384, Long.MAX_VALUE, Long.MIN_VALUE, -1};
        int[] widths = {1, 1, 1, 2, 2, 3, 9, 10, 10};
        for (int i = 0; i < values.length; i++) {
            int start = buf.writerIndex();
            writeVarLong(buf, values[i]);
            assertEquals(widths[i], buf.writerIndex() - start);
        }
        for (long value : values) {
            assertEquals(value, readVarLong(buf));
        }
        assertFalse(buf.isReadable());
    }

    @Test
    public void varLongRejectsTruncationAndOverflow() {
        buf.writeByte(0x80);
        assertThrows(DecoderException.class, () -> readVarLong(buf));
        for (int last : new int[] {2, 128, 255}) {
            buf.clear();
            for (int i = 0; i < 9; i++) {
                buf.writeByte(0x80);
            }
            buf.writeByte(last);
            assertThrows(DecoderException.class, () -> readVarLong(buf));
        }
    }

    @Test
    public void utf8LimitIsInBytesAndCheckedBeforePayloadAccess() {
        writeUtf8(buf, "");
        writeUtf8(buf, "机⚙\uD83D\uDE80", 10);
        assertEquals("", readUtf8(buf));
        assertEquals("机⚙\uD83D\uDE80", readUtf8(buf, 10));
        int end = buf.writerIndex();
        assertThrows(IllegalArgumentException.class, () -> writeUtf8(buf, "机", 2));
        assertEquals(end, buf.writerIndex());
        writeUtf8(buf, "机器");
        assertThrows(DecoderException.class, () -> readUtf8(buf, 5));
        assertEquals(6, buf.readableBytes());
        for (long invalid : new long[] {-1, Long.MAX_VALUE, MAX_UTF8_BYTES + 1, 1}) {
            writeVarLong(buf.clear(), invalid);
            assertThrows(DecoderException.class, () -> readUtf8(buf));
        }
        buf.clear().writeByte(1).writeByte(0xff);
        assertThrows(DecoderException.class, () -> readUtf8(buf));
    }

    @Test
    public void structuredFieldsRoundTripInSequence() {
        BlockPos pos = new BlockPos(-30000000, 255, 29999999);
        ResourceLocation id = new ResourceLocation("mmceu", "machine/press");
        writeResourceLocation(buf, id);
        writeBlockPos(buf, pos);
        writeBlockPos(buf, new BlockPos(-1, -1, -1));
        assertEquals(id, readResourceLocation(buf));
        assertEquals(pos, readBlockPos(buf));
        assertEquals(new BlockPos(-1, -1, -1), readBlockPos(buf));
        assertThrows(DecoderException.class, () -> readBlockPos(buf));
    }
}
