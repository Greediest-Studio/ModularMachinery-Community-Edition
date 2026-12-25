package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktCopyToClipboard implements IMessage, IMessageHandler<PktCopyToClipboard, IMessage> {
    public static final int MAX_COMPRESSED_BYTES = 512 * 1024;
    public static final int MAX_DECOMPRESSED_BYTES = 4 * 1024 * 1024;

    private String text = "";

    public PktCopyToClipboard() {}

    public PktCopyToClipboard(String text) {
        this.text = text == null ? "" : text;
    }

    public String text() {
        return text;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        if (raw.length > MAX_DECOMPRESSED_BYTES) {
            throw new IllegalArgumentException("Clipboard payload exceeds max size: " + raw.length);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(raw.length, 4096));
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(raw);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to compress clipboard payload", ex);
        }
        byte[] compressed = out.toByteArray();
        if (compressed.length > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException(
                    "Compressed clipboard payload exceeds max wire size: " + compressed.length);
        }
        PacketBufUtil.writeVarLong(buf, compressed.length);
        buf.writeBytes(compressed);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        long len = PacketBufUtil.readVarLong(buf);
        if (len < 0 || len > MAX_COMPRESSED_BYTES || len > buf.readableBytes()) {
            throw new DecoderException("Invalid compressed clipboard payload length: " + len);
        }
        byte[] compressed = new byte[(int) len];
        buf.readBytes(compressed);
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(compressed.length * 4, 65536));
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            byte[] chunk = new byte[4096];
            int total = 0;
            int read;
            while ((read = gzip.read(chunk)) >= 0) {
                total += read;
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw new DecoderException("Decompressed clipboard payload exceeds limit");
                }
                out.write(chunk, 0, read);
            }
        } catch (IOException ex) {
            throw new DecoderException("Corrupt clipboard payload", ex);
        }
        text = new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @Override
    public IMessage onMessage(PktCopyToClipboard message, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) {
            Client.apply(message.text);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void apply(String value) {
            net.minecraft.client.Minecraft.getMinecraft()
                    .addScheduledTask(() -> net.minecraft.client.gui.GuiScreen.setClipboardString(value));
        }
    }
}
