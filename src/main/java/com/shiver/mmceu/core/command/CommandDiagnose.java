package com.shiver.mmceu.core.command;

import net.minecraft.command.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktStructureDiagnostic;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.IncrementalStructureValidator;
import com.shiver.mmceu.structure.StructureEventHook;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import java.util.UUID;
import java.util.function.Consumer;

public final class CommandDiagnose extends CommandBase {
    @Override public String getName() { return "mm-diagnose"; }
    @Override public String getUsage(ICommandSender sender) { return "/mm-diagnose [x y z]"; }
    @Override public int getRequiredPermissionLevel() { return com.shiver.mmceu.core.config.MMCEUConfig.current.server.commandPermission; }

    public static boolean request(TileController tile, IncrementalStructureValidator validator, UUID id,
                                  Consumer<PktStructureDiagnostic> reply) {
        if (tile.isInvalid() || tile.structure() == null || tile.structure().compiledStructure() == null) return false;
        return validator.requestDiagnostic(tile.structure(), id, faults ->
                reply.accept(new PktStructureDiagnostic(tile.getPos(), tile.machineId(), tile.facing(), faults)));
    }
    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        EntityPlayerMP player = getCommandSenderAsPlayer(sender);
        WorldServer world = player.getServerWorld();
        BlockPos pos;
        if (args.length == 3) pos = parseBlockPos(sender, args, 0, false);
        else if (args.length == 0) {
            Vec3d eyes = player.getPositionEyes(1);
            RayTraceResult hit = world.rayTraceBlocks(eyes, eyes.add(player.getLookVec().scale(8)));
            if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK) throw new WrongUsageException(getUsage(sender));
            pos = hit.getBlockPos();
        } else throw new WrongUsageException(getUsage(sender));
        if (!world.isBlockLoaded(pos) || !(world.getTileEntity(pos) instanceof TileController controller))
            throw new CommandException("未找到已加载的控制器");
        UUID id = player.getUniqueID();
        if (!request(controller, StructureEventHook.forWorld(world).validator(), id, packet -> {
            EntityPlayerMP target = server.getPlayerList().getPlayerByUUID(id);
            if (target == null || target.world != world || controller.isInvalid()) return;
            MMCEUNetwork.CHANNEL.sendTo(packet, target);
            target.sendMessage(new TextComponentString(packet.machineId() + "  故障格 " + packet.diagnostic().totalFaults));
        })) throw new CommandException("机器定义不可用或部分区块未加载");
        sender.sendMessage(new TextComponentString("已安排完整结构诊断"));
    }
}
