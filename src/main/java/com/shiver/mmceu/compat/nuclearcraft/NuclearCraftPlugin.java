package com.shiver.mmceu.compat.nuclearcraft;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkHatchBehavior;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import java.util.Collections;
import nc.capability.radiation.source.IRadiationSource;
import nc.radiation.RadiationHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.MinecraftForge;

public final class NuclearCraftPlugin implements ICompatPlugin {
    public static final MultiChunkResourceType RADIATION = CompatResourceTypes.RADIATION;

    @Override
    public String modId() {
        return "nuclearcraft";
    }

    @Override
    public void registerResources(ResourceTypeRegistry resources) {
        if (resources.ordinalOf(RADIATION) < 0) {
            resources.register(RADIATION);
        }
        if (resources.ordinalOf(ScrubberResourceType.INSTANCE) < 0) {
            resources.register(ScrubberResourceType.INSTANCE);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        HatchSpec.Builder radIn = HatchSpec.builder("radiation_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .strength(2.0F, 10.0F)
                .model("blockradiationproviderinput")
                .resource(RADIATION)
                .guiSchema(HatchGuiSchema.none())
                .behavior(() -> new MultiChunkHatchBehavior(RADIATION, RadiationBackend::new));
        GroupInputBehavior.addTo(radIn);
        registry.register(radIn.build());

        registry.register(HatchSpec.builder("radiation_output")
                .role(HatchRole.OUTPUT)
                .fixedRole()
                .strength(2.0F, 10.0F)
                .model("blockradiationprovideroutput")
                .resource(RADIATION)
                .guiSchema(HatchGuiSchema.none())
                .behavior(() -> new MultiChunkHatchBehavior(RADIATION, RadiationBackend::new))
                .build());

        HatchSpec.Builder scrubber = HatchSpec.builder("scrubber_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .strength(2.0F, 10.0F)
                .model("blockscrubberproviderinput")
                .resource(ScrubberResourceType.INSTANCE)
                .guiSchema(HatchGuiSchema.none())
                .tooltip("tooltip.mmceu.scrubber")
                .behavior(ScrubberResourceType.ScrubberBehavior::new);
        GroupInputBehavior.addTo(scrubber);
        registry.register(scrubber.build());
    }

    @Override
    public void init() {
        if (net.minecraft.launchwrapper.Launch.classLoader != null) {
            MinecraftForge.EVENT_BUS.register(new RadiationEventHandler());
        }
    }

    private static final class RadiationBackend implements MultiChunkResourceType.Backend {
        private final HatchContext ctx;

        RadiationBackend(HatchContext ctx) {
            this.ctx = ctx;
        }

        @Override
        public Object worldKey() {
            return ctx.world();
        }

        @Override
        public int centerChunkX() {
            return ctx.pos() == null ? 0 : ctx.pos().getX() >> 4;
        }

        @Override
        public int centerChunkZ() {
            return ctx.pos() == null ? 0 : ctx.pos().getZ() >> 4;
        }

        @Override
        public Iterable<String> variants() {
            return Collections.singletonList("");
        }

        @Override
        public boolean isChunkLoaded(int cx, int cz) {
            World world = ctx.world();
            if (world == null) {
                return false;
            }
            net.minecraft.world.chunk.IChunkProvider provider = world.getChunkProvider();
            return provider != null && provider.getLoadedChunk(cx, cz) != null;
        }

        private IRadiationSource sourceAt(int cx, int cz) {
            World world = ctx.world();
            if (world == null) {
                return null;
            }
            net.minecraft.world.chunk.IChunkProvider provider = world.getChunkProvider();
            Chunk chunk = provider == null ? null : provider.getLoadedChunk(cx, cz);
            return chunk == null ? null : RadiationHelper.getRadiationSource(chunk);
        }

        @Override
        public double readChunk(int cx, int cz, String variant) {
            IRadiationSource src = sourceAt(cx, cz);
            return src == null ? 0.0D : Math.max(0.0D, src.getRadiationLevel());
        }

        @Override
        public double drainChunk(int cx, int cz, String variant, double amount) {
            IRadiationSource src = sourceAt(cx, cz);
            if (src == null || amount <= 0.0D) {
                return 0.0D;
            }
            double curr = Math.max(0.0D, src.getRadiationLevel());
            double taken = Math.min(curr, amount);
            if (taken > 0.0D) {
                src.setRadiationLevel(Math.max(0.0D, curr - taken));
            }
            return taken;
        }

        @Override
        public double addChunk(int cx, int cz, String variant, double amount, double maxPerChunk) {
            IRadiationSource src = sourceAt(cx, cz);
            if (src == null || amount <= 0.0D) {
                return 0.0D;
            }
            double curr = Math.max(0.0D, src.getRadiationLevel());
            double room = Math.max(0.0D, maxPerChunk - curr);
            double added = Math.min(room, amount);
            if (added > 0.0D) {
                src.setRadiationLevel(curr + added);
            }
            return added;
        }
    }
}
