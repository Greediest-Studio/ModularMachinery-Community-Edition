package com.shiver.mmceu.compat.magic;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.astralsorcery.AstralSorceryPlugin;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType;
import com.shiver.mmceu.compat.magic.astralsorcery.TileStarlightInput;
import com.shiver.mmceu.compat.magic.naturesaura.NaturesAuraPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.magic.thaumicaugmentation.ThaumicAugmentationPlugin;
import com.shiver.mmceu.hatch.*;
import hellfirepvp.astralsorcery.common.auxiliary.link.ILinkableTile;
import hellfirepvp.astralsorcery.common.data.world.WorldCacheManager;
import hellfirepvp.astralsorcery.common.data.world.data.LightNetworkBuffer;
import hellfirepvp.astralsorcery.common.event.StarlightNetworkEvent;
import hellfirepvp.astralsorcery.common.starlight.IStarlightReceiver;
import hellfirepvp.astralsorcery.common.starlight.WorldNetworkHandler;
import hellfirepvp.astralsorcery.common.starlight.transmission.registry.TransmissionClassRegistry;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.capabilities.Capability;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thecodex6824.thaumicaugmentation.api.impetus.CapabilityImpetusStorage;
import thecodex6824.thaumicaugmentation.api.impetus.IImpetusStorage;
import thecodex6824.thaumicaugmentation.api.impetus.node.*;

public class MagicNetworkHatchesTest {
    private static final BlockPos POS = new BlockPos(4, 40, 4);
    private final HatchRegistry hatches = new HatchRegistry();
    private TestWorld world;

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Before
    public void setup() {
        new ThaumcraftPlugin().registerHatches(hatches);
        new NaturesAuraPlugin().registerHatches(hatches);
        new ThaumicAugmentationPlugin().registerHatches(hatches);
        new AstralSorceryPlugin().registerHatches(hatches);
        world = new TestWorld();
    }

    @Test
    public void glassAndLightAreOptIn() {
        HatchSpec standard = HatchSpec.builder("normal").build();
        assertFalse(standard.translucent());
        assertEquals(0, standard.lightLevel());
        assertThrows(
                IllegalArgumentException.class,
                () -> HatchSpec.builder("invalid").lightLevel(16));
        for (String name : new String[] {"aura_input", "aura_output", "impetus_input", "impetus_output"}) {
            HatchSpec spec = hatches.getById(name);
            assertTrue(spec.translucent());
            BlockHatch block = new BlockHatch(spec);
            IBlockState state = block.getDefaultState();
            assertFalse(state.isOpaqueCube());
            assertFalse(state.isFullCube());
            assertEquals(BlockRenderLayer.TRANSLUCENT, block.getRenderLayer());
            assertTrue(block.canRenderInLayer(state, BlockRenderLayer.TRANSLUCENT));
            assertFalse(block.canRenderInLayer(state, BlockRenderLayer.CUTOUT));
            assertEquals(name.startsWith("impetus") ? 15 : 0, state.getLightValue(world, POS));
        }
    }

    @Test
    public void guguAspectHatchUsesHighSuctionAndSpillsCleanly() {
        TileAspectHatch input = world.place(new TileAspectHatch(hatches.getById("aspect_input")), POS);
        EnumFacing side = EnumFacing.NORTH;
        assertEquals(128, input.getSuctionAmount(side));
        assertNull(input.getSuctionType(side));
        assertEquals(5, input.addEssentia(Aspect.WATER, 5, side));
        assertEquals(2, input.addEssentia(Aspect.FIRE, 2, side));
        assertEquals(5, input.containerContains(Aspect.WATER));
        assertEquals(2, input.containerContains(Aspect.FIRE));

        TileAspectHatch copy = new TileAspectHatch(input.spec());
        copy.handleUpdateTag(input.getUpdateTag());
        assertEquals(5, copy.containerContains(Aspect.WATER));
        assertEquals(2, copy.containerContains(Aspect.FIRE));

        input.spillAll();
        assertEquals(0, input.aspectList().visSize());
    }

