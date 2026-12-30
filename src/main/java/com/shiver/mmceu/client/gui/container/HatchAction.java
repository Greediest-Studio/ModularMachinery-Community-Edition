package com.shiver.mmceu.client.gui.container;

import com.shiver.mmceu.core.network.PacketBufUtil;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

public final class HatchAction implements IMessage, IMessageHandler<HatchAction, IMessage> {
    private static final int MAX_TEXT_LENGTH = 256;

    public enum Kind {
        TEMPLATE,
        MODE,
        CONTROL,
        TEXT,
        TANK_SCROLL,
        TANK_INTERACT,
        SET_PARALLEL,
        SET_GROUP_ID,
        SET_GROUP_ISOLATED,
        SET_SMART_VALUE
    }

    private int window, index, amount;
    private Kind kind;
    private ItemStack template = ItemStack.EMPTY;
    private String text = "";

    public HatchAction() {}

    public HatchAction(int window, Kind kind, int index, int amount, ItemStack template) {
        this(window, kind, index, amount, template, "");
    }

    public HatchAction(int window, Kind kind, int index, int amount, ItemStack template, String text) {
        this.window = window;
        this.kind = kind;
        this.index = index;
        this.amount = amount;
        this.template = template == null ? ItemStack.EMPTY : template;
        this.text = text == null ? "" : (text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text);
    }

    public static HatchAction setTemplate(int window, int index, int amount, ItemStack template) {
        return new HatchAction(window, Kind.TEMPLATE, index, amount, template == null ? ItemStack.EMPTY : template, "");
    }

    public static HatchAction setMode(int window, boolean output) {
        return new HatchAction(window, Kind.MODE, 0, output ? 1 : 0, ItemStack.EMPTY);
    }

    public static HatchAction setText(int window, int index, String text) {
        return new HatchAction(window, Kind.TEXT, index, 0, ItemStack.EMPTY, text);
    }

    public static HatchAction scrollTank(int window, int index, int steps) {
        return new HatchAction(window, Kind.TANK_SCROLL, index, steps, ItemStack.EMPTY);
    }

    public static HatchAction interactTank(int window) {
        return new HatchAction(window, Kind.TANK_INTERACT, 0, 0, ItemStack.EMPTY);
    }

    public static HatchAction setParallel(int window, int value) {
        return new HatchAction(window, Kind.SET_PARALLEL, 0, value, ItemStack.EMPTY);
    }

    public static HatchAction setGroupId(int window, int groupId) {
        return new HatchAction(window, Kind.SET_GROUP_ID, 0, groupId, ItemStack.EMPTY);
    }

    public static HatchAction setGroupIsolated(int window, boolean isolated) {
        return new HatchAction(window, Kind.SET_GROUP_ISOLATED, 0, isolated ? 1 : 0, ItemStack.EMPTY);
    }

    public static HatchAction setSmartValue(int window, float value) {
        return new HatchAction(window, Kind.SET_SMART_VALUE, 0, Float.floatToRawIntBits(value), ItemStack.EMPTY);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(window).writeByte(kind.ordinal()).writeInt(index).writeInt(amount);
        if (kind == Kind.TEMPLATE) {
            ByteBufUtils.writeItemStack(buf, template);
        } else if (kind == Kind.TEXT) {
            PacketBufUtil.writeUtf8(buf, text);
        }
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        window = buf.readInt();
        int op = buf.readUnsignedByte();
        if (op >= Kind.values().length) {
            throw new IllegalArgumentException("Bad hatch operation");
        }
        kind = Kind.values()[op];
        index = buf.readInt();
        amount = buf.readInt();
        if (kind == Kind.TEMPLATE) {
            template = ByteBufUtils.readItemStack(buf);
        } else if (kind == Kind.TEXT) {
            String decoded = PacketBufUtil.readUtf8(buf);
            text = decoded.length() > MAX_TEXT_LENGTH ? decoded.substring(0, MAX_TEXT_LENGTH) : decoded;
        }
    }

    @Override
    public IMessage onMessage(HatchAction message, MessageContext context) {
        EntityPlayerMP player = context.getServerHandler().player;
        player.getServerWorld().addScheduledTask(() -> {
            if (!(player.openContainer instanceof HatchContainer)) {
                return;
            }
            HatchContainer panel = (HatchContainer) player.openContainer;
            if (panel.windowId != message.window
                    || !panel.canInteractWith(player)
                    || !player.world.isBlockModifiable(player, panel.tile.getPos())) {
                return;
            }
            if (message.kind == Kind.TEXT) {
                panel.changeText(message.index, message.text);
            } else {
                panel.change(player, message.kind, message.index, message.amount, message.template);
            }
        });
        return null;
    }
}
