package com.shiver.mmceu.compat.magic.astralsorcery;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import hellfirepvp.astralsorcery.common.auxiliary.link.LinkHandler;
import hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry;
import hellfirepvp.astralsorcery.common.constellation.IConstellation;
import hellfirepvp.astralsorcery.common.constellation.IWeakConstellation;
import hellfirepvp.astralsorcery.common.constellation.distribution.ConstellationSkyHandler;
import hellfirepvp.astralsorcery.common.event.StarlightNetworkEvent;
import hellfirepvp.astralsorcery.common.item.base.ISpecialInteractItem;
import hellfirepvp.astralsorcery.common.starlight.IStarlightTransmission;
import hellfirepvp.astralsorcery.common.starlight.WorldNetworkHandler;
import hellfirepvp.astralsorcery.common.starlight.network.StarlightUpdateHandler;
import hellfirepvp.astralsorcery.common.util.MiscUtils;
import hellfirepvp.astralsorcery.common.util.SkyCollectionHelper;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class AstralSorceryPlugin implements ICompatPlugin {
    private static final double BEAM_FACTOR = 200.0D;

    @Override
    public String modId() {
        return "astralsorcery";
    }

    @Override
    public void registerResources(ResourceTypeRegistry resources) {
        if (resources.ordinalOf(StarlightResourceType.INSTANCE) < 0) {
            resources.register(StarlightResourceType.INSTANCE);
        }
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    public static void registerTiles() {
        for (StarlightTier tier : StarlightTier.values()) {
            BlockHatch.registerFactory(new ResourceLocation("mmceu", tier.hatchId()), TileStarlightInput::new);
        }
        GameRegistry.registerTileEntity(TileStarlightInput.class, new ResourceLocation("mmceu", "starlight_input"));
    }

    @Override
    public void registerClient() {
        ClientHooks.register();
    }

    private static final class ClientHooks {
        static void register() {
            com.shiver.mmceu.client.gui.HatchGuiRegistry.register(
                    "starlight_input_hatch", com.shiver.mmceu.client.gui.hatch.GuiStarlightInputHatch::new);
        }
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

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void link(PlayerInteractEvent.RightClickBlock event) {
        var item = event.getItemStack().getItem();
        if (!(item instanceof LinkHandler.IItemLinkingTool || item instanceof ISpecialInteractItem)) {
            return;
        }
        if (event.getWorld().getTileEntity(event.getPos()) instanceof TileStarlightInput) {
            event.setUseBlock(Event.Result.DENY);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        for (StarlightTier tier : StarlightTier.values()) {
            HatchSpec.Builder spec = HatchSpec.builder(tier.hatchId())
                    .role(HatchRole.INPUT)
                    .fixedRole()
                    .strength(2.0F, 10.0F)
                    .model(tier.modelName())
                    .resource(StarlightResourceType.INSTANCE)
                    .guiSchema(HatchGuiSchema.singleBarWithHeader())
                    .guiFactoryKey("starlight_input_hatch")
                    .tooltip("message.mmceu.starlightinputhatch", tier.maxStorage)
                    .behavior(() -> new StarlightBehavior(tier));
            GroupInputBehavior.addTo(spec);
            registry.register(spec.build());
        }
    }

    public static final class StarlightBehavior implements HatchBehavior, StarlightResourceType.Handler {
        private final StarlightTier tier;
        private HatchContext context;
        private boolean registered;
        private boolean doesSeeSky;
        private float posDistribution = -1.0F;
        private int starlightStored;
        private int lastRequirement = -1;
        private int consumingCheckTicks;
        private int constellationTicks;

        @Nullable
        private IWeakConstellation focusedConstellation;

        @Nullable
        private String focusedConstellationKey;

        private long revision;
        private Runnable changeListener;

        public StarlightBehavior(StarlightTier tier) {
            this.tier = tier;
        }

        @Override
        public HatchBehavior newInstance() {
            return new StarlightBehavior(tier);
        }

        @Override
        public boolean requiresTick() {
            return true;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            this.context = ctx;
        }

        private void notifyUpdated(boolean markChunkDirty) {
            revision++;
            if (changeListener != null) {
                changeListener.run();
            }
            if (markChunkDirty && context != null) {
                context.notifyContentChanged(ResourceMask.CUSTOM);
            }
        }

        public void setClientStarlight(int amount) {
            this.starlightStored = Math.max(0, Math.min(tier.maxStorage, amount));
        }

        public void receiveStarlight(@Nullable IWeakConstellation type, double amount) {
            if (amount <= 0.001D || !Double.isFinite(amount)) {
                return;
            }
            int nextStored = Math.min(tier.maxStorage, (int) (starlightStored + amount * BEAM_FACTOR));
            boolean becameNonEmpty = starlightStored == 0 && nextStored > 0;
            boolean changed = nextStored != starlightStored;
            boolean constellationChanged = false;
            starlightStored = nextStored;
            if (type != null) {
                String nextKey = StarlightResourceType.normalizeConstellation(type.getSimpleName());
                if (!Objects.equals(focusedConstellationKey, nextKey)) {
                    changed = true;
                    constellationChanged = true;
                }
                focusedConstellation = type;
                focusedConstellationKey = nextKey;
                constellationTicks = 40;
            }
            if (changed) {
                notifyUpdated(constellationChanged || becameNonEmpty);
            }
        }

        @Override
        public void onTick(HatchContext ctx) {
            World world = ctx.world();
            if (world == null || world.isRemote || ctx.pos() == null) {
                return;
            }
            if (!registered && ctx instanceof IStarlightTransmission tile) {
                var network = WorldNetworkHandler.getNetworkHandler(world);
                var node = network.getTransmissionNode(ctx.pos());
                if (node == null) {
                    network.addTransmissionTile(tile);
                    node = network.getTransmissionNode(ctx.pos());
                    if (node != null && node.needsUpdate()) {
                        StarlightUpdateHandler.getInstance().addNode(world, node);
                    }
                }
                registered = node != null;
            }
            if ((ctx.currentTick() & 15L) == 0L) {
                doesSeeSky = MiscUtils.canSeeSky(world, ctx.pos().up(), true, doesSeeSky);
            }
            int previousStored = starlightStored;
            String previousConst = focusedConstellationKey;

            starlightStored = (int) (starlightStored * 0.95D);
            int y = ctx.pos().getY();
            if (doesSeeSky && y > 40 && ConstellationSkyHandler.getInstance().getWorldHandler(world) != null) {
                float yFactor = y > 120 ? (1.0F + (y - 120) / 272.0F) : ((y - 20) / 100.0F);
                if (posDistribution < 0.0F) {
                    posDistribution = SkyCollectionHelper.getSkyNoiseDistribution(world, ctx.pos());
                }
                double collect = 160.0D
                        * yFactor
                        * (0.6D + 0.4D * posDistribution)
                        * (0.2D + 0.8D * ConstellationSkyHandler.getInstance().getCurrentDaytimeDistribution(world));
                starlightStored = Math.min(tier.maxStorage, (int) (starlightStored + collect));
            }
            if (constellationTicks > 0) {
                constellationTicks--;
                if (constellationTicks == 0) {
                    focusedConstellation = null;
                    focusedConstellationKey = null;
                }
            }
            if (consumingCheckTicks > 0) {
                consumingCheckTicks--;
            } else if (lastRequirement > 0) {
                lastRequirement = -1;
            }
            boolean constellationChanged = !Objects.equals(focusedConstellationKey, previousConst);
            if (starlightStored != previousStored || constellationChanged) {
                boolean dirty = constellationChanged
                        || (previousStored == 0) != (starlightStored == 0)
                        || (ctx.currentTick() % 20L == 0L);
                notifyUpdated(dirty);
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
                network.removeTransmission(tile);
            }
            registered = false;
        }

        @Override
        public int starlightStored() {
            return starlightStored;
        }

        @Override
        public int maxStarlight() {
            return tier.maxStorage;
        }

        @Override
        @Nullable
        public String focusedConstellationKey() {
            return focusedConstellationKey;
        }

        @Override
        public void recordRequirement(int required, boolean consuming) {
            this.lastRequirement = required;
            this.consumingCheckTicks = Math.max(this.consumingCheckTicks, consuming ? 40 : 20);
        }

        @Override
        public long amount() {
            return starlightStored;
        }

        @Override
        public long capacity() {
            return tier.maxStorage;
        }

        @Override
        public String unit() {
            return "starlight";
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.changeListener = callback;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
            if (type == StarlightResourceType.INSTANCE) {
                out.add((H) this);
            }
        }

        @Override
        public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
            tag.setInteger("StarlightStored", starlightStored);
            tag.setInteger("StarlightMax", tier.maxStorage);
            tag.setInteger("StarlightReq", lastRequirement);
            tag.setString(
                    "Constellation",
                    focusedConstellation == null ? "" : focusedConstellation.getUnlocalizedName());
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            tag.setInteger("starlight_stored", starlightStored);
            tag.setBoolean("can_see_sky", doesSeeSky);
            if (focusedConstellation != null && constellationTicks > 0) {
                tag.setString("focused_constellation", focusedConstellation.getUnlocalizedName());
                tag.setInteger("constellation_ticks", constellationTicks);
            }
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            starlightStored = Math.max(0, Math.min(tier.maxStorage, tag.getInteger("starlight_stored")));
            doesSeeSky = tag.getBoolean("can_see_sky");
            focusedConstellation = null;
            focusedConstellationKey = null;
            constellationTicks = 0;
            if (tag.hasKey("focused_constellation")) {
                int ticks = Math.max(0, Math.min(40, tag.getInteger("constellation_ticks")));
                if (ticks > 0) {
                    IConstellation c =
                            ConstellationRegistry.getConstellationByName(tag.getString("focused_constellation"));
                    if (c instanceof IWeakConstellation weak) {
                        focusedConstellation = weak;
                        focusedConstellationKey = StarlightResourceType.normalizeConstellation(weak.getSimpleName());
                        constellationTicks = ticks;
                    }
                }
            }
            revision++;
        }
    }
}
