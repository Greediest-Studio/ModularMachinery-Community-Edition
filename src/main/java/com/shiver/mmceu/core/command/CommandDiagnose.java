package com.shiver.mmceu.core.command;

import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktStructureDiagnostic;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.validation.IncrementalStructureValidator;
import com.shiver.mmceu.structure.validation.StructureEventHook;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

public final class CommandDiagnose extends CommandBase {
    @Override
    public String getName() {
        return "mm-diagnose";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "command.mmceu.diagnose.usage";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return com.shiver.mmceu.core.config.MMCEUConfig.current.server.commandPermission;
    }

    public static boolean request(
            TileController tile,
            IncrementalStructureValidator validator,
            UUID id,
            Consumer<PktStructureDiagnostic> reply) {
        if (tile.isInvalid() || tile.structure() == null || tile.structure().compiledStructure() == null) {
            return false;
        }
        return validator.requestDiagnostic(
                tile.structure(),
                id,
                faults -> reply.accept(
                        new PktStructureDiagnostic(tile.getPos(), tile.machineId(), tile.facing(), faults)));
    }

    public static ITextComponent formatCause(String key, String detail) {
        TextComponentTranslation reason = new TextComponentTranslation(key);
        if (detail != null && !detail.isEmpty()) {
            boolean translatable = com.shiver.mmceu.recipe.DiagnosticText.isKey(detail);
            reason.appendText(" · ");
            if (translatable) {
                reason.appendSibling(new TextComponentTranslation(detail));
            } else {
                reason.appendText(detail);
            }
        }
        return reason;
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        EntityPlayerMP player = getCommandSenderAsPlayer(sender);
        WorldServer world = player.getServerWorld();
        BlockPos pos;
        if (args.length == 3) {
            pos = parseBlockPos(sender, args, 0, false);
        } else if (args.length == 0) {
            Vec3d eyes = player.getPositionEyes(1);
            RayTraceResult hit =
                    world.rayTraceBlocks(eyes, eyes.add(player.getLookVec().scale(8)));
            if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK) {
                throw new WrongUsageException(getUsage(sender));
            }
            pos = hit.getBlockPos();
        } else {
            throw new WrongUsageException(getUsage(sender));
        }
        if (!world.isBlockLoaded(pos) || !(world.getTileEntity(pos) instanceof TileController controller)) {
            throw new CommandException("command.mmceu.diagnose.no_controller");
        }
        UUID id = player.getUniqueID();
        if (!request(controller, StructureEventHook.forWorld(world).validator(), id, packet -> {
            EntityPlayerMP target = server.getPlayerList().getPlayerByUUID(id);
            if (target == null || target.world != world || controller.isInvalid()) {
                return;
            }
            MMCEUNetwork.CHANNEL.sendTo(packet, target);
            var cause = com.shiver.mmceu.recipe.RecipeDiagnosticProbe.request(controller);
            if (!cause.key.isEmpty()) {
                target.sendMessage(formatCause(cause.key, cause.detail));
            }
            target.sendMessage(new TextComponentTranslation(
                    "command.mmceu.diagnose.result", packet.machineId().toString(), packet.diagnostic().totalFaults));
        })) {
            throw new CommandException("command.mmceu.diagnose.unavailable");
        }
        sender.sendMessage(new TextComponentTranslation("command.mmceu.diagnose.scheduled"));
    }
}
