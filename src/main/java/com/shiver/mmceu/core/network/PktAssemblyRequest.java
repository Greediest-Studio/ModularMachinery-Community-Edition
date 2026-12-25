package com.shiver.mmceu.core.network;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.assembly.*;
import com.shiver.mmceu.assembly.source.*;
import com.shiver.mmceu.compat.ae2.AE2WirelessMaterialSource;
import com.shiver.mmceu.core.item.ItemConstructTool;
import com.shiver.mmceu.structure.CompiledStructure;
import net.minecraft.util.EnumHand;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import java.util.*;

@Mod.EventBusSubscriber(modid = "mmceu")
public final class PktAssemblyRequest extends TileRequest<PktAssemblyRequest> {
    private static final Map<WorldServer, Queue> QUEUES = new IdentityHashMap<>();
    private static final class Queue {
        final AssemblyManager manager = new AssemblyManager();
        final Map<UUID, AssemblySession> jobs = new HashMap<>();
    }
    public PktAssemblyRequest() {}
    public PktAssemblyRequest(BlockPos pos, EnumHand hand, boolean dismantle) {
        super(pos, (hand == EnumHand.OFF_HAND ? 2 : 0) | (dismantle ? 1 : 0));
    }

    @Override protected void apply(EntityPlayerMP player, TileEntity target) {
        if (!(target instanceof TileController tile) || tile.structure() == null || (action & ~3) != 0
                || !(player.getHeldItem(action >= 2 ? EnumHand.OFF_HAND : EnumHand.MAIN_HAND)
                .getItem() instanceof ItemConstructTool)) return;
        CompiledStructure structure = tile.structure().compiledStructure();
        if (structure == null) return;
        Queue queue = QUEUES.computeIfAbsent(player.getServerWorld(), w -> new Queue());
        UUID id = player.getUniqueID();
        if (queue.jobs.containsKey(id)) {
            queue.manager.cancel(id);
            queue.jobs.remove(id);
            return;
        }
        int[] active = tile.structure().activeDynamicRepeats();
        int[] repeats = new int[structure.dynamicPatternCount()];
        for (int i = 0; i < repeats.length; i++)
            repeats[i] = Math.max(structure.dynamicPattern(i).minRepeats, i < active.length ? active[i] : 0);
        MaterialSource sources = Loader.isModLoaded("appliedenergistics2")
                ? CompositeMaterialSource.forPlayer(player, new AE2WirelessMaterialSource(player))
                : CompositeMaterialSource.forPlayer(player);
        AssemblySession job = new AssemblySession(id, (action & 1) != 0 ? AssemblySession.Mode.DISASSEMBLE
                : AssemblySession.Mode.ASSEMBLE, player.isCreative(), new AssemblyPlan(structure, repeats, tile.structure().activeDynamicDirections()),
                pos.getX(), pos.getY(), pos.getZ(), sources);
        queue.jobs.put(id, job);
        queue.manager.start(job);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        QUEUES.forEach((world, queue) -> {
            if (queue.jobs.isEmpty()) return;
            queue.jobs.keySet().removeIf(id -> {
                if (world.getPlayerEntityByUUID(id) != null) return false;
                queue.manager.cancel(id);
                return true;
            });
            queue.manager.tickAll(new WorldAssemblyAccess(world));
            queue.jobs.values().removeIf(job -> {
                if (job.status() == AssemblySession.Status.RUNNING) return false;
                if (world.getPlayerEntityByUUID(job.playerId) instanceof EntityPlayerMP player)
                    MMCEUNetwork.CHANNEL.sendTo(new PktAssemblyReport(job), player);
                return true;
            });
        });
    }
    @SubscribeEvent public static void unload(WorldEvent.Unload event) { QUEUES.remove(event.getWorld()); }

    public static void stopAll() {
        for (Queue queue : QUEUES.values()) queue.jobs.keySet().forEach(queue.manager::cancel);
        QUEUES.clear();
    }
}
