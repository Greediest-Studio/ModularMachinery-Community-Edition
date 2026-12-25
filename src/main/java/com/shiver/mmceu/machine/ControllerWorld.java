package com.shiver.mmceu.machine;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;

@Mod.EventBusSubscriber(modid = MMCEUConstants.MODID)
public final class ControllerWorld {
    private static final Map<World, MachineRuntimeScheduler> SCHEDULERS = new IdentityHashMap<>();

    private ControllerWorld() {}

    @SubscribeEvent
    public static void registerTile(RegistryEvent.Register<Block> event) {
        GameRegistry.registerTileEntity(
                TileController.class, new ResourceLocation(MMCEUConstants.MODID, "composite_controller"));
    }

    public static MachineRuntimeScheduler existing(World world) {
        return SCHEDULERS.get(world);
    }

    static MachineRuntimeScheduler scheduler(World world) {
        com.shiver.mmceu.core.config.MMCEUConfig.RuntimeConfig cfg =
                com.shiver.mmceu.core.config.MMCEUConfig.current.runtime;
        return SCHEDULERS.computeIfAbsent(
                world,
                key -> new MachineRuntimeScheduler(
                        cfg.workers, 1024, cfg.commitBudgetNanos, System::nanoTime, key.getTotalWorldTime()));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (MachineRuntimeScheduler scheduler : new java.util.ArrayList<>(SCHEDULERS.values())) {
            scheduler.tick(scheduler.currentTick() + 1);
        }
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        MachineRuntimeScheduler scheduler = SCHEDULERS.remove(event.getWorld());
        if (scheduler != null) {
            scheduler.close();
        }
    }

    public static void stopAll() {
        for (MachineRuntimeScheduler scheduler : SCHEDULERS.values()) {
            scheduler.close();
        }
        SCHEDULERS.clear();
    }
}
