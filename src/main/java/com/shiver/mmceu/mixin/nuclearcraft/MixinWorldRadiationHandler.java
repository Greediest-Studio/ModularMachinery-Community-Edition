package com.shiver.mmceu.mixin.nuclearcraft;

import com.shiver.mmceu.compat.nuclearcraft.ScrubbedChunksCache;
import nc.capability.radiation.source.IRadiationSource;
import nc.radiation.RadiationHelper;
import nc.radiation.WorldRadiationHandler;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(value = WorldRadiationHandler.class, remap = false)
public abstract class MixinWorldRadiationHandler {
    @Redirect(
            method = "updateInternal(Lnet/minecraft/world/WorldServer;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnc/radiation/RadiationHelper;getRadiationSource(Lnet/minecraftforge/common/capabilities/ICapabilityProvider;)Lnc/capability/radiation/source/IRadiationSource;"),
            remap = false)
    private IRadiationSource mmceu$interceptScrubbedChunk(ICapabilityProvider provider) {
        IRadiationSource source = RadiationHelper.getRadiationSource(provider);
        if (source != null && provider instanceof Chunk chunk) {
            World world = chunk.getWorld();
            if (world != null
                    && world.provider != null
                    && ScrubbedChunksCache.isChunkScrubbed(world.provider.getDimension(), chunk.getPos())) {
                source.setRadiationBuffer(0.0D);
                source.setRadiationLevel(0.0D);
                return null;
            }
        }
        return source;
    }

    @ModifyArg(
            method = "updateInternal(Lnet/minecraft/world/WorldServer;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnc/radiation/RadiationHelper;spreadRadiationFromChunk(Lnet/minecraft/world/chunk/Chunk;Lnet/minecraft/world/chunk/Chunk;)V"),
            index = 1,
            remap = false)
    private Chunk mmceu$blockSpreadIntoScrubbedChunk(Chunk to) {
        if (to != null) {
            World world = to.getWorld();
            if (world != null
                    && world.provider != null
                    && ScrubbedChunksCache.isChunkScrubbed(world.provider.getDimension(), to.getPos())) {
                return null;
            }
        }
        return to;
    }
}
