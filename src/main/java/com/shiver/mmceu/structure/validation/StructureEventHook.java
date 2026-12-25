package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IWorldEventListener;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod.EventBusSubscriber(modid = MMCEUConstants.MODID)
public final class StructureEventHook implements IWorldEventListener {
    private static final Map<World, StructureEventHook> WORLDS = new IdentityHashMap<>();
    private final WorldStructureAccess access;
    private final WorldStructureIndex index = new WorldStructureIndex();
    private final IncrementalStructureValidator validator = new IncrementalStructureValidator(
            index, com.shiver.mmceu.core.config.MMCEUConfig.current.runtime.structureCellsPerTick);

    private StructureEventHook(World world) {
        access = new WorldStructureAccess(world);
        world.addEventListener(this);
    }

    private static void checkThread(World world) {
        if (!(world instanceof WorldServer) || !((WorldServer) world).isCallingFromMinecraftThread()) {
            throw new IllegalStateException("Server world thread required");
        }
    }

    @Nullable
    public static StructureEventHook get(World world) {
        checkThread(world);
        return WORLDS.get(world);
    }

    public WorldStructureIndex index() {
        return index;
    }

    public IncrementalStructureValidator validator() {
        return validator;
    }

    public static StructureEventHook forWorld(World world) {
        checkThread(world);
        return WORLDS.computeIfAbsent(world, StructureEventHook::new);
    }

    public static void register(World world, StructureControllerHost<CompiledStructure> host) {
        StructureEventHook hook = forWorld(world);
        hook.index.register(host);
        hook.validator.checkAvailability(hook.access, host);
    }

    public static void unregister(World world, StructureControllerHost<CompiledStructure> host) {
        StructureEventHook hook = get(world);
        if (hook != null) {
            hook.index.unregister(host);
        }
    }

    @SubscribeEvent
    public static void loaded(WorldEvent.Load event) {
        World world = event.getWorld();
        if (!(world instanceof WorldServer)) {
            return;
        }
        checkThread(world);
        WORLDS.computeIfAbsent(world, StructureEventHook::new);
    }

    @SubscribeEvent
    public static void unloaded(WorldEvent.Unload event) {
        World world = event.getWorld();
        if (!(world instanceof WorldServer)) {
            return;
        }
        checkThread(world);
        release(world);
    }

    public static void stopAll() {
        for (World world : new java.util.ArrayList<>(WORLDS.keySet())) {
            release(world);
        }
    }

    private static void release(World world) {
        StructureEventHook hook = WORLDS.remove(world);
        if (hook != null) {
            world.removeEventListener(hook);
            hook.index.clear();
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.world instanceof WorldServer)) {
            return;
        }
        StructureEventHook hook = get(event.world);
        if (hook != null && hook.index.pendingCount() != 0) {
            hook.validator.tick(hook.access);
        }
    }

    @SubscribeEvent
    public static void loadedChunk(ChunkEvent.Load event) {
        chunk(event, true);
    }

    @SubscribeEvent
    public static void unloadedChunk(ChunkEvent.Unload event) {
        chunk(event, false);
    }

    private static void chunk(ChunkEvent event, boolean loaded) {
        if (!(event.getWorld() instanceof WorldServer)) {
            return;
        }
        WorldServer world = (WorldServer) event.getWorld();
        int x = event.getChunk().x, z = event.getChunk().z;
        if (!world.isCallingFromMinecraftThread()) {
            world.addScheduledTask(() -> dispatchChunk(world, x, z, loaded));
        } else {
            dispatchChunk(world, x, z, loaded);
        }
    }

    private static void dispatchChunk(World world, int x, int z, boolean loaded) {
        StructureEventHook hook = WORLDS.get(world);
        if (hook == null) {
            return;
        }
        if (loaded) {
            hook.validator.onChunkLoad(hook.access, x, z);
        } else {
            hook.validator.onChunkUnload(x, z);
        }
    }

    @Override
    public void notifyBlockUpdate(World world, BlockPos pos, IBlockState oldState, IBlockState newState, int flags) {
        boolean stateChanged = oldState != newState;
        if (!stateChanged
                && (oldState.getBlock() instanceof com.shiver.mmceu.core.block.BlockCasing
                        || oldState.getBlock() instanceof com.shiver.mmceu.machine.BlockController
                        || oldState.getBlock() instanceof BlockStatedComponent)) {
            return;
        }
        if (stateChanged
                && oldState.getBlock() instanceof BlockStatedComponent
                && oldState.getBlock() == newState.getBlock()) {
            return;
        }
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        WorldServer server = (WorldServer) world;
        if (!server.isCallingFromMinecraftThread()) {
            server.addScheduledTask(() -> {
                if (WORLDS.get(world) == this) {
                    validator.onBlockChanged(access, x, y, z, stateChanged);
                }
            });
        } else {
            validator.onBlockChanged(access, x, y, z, stateChanged);
        }
    }

    @Override
    public void notifyLightSet(BlockPos pos) {}

    @Override
    public void markBlockRangeForRenderUpdate(int x, int y, int z, int x2, int y2, int z2) {}

    @Override
    public void playSoundToAllNearExcept(
            EntityPlayer player,
            SoundEvent sound,
            SoundCategory category,
            double x,
            double y,
            double z,
            float volume,
            float pitch) {}

    @Override
    public void playRecord(SoundEvent sound, BlockPos pos) {}

    @Override
    public void spawnParticle(
            int id, boolean ignore, double x, double y, double z, double vx, double vy, double vz, int... params) {}

    @Override
    public void spawnParticle(
            int id,
            boolean ignore,
            boolean reduced,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            int... params) {}

    @Override
    public void onEntityAdded(Entity entity) {}

    @Override
    public void onEntityRemoved(Entity entity) {}

    @Override
    public void broadcastSound(int sound, BlockPos pos, int data) {}

    @Override
    public void playEvent(EntityPlayer player, int type, BlockPos pos, int data) {}

    @Override
    public void sendBlockBreakProgress(int breaker, BlockPos pos, int progress) {}
}