    @Test
    public void guguAspectInputPullsFromAdjacentNeighborsEveryFiveTicks() {
        var hatch = world.place(new TileAspectHatch(hatches.getById("aspect_input")), POS);
        for (EnumFacing face : EnumFacing.VALUES) {
            var out = world.place(new TileAspectHatch(hatches.getById("aspect_output")), POS.offset(face));
            out.setAspects(new AspectList().add(Aspect.FIRE, 3));
        }
        for (int t = 1; t <= 4; t++) {
            world.setTotalWorldTime(t);
            hatch.update();
        }
        assertEquals(0, hatch.aspectList().visSize());

        world.setTotalWorldTime(5);
        hatch.update();
        assertEquals(6, hatch.containerContains(Aspect.FIRE));
        for (EnumFacing face : EnumFacing.VALUES) {
            var out = (TileAspectHatch) world.getTileEntity(POS.offset(face));
            assertEquals(2, out.containerContains(Aspect.FIRE));
        }

        for (int t = 6; t <= 10; t++) {
            world.setTotalWorldTime(t);
            hatch.update();
        }
        assertEquals(12, hatch.containerContains(Aspect.FIRE));
    }

    @Test
    public void impetusCapabilitiesShareBalancesAndPersistLinksAcrossUnload() throws Exception {
        try (var nodes = new InjectedCapability<>(CapabilityImpetusNode.class, "IMPETUS_NODE", IImpetusNode.class);
                var stores = new InjectedCapability<>(
                        CapabilityImpetusStorage.class, "IMPETUS_STORAGE", IImpetusStorage.class)) {
            var in = world.place(new TileHatchTickable(hatches.getById("impetus_input")), POS);
            var out = world.place(new TileHatchStatic(hatches.getById("impetus_output")), POS.east());
            for (TileHatch hatch : new TileHatch[] {in, out}) {
                assertTrue(hatch.hasCapability(nodes.token, null));
                assertTrue(hatch.hasCapability(stores.token, EnumFacing.DOWN));
                IImpetusNode node = hatch.getCapability(nodes.token, null);
                assertEquals(hatch.getPos(), node.getLocation().getPos());
                hatch.onLoad();
                assertEquals(new Vec3d(hatch.getPos()).add(0.5, 0.5, 0.5), node.getBeamEndpoint());
            }
            IImpetusNode consumer = in.getCapability(nodes.token, null);
            assertTrue(consumer instanceof IImpetusConsumer);
            var provider = (IImpetusProvider) out.getCapability(nodes.token, null);
            IImpetusStorage storage = out.getCapability(stores.token, null);
            out.findStorageHandler(MagicBuffer.class).fill("", 20, false);
            assertEquals(20, provider.provide(50, true));
            assertEquals(20, storage.getEnergyStored());
            assertEquals(7, provider.provide(7, false));
            assertEquals(13, storage.getEnergyStored());
            consumer.addInput(provider);
            in.update();
            assertEquals(13, in.getCapability(stores.token, null).getEnergyStored());
            assertEquals(0, storage.getEnergyStored());
            in.onChunkUnload();
            assertTrue(consumer.getInputLocations().contains(provider.getLocation()));
            var restored = new TileHatchTickable(in.spec());
            restored.readFromNBT(in.getUpdateTag());
            assertEquals(
                    consumer.getInputLocations(),
                    restored.getCapability(nodes.token, null).getInputLocations());
            assertEquals(13, restored.getCapability(stores.token, null).getEnergyStored());
            out.onBroken();
            out.invalidate();
            restored.onLoad();
            restored.onBroken();
            restored.onChunkUnload();
        }
    }

