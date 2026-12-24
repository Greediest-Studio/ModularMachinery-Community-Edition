package com.shiver.mmceu.core.command;

import net.minecraft.command.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.ControllerWorld;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import java.util.*;

public final class CommandPerf extends CommandBase {
    @Override public String getName() { return "mm-perf"; }
    @Override public String getUsage(ICommandSender sender) { return "/mm-perf [1-100]"; }
    @Override public int getRequiredPermissionLevel() { return MMCEUConfig.current.server.commandPermission; }

    private static final class Entry {
        final TileController tile;
        final double average;
        Entry(TileController tile) { this.tile = tile; average = tile.metrics().timings().avgMicros; }
    }
    public static List<String> report(MachineRuntimeScheduler.Stats stats, Iterable<? extends TileEntity> tiles, int limit) {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "SLEEP=%d TIMED_WAIT=%d ACTIVE_TICK=%d submitted=%d committed=%d deferred=%d CAS=%d",
                stats.sleepingCount, stats.timedWaitCount, stats.activeTickCount, stats.asyncSubmitted,
                stats.committedCount, stats.deferredCommits, stats.casConflicts));
        List<Entry> ranked = new ArrayList<>();
        for (TileEntity tile : tiles) {
            if (tile instanceof TileController controller && !controller.isInvalid() && controller.structure() != null)
                ranked.add(new Entry(controller));
        }
        ranked.sort(Comparator.comparingDouble((Entry e) -> e.average).reversed().thenComparingLong(e -> e.tile.schedulerId()));
        for (int i = 0; i < Math.min(limit, ranked.size()); i++) {
            Entry e = ranked.get(i);
            lines.add(String.format(Locale.ROOT, "#%d %s [%d,%d,%d] Avg %.2f µs", i + 1, e.tile.machineId(),
                    e.tile.getPos().getX(), e.tile.getPos().getY(), e.tile.getPos().getZ(), e.average));
        }
        return lines;
    }
    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length > 1) throw new WrongUsageException(getUsage(sender));
        int n = args.length == 0 ? MMCEUConfig.current.server.perfTopN : parseInt(args[0], 1, 100);
        WorldServer world = (WorldServer) sender.getEntityWorld();
        MachineRuntimeScheduler scheduler = ControllerWorld.existing(world);
        if (scheduler == null) { sender.sendMessage(new TextComponentString("当前维度没有运行中的控制器")); return; }
        List<String> lines = report(scheduler.stats(), world.loadedTileEntityList, n);
        if (sender instanceof net.minecraft.entity.player.EntityPlayerMP player) {
            com.shiver.mmceu.core.network.MMCEUNetwork.CHANNEL.sendTo(
                    new com.shiver.mmceu.core.network.PktPerformanceReport(String.join("\n", lines)), player);
        } else for (String line : lines) sender.sendMessage(new TextComponentString(line));
    }
}
