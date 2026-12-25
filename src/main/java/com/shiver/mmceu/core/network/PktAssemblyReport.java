package com.shiver.mmceu.core.network;

import com.shiver.mmceu.assembly.AssemblySession;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class PktAssemblyReport implements IMessage, IMessageHandler<PktAssemblyReport, IMessage> {
    private ITextComponent report;

    public PktAssemblyReport() {}

    public PktAssemblyReport(String text) {
        report = new TextComponentString(text);
    }

    public PktAssemblyReport(AssemblySession session) {
        report = new TextComponentTranslation(
                "message.mmceu.assembly.report",
                new TextComponentTranslation(
                        "message.mmceu.assembly.mode." + session.mode.name().toLowerCase(Locale.ROOT)),
                new TextComponentTranslation("message.mmceu.assembly.status."
                        + session.status().name().toLowerCase(Locale.ROOT)),
                session.changed(),
                session.remaining());
        AssemblySession.Shortage shortage = session.shortage();
        if (shortage == null) {
            return;
        }
        boolean fluid = shortage.material.isFluid();
        ITextComponent material;
        if (fluid) {
            material = new TextComponentTranslation(shortage.material.fluid().getUnlocalizedName());
        } else {
            var stack = shortage.material.item();
            material = stack.hasDisplayName()
                    ? new TextComponentString(stack.getDisplayName())
                    : new TextComponentTranslation(stack.getTranslationKey() + ".name");
        }
        report.appendText(" ")
                .appendSibling(new TextComponentTranslation(
                        fluid ? "message.mmceu.assembly.missing_fluid" : "message.mmceu.assembly.missing_item",
                        shortage.amount,
                        material));
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        report = ITextComponent.Serializer.jsonToComponent(PacketBufUtil.readUtf8(buf));
    }

    @Override
    public void toBytes(ByteBuf buf) {
        PacketBufUtil.writeUtf8(buf, ITextComponent.Serializer.componentToJson(report));
    }

    @Override
    public IMessage onMessage(PktAssemblyReport message, MessageContext ctx) {
        if (ctx.side == Side.CLIENT) {
            Client.handle(message);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void handle(PktAssemblyReport message) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.player != null) {
                    mc.player.sendStatusMessage(message.report, true);
                }
            });
        }
    }
}
