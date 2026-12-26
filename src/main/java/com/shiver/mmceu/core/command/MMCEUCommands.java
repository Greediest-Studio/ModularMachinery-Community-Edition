package com.shiver.mmceu.core.command;

import java.util.*;
import net.minecraft.command.*;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;

public final class MMCEUCommands extends CommandBase {
    private final Map<String, ICommand> commands = new LinkedHashMap<>();

    public MMCEUCommands(CommandReload reload) {
        this(reload, new CommandSyntax());
    }

    public MMCEUCommands(CommandReload reload, CommandSyntax syntax) {
        for (ICommand cmd : Arrays.asList(
                new CommandPerf(), new CommandDiagnose(), new CommandBlueprint(), new CommandHand(), syntax, reload)) {
            if (cmd != null) commands.put(cmd.getName().substring(3), cmd);
        }
    }

    public static void register(FMLServerStartingEvent event, CommandReload reload) {
        register(event, reload, new CommandSyntax());
    }

    public static void register(FMLServerStartingEvent event, CommandReload reload, CommandSyntax syntax) {
        MMCEUCommands tree = new MMCEUCommands(reload, syntax);
        event.registerServerCommand(tree);
        tree.commands.values().forEach(event::registerServerCommand);
    }

    @Override
    public String getName() {
        return "mmceu";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/mmceu <" + String.join("|", commands.keySet()) + ">";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public List<String> getTabCompletions(
            MinecraftServer server, ICommandSender sender, String[] args, net.minecraft.util.math.BlockPos pos) {
        if (args.length != 1) {
            return Collections.emptyList();
        }
        List<String> allowed = new ArrayList<>();
        commands.forEach((name, cmd) -> {
            if (cmd.checkPermission(server, sender)) {
                allowed.add(name);
            }
        });
        return getListOfStringsMatchingLastWord(args, allowed);
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        ICommand cmd = args.length == 0 ? null : commands.get(args[0].toLowerCase(Locale.ROOT));
        if (cmd == null) {
            throw new WrongUsageException(getUsage(sender));
        }
        if (!cmd.checkPermission(server, sender)) {
            throw new CommandException("commands.generic.permission");
        }
        cmd.execute(server, sender, Arrays.copyOfRange(args, 1, args.length));
    }
}
