package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.magic.tile.PktStarlight;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.hatch.HatchRegistry;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.network.NetworkRegistry;

public final class AstralSorceryPlugin extends MagicPlugin {
    public AstralSorceryPlugin() {
        super("astralsorcery", "starlight", "constellation");
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(registry, "starlight", Math.max(1, MMCEUConfig.current.hatches.starlightCapacity), Sky::new);
        pair(registry, "constellation", 128, Sky::new);
    }

    private static final class SkyApi {
        final Object skies;
        final Method handler, daytime, noise, stars, name;

        SkyApi() throws ReflectiveOperationException {
            Class<?> mod = Loader.instance()
                    .getIndexedModList()
                    .get("astralsorcery")
                    .getMod()
                    .getClass();
            String root = mod.getPackage().getName() + ".common.";
            ClassLoader loader = mod.getClassLoader();
            Class<?> sky = loader.loadClass(root + "constellation.distribution.ConstellationSkyHandler");
            skies = sky.getMethod("getInstance").invoke(null);
            handler = sky.getMethod("getWorldHandler", World.class);
            daytime = sky.getMethod("getCurrentDaytimeDistribution", World.class);
            stars = handler.getReturnType().getMethod("getActiveConstellations");
            name = loader.loadClass(root + "constellation.IConstellation").getMethod("getSimpleName");
            noise = loader.loadClass(root + "util.SkyCollectionHelper")
                    .getMethod("getSkyNoiseDistribution", World.class, BlockPos.class);
        }
    }

    public static final class Sky extends Exchange {
        private static SkyApi api;
        private static boolean unavailable;
        private long sent = -1;

        @Override
        void exchange(HatchContext ctx, boolean input) {
            if (unavailable) {
                return;
            }
            try {
                if (input) {
                    collect(ctx);
                }
                if (!buffer.type.detector && sent != buffer.amount()) {
                    sent = buffer.amount();
                    BlockPos pos = ctx.pos();
                    MMCEUNetwork.CHANNEL.sendToAllTracking(
                            new PktStarlight(pos, sent),
                            new NetworkRegistry.TargetPoint(
                                    ctx.world().provider.getDimension(), pos.getX(), pos.getY(), pos.getZ(), 0));
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                unavailable = true;
                com.shiver.mmceu.MMCEUMod.LOG.error("Cannot access Astral Sorcery sky API", e);
            }
        }

        private void collect(HatchContext ctx) throws ReflectiveOperationException {
            if (api == null) {
                api = new SkyApi();
            }
            Object sky = api.handler.invoke(api.skies, ctx.world());
            if (buffer.type.detector) {
                List<String> names = new ArrayList<>();
                if (sky != null) {
                    for (Object star : (Iterable<?>) api.stars.invoke(sky)) {
                        names.add((String) api.name.invoke(star));
                    }
                }
                buffer.detect(names);
            } else if (sky != null
                    && buffer.space() > 0
                    && ctx.world().canSeeSky(ctx.pos().up())) {
                double noise = ((Number) api.noise.invoke(null, ctx.world(), ctx.pos())).doubleValue();
                double time = ((Number) api.daytime.invoke(api.skies, ctx.world())).doubleValue();
                buffer.fill("", Math.round(160 * (.6 + .4 * noise) * (.2 + .8 * time) * buffer.type.scale), false);
            }
        }
    }
}
