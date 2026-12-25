package com.shiver.mmceu.core.command;

import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.ControllerWorld;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class CommandPerf extends CommandBase {
    @Override public String getName() { return "mm-perf"; }
    @Override public String getUsage(ICommandSender sender) { return "command.mmceu.perf.usage"; }
    @Override public int getRequiredPermissionLevel() { return MMCEUConfig.current.server.commandPermission; }

    private static final class Entry {
        final TileController tile;
        final double average;
        Entry(TileController tile) { this.tile = tile; average = tile.metrics().timings().avgMicros; }
    }

    public static List<TextComponentTranslation> reportMessages(MachineRuntimeScheduler.Stats stats,
                                                                Iterable<? extends TileEntity> tiles, int limit) {
        List<TextComponentTranslation> lines = new ArrayList<>();
        lines.add(new TextComponentTranslation("command.mmceu.perf.summary",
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
            lines.add(new TextComponentTranslation("command.mmceu.perf.entry",
                    i + 1, e.tile.machineId().toString(),
                    e.tile.getPos().getX(), e.tile.getPos().getY(), e.tile.getPos().getZ(),
                    String.format(Locale.ROOT, "%.2f", e.average)));
        }
        return lines;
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
        if (scheduler == null) {
            sender.sendMessage(new TextComponentTranslation("command.mmceu.perf.empty"));
            return;
        }
        for (TextComponentTranslation line : reportMessages(scheduler.stats(), world.loadedTileEntityList, n)) {
            sender.sendMessage(line);
        }
    }
}
