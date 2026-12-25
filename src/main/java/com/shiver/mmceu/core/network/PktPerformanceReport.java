package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktPerformanceReport implements IMessage, IMessageHandler<PktPerformanceReport, IMessage> {
    private String text;

    public PktPerformanceReport() {}

    public PktPerformanceReport(String text) {
        this.text = text;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        text = PacketBufUtil.readUtf8(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        PacketBufUtil.writeUtf8(buf, text);
    }

    @Override
    public IMessage onMessage(PktPerformanceReport message, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) {
            Client.handle(message);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void handle(PktPerformanceReport message) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.player != null) {
                    mc.player.sendMessage(new TextComponentString(message.text));
                }
            });
        }
    }
}
