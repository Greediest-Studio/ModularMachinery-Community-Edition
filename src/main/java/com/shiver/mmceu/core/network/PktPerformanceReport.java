package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.*;

public final class PktPerformanceReport implements IMessage, IMessageHandler<PktPerformanceReport, IMessage> {
    private String text;
    public PktPerformanceReport() {}
    public PktPerformanceReport(String text) { this.text = text; }

    @Override public void fromBytes(ByteBuf buf) { text = PacketBufUtil.readUtf8(buf); }
    @Override public void toBytes(ByteBuf buf) { PacketBufUtil.writeUtf8(buf, text); }
    @Override public IMessage onMessage(PktPerformanceReport message, MessageContext ctx) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.player != null) mc.player.sendMessage(new net.minecraft.util.text.TextComponentString(message.text));
        });
        return null;
    }
}
