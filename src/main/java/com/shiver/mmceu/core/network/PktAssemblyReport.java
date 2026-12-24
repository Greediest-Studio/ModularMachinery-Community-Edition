package com.shiver.mmceu.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.*;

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
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.player != null) mc.player.sendStatusMessage(new net.minecraft.util.text.TextComponentString(message.text), true);
        });
        return null;
    }
}
