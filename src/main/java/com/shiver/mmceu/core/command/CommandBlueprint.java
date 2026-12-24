package com.shiver.mmceu.core.command;

import com.shiver.mmceu.core.block.ModContent;

import com.shiver.mmceu.core.item.ItemBlueprint;

import net.minecraft.command.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

public final class CommandBlueprint extends CommandBase {
    @Override public String getName() { return "mm-blueprint"; }
    @Override public String getUsage(ICommandSender sender) { return "/mm-blueprint <machine> [give]"; }
    @Override public int getRequiredPermissionLevel() { return 0; }
    public static MachineDefinition find(RegistryHolder holder, String id) {
        RegistrySnapshot current = holder.current();
        return current == null ? null : current.machines.get(NamespaceAliases.parse(id));
    }
    public static String describe(MachineDefinition machine) {
        return machine.meta.id + " " + machine.meta.displayName + "  固定格 " + machine.blueprint.core.size()
                + "  动态段 " + machine.blueprint.patterns.size() + "  并行上限 " + machine.behavior.defaultParallelLimit;
    }
    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length < 1 || args.length > 2 || args.length == 2 && !"give".equals(args[1]))
            throw new WrongUsageException(getUsage(sender));
        MachineDefinition machine = find(RegistryHolder.GLOBAL, args[0]);
        if (machine == null) throw new CommandException("未知机器 %s", args[0]);
        if (args.length == 2) {
            if (!sender.canUseCommand(2, getName())) throw new CommandException("commands.generic.permission");
            EntityPlayerMP player = getCommandSenderAsPlayer(sender);
            ItemStack blueprint = new ItemStack(ModContent.blueprint());
            ItemBlueprint.setAssociatedMachine(blueprint, machine.meta.id);
            if (!player.addItemStackToInventory(blueprint)) throw new CommandException("背包空间不足");
        }
        sender.sendMessage(new TextComponentString(describe(machine)));
    }
}
