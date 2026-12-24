package com.shiver.mmceu.client.gui;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Carries a template only. Never place a client-supplied stack into real storage. */
public final class HatchAction implements IMessage, IMessageHandler<HatchAction, IMessage> {
    enum Kind { TEMPLATE, MODE, CONTROL }
    private int window, index, amount;
    private Kind kind;
    private ItemStack template = ItemStack.EMPTY;

    public HatchAction() {}
    HatchAction(int window, Kind kind, int index, int amount, ItemStack template) {
        this.window = window;
        this.kind = kind;
        this.index = index;
        this.amount = amount;
        this.template = template;
    }
    @Override public void toBytes(ByteBuf buf) {
        buf.writeInt(window).writeByte(kind.ordinal()).writeInt(index).writeInt(amount);
        if (kind == Kind.TEMPLATE) ByteBufUtils.writeItemStack(buf, template);
    }
    @Override public void fromBytes(ByteBuf buf) {
        window = buf.readInt();
        int op = buf.readUnsignedByte();
        if (op >= Kind.values().length) throw new IllegalArgumentException("Bad hatch operation");
        kind = Kind.values()[op];
        index = buf.readInt();
        amount = buf.readInt();
        if (kind == Kind.TEMPLATE) template = ByteBufUtils.readItemStack(buf);
    }
    @Override public IMessage onMessage(HatchAction message, MessageContext context) {
        EntityPlayerMP player = context.getServerHandler().player;
        player.getServerWorld().addScheduledTask(() -> {
            if (!(player.openContainer instanceof HatchContainer)) return;
            HatchContainer panel = (HatchContainer) player.openContainer;
            if (panel.windowId != message.window || !panel.canInteractWith(player)
                    || !player.world.isBlockModifiable(player, panel.tile.getPos())) return;
            panel.change(message.kind, message.index, message.amount, message.template);
        });
        return null;
    }
}
