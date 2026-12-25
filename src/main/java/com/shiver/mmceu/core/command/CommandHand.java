package com.shiver.mmceu.core.command;

import com.google.gson.JsonObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentTranslation;

public final class CommandHand extends CommandBase {
    @Override public String getName() { return "mm-hand"; }
    @Override public String getUsage(ICommandSender sender) { return "command.mmceu.hand.usage"; }
    @Override public int getRequiredPermissionLevel() { return 0; }

    public static TextComponentTranslation formatMessage(ItemStack stack) {
        if (stack.isEmpty()) return new TextComponentTranslation("command.mmceu.hand.empty");
        JsonObject entry = new JsonObject();
        String id = String.valueOf(stack.getItem().getRegistryName());
        entry.addProperty("item", id);
        entry.addProperty("meta", stack.getMetadata());
        entry.addProperty("amount", stack.getCount());
        if (stack.hasTagCompound()) entry.addProperty("nbt", stack.getTagCompound().toString());
        if (stack.getItem() instanceof ItemBlock item) {
            IBlockState state = item.getBlock().getStateFromMeta(item.getMetadata(stack.getMetadata()));
            return new TextComponentTranslation("command.mmceu.hand.block",
                    id, stack.getMetadata(), stack.getCount(), entry.toString(), state.toString());
        }
        return new TextComponentTranslation("command.mmceu.hand.item",
                id, stack.getMetadata(), stack.getCount(), entry.toString());
    }

    public static String format(ItemStack stack) {
        if (stack.isEmpty()) return "Empty";
        JsonObject entry = new JsonObject();
        String id = String.valueOf(stack.getItem().getRegistryName());
        entry.addProperty("item", id);
        entry.addProperty("meta", stack.getMetadata());
        entry.addProperty("amount", stack.getCount());
        if (stack.hasTagCompound()) entry.addProperty("nbt", stack.getTagCompound().toString());
        String block = "";
        if (stack.getItem() instanceof ItemBlock item) {
            IBlockState state = item.getBlock().getStateFromMeta(item.getMetadata(stack.getMetadata()));
            block = "  Block " + state;
        }
        return "CT <" + id + ":" + stack.getMetadata() + "> * " + stack.getCount() + "  JSON " + entry + block;
    }

    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length != 0) throw new WrongUsageException(getUsage(sender));
        sender.sendMessage(formatMessage(getCommandSenderAsPlayer(sender).getHeldItemMainhand()));
    }
}
