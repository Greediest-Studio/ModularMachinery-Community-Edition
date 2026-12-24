package com.shiver.mmceu.core.command;

import net.minecraft.command.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import com.google.gson.JsonObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

public final class CommandHand extends CommandBase {
    @Override public String getName() { return "mm-hand"; }
    @Override public String getUsage(ICommandSender sender) { return "/mm-hand"; }
    @Override public int getRequiredPermissionLevel() { return 0; }
    public static String format(ItemStack stack) {
        if (stack.isEmpty()) return "空手";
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
        sender.sendMessage(new TextComponentString(format(getCommandSenderAsPlayer(sender).getHeldItemMainhand())));
    }
}
