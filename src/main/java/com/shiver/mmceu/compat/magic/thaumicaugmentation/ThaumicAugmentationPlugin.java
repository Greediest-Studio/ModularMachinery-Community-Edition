package com.shiver.mmceu.compat.magic.thaumicaugmentation;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import thecodex6824.thaumicaugmentation.ThaumicAugmentation;
import thecodex6824.thaumicaugmentation.api.impetus.CapabilityImpetusStorage;
import thecodex6824.thaumicaugmentation.api.impetus.IImpetusStorage;
import thecodex6824.thaumicaugmentation.api.impetus.node.CapabilityImpetusNode;
import thecodex6824.thaumicaugmentation.api.impetus.node.IImpetusConsumer;
import thecodex6824.thaumicaugmentation.api.impetus.node.IImpetusProvider;
import thecodex6824.thaumicaugmentation.api.impetus.node.NodeHelper;
import thecodex6824.thaumicaugmentation.api.impetus.node.prefab.ImpetusNode;
import thecodex6824.thaumicaugmentation.api.impetus.node.prefab.SimpleImpetusConsumer;
import thecodex6824.thaumicaugmentation.api.item.CapabilityImpetusLinker;
import thecodex6824.thaumicaugmentation.api.util.DimensionalBlockPos;

public final class ThaumicAugmentationPlugin extends MagicPlugin {
    public ThaumicAugmentationPlugin() {
        super("thaumicaugmentation", "impetus");
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(
                registry,
                "impetus",
                Math.max(1, MMCEUConfig.current.hatches.impetusCapacity),
                Port::new,
                spec -> spec.translucent(true).lightLevel(15));
    }

    @Override
    public void init() {
        if (net.minecraft.launchwrapper.Launch.classLoader != null) {
            MinecraftForge.EVENT_BUS.register(ThaumicAugmentationPlugin.class);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void link(PlayerInteractEvent.RightClickBlock event) {
        var held = event.getItemStack();
        if (held.isEmpty()
                || event.getEntityPlayer().isSpectator()
                || !held.hasCapability(CapabilityImpetusLinker.IMPETUS_LINKER, null)) {
            return;
        }
        var world = event.getWorld();
        var pos = event.getPos();
        if (world.getTileEntity(pos) instanceof TileHatch tile
                && tile.behavior(Port.class) != null
                && NodeHelper.handleLinkInteract(
                        tile, world, held, event.getEntityPlayer(), pos, event.getFace(), event.getHand())) {
            event.setCancellationResult(EnumActionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private static final class Port implements HatchBehavior, IImpetusStorage {
        private final boolean input;
        private HatchContext ctx;
        private MagicBuffer buffer;
        private ImpetusNode node;
        private boolean loaded, broken;

        Port(HatchRole role) {
            input = role == HatchRole.INPUT;
        }

        @Override
        public boolean requiresTick() {
            return input;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            this.ctx = ctx;
            buffer = (MagicBuffer) ctx.behavior(StorageBehavior.class).handler();
            node = input
                    ? new SimpleImpetusConsumer(1, 0) {
                        @Override
                        public Vec3d getBeamEndpoint() {
                            return center();
                        }
                    }
                    : new Provider();
        }

        private Vec3d center() {
            return new Vec3d(ctx.pos()).add(0.5, 0.5, 0.5);
        }

        private final class Provider extends ImpetusNode implements IImpetusProvider {
            Provider() {
                super(0, 2);
            }

            @Override
            public Vec3d getBeamEndpoint() {
                return center();
            }

            @Override
            public long provide(long energy, boolean simulate) {
                return buffer.drain("", energy, simulate);
            }
        }

        @Override
        public <T> T getCapability(HatchContext ctx, Capability<T> cap, EnumFacing side) {
            if (cap == null) {
                return null;
            }
            if (cap == CapabilityImpetusNode.IMPETUS_NODE) {
                // A neighbor can resolve our node while the chunk is still loading.
                if (!loaded && !broken && ctx.world() != null) {
                    locate();
                }
                return CapabilityImpetusNode.IMPETUS_NODE.cast(node);
            }
            return cap == CapabilityImpetusStorage.IMPETUS_STORAGE
                    ? CapabilityImpetusStorage.IMPETUS_STORAGE.cast(this)
                    : null;
        }

        private void locate() {
            DimensionalBlockPos location = new DimensionalBlockPos(
                    ctx.pos().toImmutable(), ctx.world().provider.getDimension());
            if (!location.equals(node.getLocation()) || node.getGraph().findNodeByPosition(location) != node) {
                node.setLocation(location);
            }
        }

        @Override
        public void onLoad(HatchContext ctx) {
            if (loaded || broken || ctx.world() == null) {
                return;
            }
            locate();
            node.init(ctx.world());
            loaded = true;
            if (ThaumicAugmentation.proxy != null) {
                ThaumicAugmentation.proxy.registerRenderableImpetusNode(node);
            }
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (!loaded
                    || ctx.world() == null
                    || ctx.world().isRemote
                    || !(node instanceof IImpetusConsumer consumer)) {
                return;
            }
            long space = buffer.space();
            if (space > 0) {
                buffer.fill("", consumer.consume(space, false).energyConsumed, false);
            }
        }

        @Override
        public void onUnload(HatchContext ctx) {
            if (loaded) {
                node.unload();
                deregister();
            }
        }

        @Override
        public void onBroken(HatchContext ctx) {
            if (broken) {
                return;
            }
            broken = true;
            if (ctx.world() != null && !ctx.world().isRemote) {
                NodeHelper.syncDestroyedImpetusNode(node);
            }
            node.destroy();
            deregister();
        }

        private void deregister() {
            if (loaded && ThaumicAugmentation.proxy != null) {
                ThaumicAugmentation.proxy.deregisterRenderableImpetusNode(node);
            }
            loaded = false;
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            tag.setTag("node", node.serializeNBT());
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            // TA appends locations when reading. A client update replaces the previous link set.
            node.getInputLocations().clear();
            node.getOutputLocations().clear();
            node.deserializeNBT(tag.getCompoundTag("node"));
            if (loaded && ctx.world().isRemote) {
                node.init(ctx.world());
            }
        }

        public long receiveEnergy(long n, boolean simulate) {
            return canReceive() ? buffer.fill("", n, simulate) : 0;
        }

        public long extractEnergy(long n, boolean simulate) {
            return canExtract() ? buffer.drain("", n, simulate) : 0;
        }

        public long getEnergyStored() {
            return buffer.amount();
        }

        public long getMaxEnergyStored() {
            return buffer.capacity();
        }

        public boolean canReceive() {
            return ctx.ioRole() == HatchRole.INPUT;
        }

        public boolean canExtract() {
            return ctx.ioRole() == HatchRole.OUTPUT;
        }
    }
}
