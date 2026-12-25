package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktAssemblyReport implements IMessage, IMessageHandler<PktAssemblyReport, IMessage> {
    private String text;
    public PktAssemblyReport() {}
    public PktAssemblyReport(String text) { this.text = text; }
    public PktAssemblyReport(com.shiver.mmceu.assembly.AssemblySession session) {
        this(session.mode + " " + session.status() + " (" + session.changed() + " changed, " + session.remaining() + " remaining)");
        com.shiver.mmceu.assembly.AssemblySession.Shortage shortage = session.shortage();
        if (shortage != null) text += " " + shortage.amount + " x " + (shortage.material.isFluid()
                ? shortage.material.fluid().getLocalizedName() : shortage.material.item().getDisplayName());
    }

    @Override public void fromBytes(ByteBuf buf) { text = PacketBufUtil.readUtf8(buf); }
    @Override public void toBytes(ByteBuf buf) { PacketBufUtil.writeUtf8(buf, text); }
    @Override public IMessage onMessage(PktAssemblyReport message, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) Client.handle(message);
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void handle(PktAssemblyReport message) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.player != null) mc.player.sendStatusMessage(new TextComponentString(message.text), true);
            });
        }
    }
}
