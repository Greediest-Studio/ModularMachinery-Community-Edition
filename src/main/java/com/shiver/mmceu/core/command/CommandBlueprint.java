package com.shiver.mmceu.core.command;

import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentTranslation;

public final class CommandBlueprint extends CommandBase {
    @Override public String getName() { return "mm-blueprint"; }
    @Override public java.util.List<String> getAliases() { return java.util.Collections.singletonList("mm-get_blueprint"); }
    @Override public String getUsage(ICommandSender sender) { return "command.mmceu.blueprint.usage"; }
    @Override public int getRequiredPermissionLevel() { return 0; }

    public static MachineDefinition find(RegistryHolder holder, String id) {
        RegistrySnapshot current = holder.current();
        return current == null ? null : current.machines.get(NamespaceAliases.parse(id));
    }

    public static TextComponentTranslation describeMessage(MachineDefinition machine) {
        return new TextComponentTranslation("command.mmceu.blueprint.info",
                machine.meta.id.toString(),
                machine.meta.localizedName(),
                machine.blueprint.core.size(),
                machine.blueprint.patterns.size(),
                machine.behavior.defaultParallelLimit);
    }

    public static String describe(MachineDefinition machine) {
        return machine.meta.id + " " + machine.meta.localizedName()
                + " fixed=" + machine.blueprint.core.size()
                + " dynamic=" + machine.blueprint.patterns.size()
                + " parallel=" + machine.behavior.defaultParallelLimit;
    }

    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length < 1 || args.length > 2 || args.length == 2 && !"give".equals(args[1]))
            throw new WrongUsageException(getUsage(sender));
        MachineDefinition machine = find(RegistryHolder.GLOBAL, args[0]);
        if (machine == null) throw new CommandException("command.mmceu.blueprint.not_found", args[0]);
        if (args.length == 2) {
            if (!sender.canUseCommand(2, getName())) throw new CommandException("commands.generic.permission");
            EntityPlayerMP player = getCommandSenderAsPlayer(sender);
            ItemStack blueprint = new ItemStack(ModContent.blueprint());
            ItemBlueprint.setAssociatedMachine(blueprint, machine.meta.id);
            if (!player.addItemStackToInventory(blueprint)) throw new CommandException("command.mmceu.blueprint.inventory_full");
        }
        sender.sendMessage(describeMessage(machine));
    }
}
