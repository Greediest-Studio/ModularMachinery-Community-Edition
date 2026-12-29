package com.shiver.mmceu.compat.magic.astralsorcery;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.magic.DetectorMagicBuffer;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.magic.PulseMagicBuffer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import hellfirepvp.astralsorcery.common.auxiliary.link.LinkHandler;
import hellfirepvp.astralsorcery.common.constellation.distribution.ConstellationSkyHandler;
import hellfirepvp.astralsorcery.common.event.StarlightNetworkEvent;
import hellfirepvp.astralsorcery.common.item.base.ISpecialInteractItem;
import hellfirepvp.astralsorcery.common.starlight.IStarlightSource;
import hellfirepvp.astralsorcery.common.starlight.IStarlightTransmission;
import hellfirepvp.astralsorcery.common.starlight.WorldNetworkHandler;
import hellfirepvp.astralsorcery.common.starlight.network.StarlightUpdateHandler;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class AstralSorceryPlugin extends MagicPlugin {
    public AstralSorceryPlugin() {
        super("astralsorcery", "starlight", "constellation");
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    public static void registerTiles() {
        ResourceLocation input = new ResourceLocation("mmceu", "starlight_input");
        ResourceLocation output = new ResourceLocation("mmceu", "starlight_output");
        BlockHatch.registerFactory(input, TileStarlightInput::new);
        BlockHatch.registerFactory(output, TileStarlightOutput::new);
        GameRegistry.registerTileEntity(TileStarlightInput.class, input);
        GameRegistry.registerTileEntity(TileStarlightOutput.class, output);
    }

    @Override
    public void init() {
        if (net.minecraft.launchwrapper.Launch.classLoader != null) {
            MinecraftForge.EVENT_BUS.register(AstralSorceryPlugin.class);
        }
    }

    @SubscribeEvent
    public static void registerReceiver(StarlightNetworkEvent.TransmissionRegister event) {
        event.getRegistry().registerProvider(new TileStarlightInput.StarlightProviderReceiverProvider());
    }

    @SubscribeEvent
    public static void registerSource(StarlightNetworkEvent.SourceProviderRegistry event) {
        event.getRegistry().registerProvider(new TileStarlightOutput.Provider());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void link(PlayerInteractEvent.RightClickBlock event) {
        var item = event.getItemStack().getItem();
        if (!(item instanceof LinkHandler.IItemLinkingTool || item instanceof ISpecialInteractItem)) {
            return;
        }
        var tile = event.getWorld().getTileEntity(event.getPos());
        if (tile instanceof TileStarlightInput || tile instanceof TileStarlightOutput) {
            // AS handles the item at normal priority and must still receive this event.
            event.setUseBlock(Event.Result.DENY);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(registry, "starlight", 10000, Sky::new);
        pair(registry, "constellation", 128, Sky::new);
    }

    public static final class Sky extends Exchange {
        private boolean registered;
        private long sent = -1;

        @Override
        public void onAttach(HatchContext ctx) {
            super.onAttach(ctx);
            if (ctx instanceof TileStarlightOutput && buffer instanceof PulseMagicBuffer pulse) {
                pulse.markSource();
            }
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (buffer.type.detector) {
                super.onTick(ctx);
                return;
            }
            if (ctx.world() == null || ctx.world().isRemote || !(ctx instanceof IStarlightTransmission tile)) {
                return;
            }
            if (!registered) {
                var network = WorldNetworkHandler.getNetworkHandler(ctx.world());
                var node = network.getTransmissionNode(ctx.pos());
                if (node == null) {
                    if (tile instanceof TileStarlightOutput source) {
                        network.addNewSourceTile(source);
                        source.restoreLinks();
                    } else {
                        network.addTransmissionTile(tile);
                    }
                    node = network.getTransmissionNode(ctx.pos());
                    if (node != null && node.needsUpdate()) {
                        StarlightUpdateHandler.getInstance().addNode(ctx.world(), node);
                    }
                }
                registered = node != null;
            }
            if (tile instanceof TileStarlightInput input) {
                input.collectPassive(buffer);
            } else if (tile instanceof TileStarlightOutput && buffer instanceof PulseMagicBuffer pulse) {
                pulse.updateSource();
            }
            if (sent != buffer.amount() && ctx.world() instanceof WorldServer) {
                sent = buffer.amount();
                BlockPos pos = ctx.pos();
                MMCEUNetwork.CHANNEL.sendToAllTracking(
                        new PktStarlight(pos, sent),
                        new NetworkRegistry.TargetPoint(
                                ctx.world().provider.getDimension(), pos.getX(), pos.getY(), pos.getZ(), 0));
            }
        }

        @Override
        public void onBroken(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote || !(ctx instanceof IStarlightTransmission tile)) {
                return;
            }
            var network = WorldNetworkHandler.getNetworkHandler(ctx.world());
            var node = network.getTransmissionNode(ctx.pos());
            if (node != null) {
                StarlightUpdateHandler.getInstance().removeNode(ctx.world(), node);
                if (tile instanceof IStarlightSource source) {
                    network.removeSource(source);
                } else {
                    network.removeTransmission(tile);
                }
            }
            registered = false;
        }

        @Override
        protected void exchange(HatchContext ctx, boolean input) {
            var sky = ConstellationSkyHandler.getInstance().getWorldHandler(ctx.world());
            List<String> names = new ArrayList<>();
            if (sky != null) {
                for (var star : sky.getActiveConstellations()) {
                    names.add(star.getSimpleName());
                }
            }
            if (buffer instanceof DetectorMagicBuffer detector) {
                detector.detect(names);
            }
        }
    }
}
