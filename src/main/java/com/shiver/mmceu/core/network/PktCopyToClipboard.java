package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.*;

public final class PktCopyToClipboard implements IMessage, IMessageHandler<PktCopyToClipboard, IMessage> {
    private String text;
    public PktCopyToClipboard() {}
    public PktCopyToClipboard(String text) { this.text = text; }

    @Override public void fromBytes(ByteBuf buf) { text = PacketBufUtil.readUtf8(buf); }
    @Override public void toBytes(ByteBuf buf) { PacketBufUtil.writeUtf8(buf, text); }
    @Override public IMessage onMessage(PktCopyToClipboard message, MessageContext ctx) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            net.minecraft.client.gui.GuiScreen.setClipboardString(message.text);
        });
        return null;
    }
}
