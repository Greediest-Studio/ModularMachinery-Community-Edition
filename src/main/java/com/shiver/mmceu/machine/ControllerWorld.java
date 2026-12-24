package com.shiver.mmceu.machine;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import net.minecraft.block.Block;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;

import java.util.IdentityHashMap;
import java.util.Map;

/** Created on the first controller load. Validation runs before the END-phase scheduler. */
@Mod.EventBusSubscriber(modid = MMCEUConstants.MODID)
public final class ControllerWorld {
    private static final Map<World, MachineRuntimeScheduler> SCHEDULERS = new IdentityHashMap<>();
    private ControllerWorld() {}

    @SubscribeEvent public static void registerTile(RegistryEvent.Register<Block> event) {
        GameRegistry.registerTileEntity(TileController.class, new ResourceLocation(MMCEUConstants.MODID, "composite_controller"));
    }

    static MachineRuntimeScheduler scheduler(World world) {
        return SCHEDULERS.computeIfAbsent(world, key -> new MachineRuntimeScheduler(
                Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)), key.getTotalWorldTime()));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void tick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.world instanceof WorldServer)) return;
        MachineRuntimeScheduler scheduler = SCHEDULERS.get(event.world);
        if (scheduler != null) scheduler.tick(scheduler.currentTick() + 1);
    }

    @SubscribeEvent public static void unload(WorldEvent.Unload event) {
        MachineRuntimeScheduler scheduler = SCHEDULERS.remove(event.getWorld());
        if (scheduler != null) scheduler.close();
    }
}
