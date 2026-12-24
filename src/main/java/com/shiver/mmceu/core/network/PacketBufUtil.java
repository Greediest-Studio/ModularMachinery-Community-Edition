package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;

public final class PacketBufUtil {
    public static final int MAX_UTF8_BYTES = 32767;

    private PacketBufUtil() {}

    /** Minecraft VarLong, using the two's complement bit pattern for negative values. */
    public static void writeVarLong(ByteBuf buf, long value) {
        while ((value & ~0x7FL) != 0) {
            buf.writeByte((int) (value & 0x7F) | 0x80);
            value >>>= 7;
        }
        buf.writeByte((int) value);
    }

    public static long readVarLong(ByteBuf buf) {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (!buf.isReadable()) {
                throw new DecoderException("Truncated VarLong");
            }
            int part = buf.readUnsignedByte();
            if (shift == 63 && part > 1) {
                throw new DecoderException("VarLong exceeds 64 bits");
            }
            result |= (long) (part & 0x7F) << shift;
            if ((part & 0x80) == 0) {
                return result;
            }
        }
        throw new DecoderException("VarLong exceeds ten bytes");
    }

    public static void writeUtf8(ByteBuf buf, String text) {
        writeUtf8(buf, text, MAX_UTF8_BYTES);
    }

    public static void writeUtf8(ByteBuf buf, String text, int maxBytes) {
        checkLimit(maxBytes);
        if (text.length() > maxBytes) {
            throw new IllegalArgumentException("String exceeds UTF-8 byte limit");
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) {
            throw new IllegalArgumentException("String exceeds UTF-8 byte limit");
        }
        writeVarLong(buf, bytes.length);
        buf.writeBytes(bytes);
    }

    public static String readUtf8(ByteBuf buf) {
        return readUtf8(buf, MAX_UTF8_BYTES);
    }

    public static String readUtf8(ByteBuf buf, int maxBytes) {
        checkLimit(maxBytes);
        long length = readVarLong(buf);
        if (length < 0 || length > maxBytes || length > buf.readableBytes()) {
            throw new DecoderException("Invalid UTF-8 byte count: " + length);
        }
        int size = (int) length;
        try {
            String result = StandardCharsets.UTF_8.newDecoder().decode(buf.nioBuffer(buf.readerIndex(), size)).toString();
            buf.skipBytes(size);
            return result;
        } catch (CharacterCodingException ex) {
            throw new DecoderException("Invalid UTF-8", ex);
        }
    }

    private static void checkLimit(int maxBytes) {
        if (maxBytes < 0 || maxBytes > MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("Invalid UTF-8 byte limit: " + maxBytes);
        }
    }

    public static void writeResourceLocation(ByteBuf buf, ResourceLocation id) {
        writeUtf8(buf, id.toString());
    }

    public static ResourceLocation readResourceLocation(ByteBuf buf) {
        return new ResourceLocation(readUtf8(buf));
    }

    public static void writeBlockPos(ByteBuf buf, BlockPos pos) {
        buf.writeLong(pos.toLong());
    }

    public static BlockPos readBlockPos(ByteBuf buf) {
        if (buf.readableBytes() < Long.BYTES) {
            throw new DecoderException("Truncated BlockPos");
        }
        return BlockPos.fromLong(buf.readLong());
    }
}