    @Test
    public void starlightReceiverRegistersAndAppliesBeamAndDecay() throws Exception {
        var field = WorldCacheManager.class.getDeclaredField("cachedData");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Integer, Object> data = (Map<Integer, Object>) field.get(null);
        int dim = world.provider.getDimension();
        Object old = data.put(
                dim, Collections.singletonMap(WorldCacheManager.SaveKey.LIGHT_NETWORK, new LightNetworkBuffer()));
        try {
            var input = world.place(new TileStarlightInput(hatches.getById("starlight_input_basic")), POS);
            assertTrue(input instanceof IStarlightReceiver && input instanceof ILinkableTile);
            assertTrue(input.doesAcceptLinks());
            input.update();
            WorldNetworkHandler network = WorldNetworkHandler.getNetworkHandler(world);
            var receiver = (TileStarlightInput.TransmissionReceiverStarlightProvider) network.getTransmissionNode(POS);
            assertNotNull(receiver);

            StarlightResourceType.Handler stored = input.findStorageHandler(StarlightResourceType.Handler.class);
            receiver.onStarlightReceive(world, false, null, 1.25D);
            input.receiveStarlight(null, 0.001D);
            assertEquals(0, stored.starlightStored());
            receiver.onStarlightReceive(world, true, null, 1.25D);
            assertEquals(250, stored.starlightStored());
            input.update();
            assertEquals(237, stored.starlightStored());
            input.receiveStarlight(null, 1E10D);
            assertEquals(2000, stored.starlightStored());

            input.onBroken();
            assertNull(network.getTransmissionNode(POS));
        } finally {
            if (old == null) {
                data.remove(dim);
            } else {
                data.put(dim, old);
            }
        }
    }

    @Test
    public void providersRecreateSavedNodesByStableIdentifiers() {
        AstralSorceryPlugin.registerReceiver(
                new StarlightNetworkEvent.TransmissionRegister(TransmissionClassRegistry.eventInstance));
        var receiver = TransmissionClassRegistry.getProvider("mmceu:TransmissionReceiverStarlightProvider");
        assertEquals(
                receiver.getIdentifier(),
                receiver.provideEmptyNode().getProvider().getIdentifier());
    }

    // Forge normally injects these final fields when launching the game.
    private static final class InjectedCapability<T> implements AutoCloseable {
        private final sun.misc.Unsafe unsafe;
        private final Object base, old;
        private final long offset;
        final Capability<T> token;

        @SuppressWarnings("unchecked")
        InjectedCapability(Class<?> owner, String name, Class<T> type) throws Exception {
            var ctor = Capability.class.getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            token = (Capability<T>) ctor.newInstance(type.getName(), null, null);
            var singleton = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            singleton.setAccessible(true);
            unsafe = (sun.misc.Unsafe) singleton.get(null);
            var field = owner.getField(name);
            old = field.get(null);
            base = unsafe.staticFieldBase(field);
            offset = unsafe.staticFieldOffset(field);
            unsafe.putObjectVolatile(base, offset, token);
        }

        @Override
        public void close() {
            unsafe.putObjectVolatile(base, offset, old);
        }
    }

    private static final class TestWorld extends World {
        final Map<BlockPos, TileEntity> tiles = new HashMap<>();
        int updates, lookups;

        TestWorld() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
        }

        <T extends TileHatch> T place(T hatch, BlockPos pos) {
            hatch.setWorld(this);
            hatch.setPos(pos);
            tiles.put(pos, hatch);
            return hatch;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return true;
        }

        @Override
        public TileEntity getTileEntity(BlockPos pos) {
            lookups++;
            return tiles.get(pos);
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            return Blocks.AIR.getDefaultState();
        }

        @Override
        public boolean canSeeSky(BlockPos pos) {
            return false;
        }

        @Override
        public void markChunkDirty(BlockPos pos, TileEntity tile) {}

        @Override
        public void notifyBlockUpdate(BlockPos pos, IBlockState before, IBlockState after, int flags) {
            updates++;
        }
    }
}
