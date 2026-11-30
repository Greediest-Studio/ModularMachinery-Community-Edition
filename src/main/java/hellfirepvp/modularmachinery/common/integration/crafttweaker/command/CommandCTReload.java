package hellfirepvp.modularmachinery.common.integration.crafttweaker.command;

import hellfirepvp.modularmachinery.common.integration.ModIntegrationCrafttweaker;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextFormatting;

import static crafttweaker.mc1120.commands.SpecialMessagesChat.getNormalMessage;

/**
 * Reloads MMCE machines and recipes along with reloadable scripts.
 */
public class CommandCTReload extends CommandBase {

    @Override
    public String getName() {
        return "mm-reload";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "command.modularmachinery.reload";
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
        if (server.isDedicatedServer()) {
            sender.sendMessage(getNormalMessage(TextFormatting.RED + "DedicatedServer detected! May be cause issues!"));
        }

        ModIntegrationCrafttweaker.reloadFromMMCommand(sender);
    }
}
