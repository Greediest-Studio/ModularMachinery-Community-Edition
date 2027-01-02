package com.shiver.mmceu.compat.nuclearcraft;

import nc.capability.radiation.entity.IEntityRads;
import nc.capability.radiation.source.IRadiationSource;
import nc.config.NCConfig;
import nc.radiation.RadiationHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;

public final class RadiationEventHandler {
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (!NCConfig.radiation_enabled_public
                || event.side == Side.CLIENT
                || event.phase == TickEvent.Phase.END) {
            return;
        }
        EntityPlayer player = event.player;
        World world = player.world;
        if (world == null || world.provider == null) {
            return;
        }
        int dim = world.provider.getDimension();
        int cx = net.minecraft.util.math.MathHelper.floor(player.posX) >> 4;
        int cz = net.minecraft.util.math.MathHelper.floor(player.posZ) >> 4;
        long packed = ChunkPos.asLong(cx, cz);
        if (!ScrubbedChunksCache.isChunkScrubbed(dim, packed)) {
            return;
        }
        net.minecraft.world.chunk.IChunkProvider provider = world.getChunkProvider();
        Chunk chunk = provider == null ? null : provider.getLoadedChunk(cx, cz);
        if (chunk == null) {
            return;
        }
        IRadiationSource chunkSource = RadiationHelper.getRadiationSource(chunk);
        if (chunkSource != null) {
            chunkSource.setRadiationLevel(0.0D);
            chunkSource.setRadiationBuffer(0.0D);
        }
        IEntityRads playerRads = RadiationHelper.getEntityRadiation(player);
        if (playerRads != null) {
            playerRads.setRadiationLevel(0.0D);
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        World world = event.getWorld();
        if (world != null && !world.isRemote && world.provider != null) {
            ScrubbedChunksCache.clearDimension(world.provider.getDimension());
        }
    }
}
