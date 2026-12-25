package com.shiver.mmceu.core.command;

import com.shiver.mmceu.recipe.loader.LoadReport;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentTranslation;

import java.util.function.Function;
import java.util.logging.Logger;

public final class CommandReload extends CommandBase {
    private final Function<ICommandSender, LoadReport> reload;

    public CommandReload(Function<ICommandSender, LoadReport> reload) { this.reload = reload; }

    @Override public String getName() { return "mm-reload"; }
    @Override public String getUsage(ICommandSender sender) { return "command.mmceu.reload.usage"; }
    @Override public int getRequiredPermissionLevel() { return com.shiver.mmceu.core.config.MMCEUConfig.current.server.commandPermission; }

    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
        report(sender, reload.apply(sender));
    }

    public static void report(ICommandSender sender, LoadReport report) {
        Logger log = Logger.getLogger("mmceu");
        String summary = (report.valid() ? "MMCEU registry published" : "MMCEU reload rejected, registry unchanged")
                + " (" + report.errors + " errors, " + report.warnings + " warnings)";
        log.info(summary);
        if (sender != null) {
            sender.sendMessage(new TextComponentTranslation(
                    report.valid() ? "command.mmceu.reload.success" : "command.mmceu.reload.rejected",
                    report.errors, report.warnings));
        }
        for (int i = 0; i < report.diagnostics.size(); i++) {
            String line = report.diagnostics.get(i).toString();
            log.warning(line);
            if (sender != null && i < 5) {
                sender.sendMessage(new TextComponentTranslation("command.mmceu.reload.diagnostic", line));
            }
        }
    }
}
