package com.shiver.mmceu.compat.magic;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.astralsorcery.AstralSorceryPlugin;
import com.shiver.mmceu.compat.magic.astralsorcery.TileStarlightInput;
import com.shiver.mmceu.compat.magic.astralsorcery.TileStarlightOutput;
import com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.magic.thaumicaugmentation.ThaumicAugmentationPlugin;
import com.shiver.mmceu.core.block.HatchTileFix;
import com.shiver.mmceu.hatch.*;
import hellfirepvp.astralsorcery.common.auxiliary.link.ILinkableTile;
import hellfirepvp.astralsorcery.common.data.world.WorldCacheManager;
import hellfirepvp.astralsorcery.common.data.world.data.LightNetworkBuffer;
import hellfirepvp.astralsorcery.common.event.StarlightNetworkEvent;
import hellfirepvp.astralsorcery.common.starlight.IStarlightReceiver;
import hellfirepvp.astralsorcery.common.starlight.IStarlightSource;
import hellfirepvp.astralsorcery.common.starlight.WorldNetworkHandler;
import hellfirepvp.astralsorcery.common.starlight.transmission.registry.SourceClassRegistry;
import hellfirepvp.astralsorcery.common.starlight.transmission.registry.TransmissionClassRegistry;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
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
import thaumcraft.api.items.ItemGenericEssentiaContainer;
import thaumcraft.api.items.ItemsTC;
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
        for (String name : new String[] {"aspect_input", "aspect_output", "impetus_input", "impetus_output"}) {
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
    public void labelChangesSuctionAndSyncsEvenWhenAmountsAreUnchanged() {
        TileAspectHatch input = world.place(new TileAspectHatch(hatches.getById("aspect_input")), POS);
        EnumFacing side = EnumFacing.NORTH;
        assertEquals(32, input.getSuctionAmount(side));
        input.addEssentia(Aspect.WATER, 5, side);
        assertSame(Aspect.WATER, input.getSuctionType(side));
        int updates = world.updates;
        input.setLabel(Aspect.FIRE, side);
        assertTrue(world.updates > updates);
        assertFalse(input.doesContainerAccept(Aspect.WATER));
        assertEquals(0, input.addEssentia(Aspect.WATER, 2, side));
        assertEquals(2, input.addEssentia(Aspect.FIRE, 2, side));
        input.attachBrace();
        TileAspectHatch copy = new TileAspectHatch(input.spec());
        copy.handleUpdateTag(input.getUpdateTag());
        assertTrue(copy.isBlocked());
        assertTrue(copy.isLabelFace(side));
        assertSame(Aspect.FIRE, copy.getSuctionType(side));
        assertEquals(64, copy.getSuctionAmount(side));
        assertEquals(5, copy.containerContains(Aspect.WATER));
        assertEquals(2, copy.containerContains(Aspect.FIRE));
        input.setLabel(null, side);
        copy.onDataPacket(null, input.getUpdatePacket());
        assertFalse(copy.hasLabel());
        assertFalse(copy.isLabelFace(side));
        assertEquals(32, copy.getSuctionAmount(side));
        assertTrue(copy.doesContainerAccept(Aspect.WATER));
    }

    @Test
    public void phialTransfersAreAtomicAndRespectFilterAndCapacity() {
        Item original = ItemsTC.phial;
        try {
            var phial = new ItemGenericEssentiaContainer(10);
            ItemsTC.phial = phial;
            var hatch = new TileAspectHatch(hatches.getById("aspect_input"));
            hatch.addEssentia(Aspect.FIRE, 9, null);
            assertTrue(ThaumcraftPlugin.exchangePhial(hatch, null, false).isEmpty());
            hatch.addEssentia(Aspect.FIRE, 1, null);
            assertFalse(ThaumcraftPlugin.exchangePhial(hatch, null, true).isEmpty());
            assertEquals(10, hatch.containerContains(Aspect.FIRE));
            ItemStack filled = ThaumcraftPlugin.exchangePhial(hatch, null, false);
            assertEquals(0, hatch.containerContains(Aspect.FIRE));
            assertEquals(1, filled.getMetadata());
            AspectList contents = phial.getAspects(filled);
            assertEquals(10, contents.getAmount(Aspect.FIRE));
            assertTrue(ThaumcraftPlugin.exchangePhial(hatch, new AspectList().add(Aspect.FIRE, 1), false)
                    .isEmpty());
            hatch.setLabel(Aspect.WATER, EnumFacing.WEST);
            assertTrue(ThaumcraftPlugin.exchangePhial(hatch, contents, false).isEmpty());
            hatch.setLabel(null, EnumFacing.WEST);
            ItemStack empty = ThaumcraftPlugin.exchangePhial(hatch, contents, false);
            assertSame(ItemsTC.phial, empty.getItem());
            assertEquals(0, empty.getMetadata());
            assertNull(phial.getAspects(empty));
            assertEquals(10, hatch.containerContains(Aspect.FIRE));
            hatch.addEssentia(Aspect.FIRE, hatch.room() - 9, null);
            assertTrue(ThaumcraftPlugin.exchangePhial(hatch, contents, false).isEmpty());
            assertEquals(9, hatch.room());
        } finally {
            ItemsTC.phial = original;
        }
    }

    @Test
    public void sixNeighborsTransferEveryTickWithoutDrainingRejectedAspects() {
        var hatch = world.place(new TileAspectHatch(hatches.getById("aspect_input")), POS);
        for (EnumFacing face : EnumFacing.VALUES) {
            var out = world.place(new TileAspectHatch(hatches.getById("aspect_output")), POS.offset(face));
            out.setAspects(new AspectList().add(Aspect.FIRE, 3));
        }
        hatch.setLabel(Aspect.WATER, EnumFacing.WEST);
        world.setTotalWorldTime(1);
        hatch.update();
        assertEquals(0, hatch.aspectList().visSize());
        hatch.setLabel(null, EnumFacing.WEST);
        hatch.update();
        assertEquals(6, hatch.containerContains(Aspect.FIRE));
        world.setTotalWorldTime(2);
        hatch.update();
        assertEquals(12, hatch.containerContains(Aspect.FIRE));
        for (EnumFacing face : EnumFacing.VALUES) {
            var out = (TileAspectHatch) world.getTileEntity(POS.offset(face));
            assertEquals(1, out.containerContains(Aspect.FIRE));
        }
        hatch.addEssentia(Aspect.FIRE, hatch.room(), null);
        world.lookups = 0;
        hatch.update();
        assertEquals(0, world.lookups);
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
    public void starlightNetworkHoldsTheRecipeSignalAndKeepsLinksUntilBroken() throws Exception {
        var field = WorldCacheManager.class.getDeclaredField("cachedData");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Integer, Object> data = (Map<Integer, Object>) field.get(null);
        int dim = world.provider.getDimension();
        Object old = data.put(
                dim, Collections.singletonMap(WorldCacheManager.SaveKey.LIGHT_NETWORK, new LightNetworkBuffer()));
        try {
            var input = world.place(new TileStarlightInput(hatches.getById("starlight_input")), POS);
            var output = world.place(new TileStarlightOutput(hatches.getById("starlight_output")), POS.east());
            assertTrue(input instanceof IStarlightReceiver && input instanceof ILinkableTile);
            assertTrue(output instanceof IStarlightSource && output instanceof ILinkableTile);
            assertTrue(input.doesAcceptLinks());
            assertFalse(output.doesAcceptLinks());
            input.update();
            output.update();
            WorldNetworkHandler network = WorldNetworkHandler.getNetworkHandler(world);
            var receiver = (TileStarlightInput.TransmissionReceiverStarlightProvider) network.getTransmissionNode(POS);
            var source = network.getSourceAt(output.getPos());
            assertNotNull(receiver);
            assertNotNull(source);
            assertTrue(output.tryLink(null, POS));
            output.onLinkCreate(null, POS);
            assertFalse(output.tryLink(null, POS));
            var copy = new TileStarlightOutput(output.spec());
            copy.readFromNBT(output.getUpdateTag());
            assertEquals(Collections.singletonList(POS), copy.getLinkedPositions());
            MagicBuffer supply = output.findStorageHandler(MagicBuffer.class);
            MagicBuffer stored = input.findStorageHandler(MagicBuffer.class);
            assertEquals(0F, source.produceStarlightTick(world, output.getPos()), 0F);
            var pulse = new com.shiver.mmceu.api.resource.TransactionLog();
            assertTrue(supply.type.reserveOutput(
                    supply.type.cost("", 5000, 0, Integer.MAX_VALUE), 1, Collections.singletonList(supply), pulse));
            pulse.commit();
            float beam = source.produceStarlightTick(world, output.getPos());
            assertEquals(1.25F, beam, 0F);
            for (int i = 0; i < 2; i++) {
                output.update();
                assertEquals(beam, source.produceStarlightTick(world, output.getPos()), 0F);
            }
            output.update();
            assertEquals(0F, source.produceStarlightTick(world, output.getPos()), 0F);
            receiver.onStarlightReceive(world, false, null, beam);
            input.receiveStarlight(null, 0.001D);
            assertEquals(0L, stored.amount());
            receiver.onStarlightReceive(world, true, null, beam);
            assertEquals(250L * stored.type.scale, stored.amount());
            input.update();
            assertEquals(238L * stored.type.scale, stored.amount());
            input.receiveStarlight(null, 1E10D);
            assertEquals(10000L * stored.type.scale, stored.amount());
            output.onChunkUnload();
            assertSame(source, network.getSourceAt(output.getPos()));
            assertTrue(output.tryUnlink(null, POS));
            assertTrue(output.getLinkedPositions().isEmpty());
            output.onBroken();
            input.onBroken();
            assertNull(network.getSourceAt(output.getPos()));
            assertNull(network.getTransmissionNode(POS));
            assertNull(network.getTransmissionNode(output.getPos()));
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
        AstralSorceryPlugin.registerSource(
                new StarlightNetworkEvent.SourceProviderRegistry(SourceClassRegistry.eventInstance));
        var receiver = TransmissionClassRegistry.getProvider("mmceu:TransmissionReceiverStarlightProvider");
        var source = SourceClassRegistry.getProvider("mmceu:IndependentStarlightProviderSource");
        assertEquals(
                receiver.getIdentifier(),
                receiver.provideEmptyNode().getProvider().getIdentifier());
        assertEquals(
                source.getIdentifier(),
                source.provideEmptySource().getProvider().getIdentifier());
        assertEquals(0F, source.provideEmptySource().produceStarlightTick(world, POS), 0F);
    }

    @Test
    public void existingHatchesKeepInventoryAndChangeOnlyTheRequiredTileIds() {
        HatchTileFix fix = new HatchTileFix();
        for (String name : new String[] {"impetus_input", "impetus_output", "starlight_input", "starlight_output"}) {
            var tag = new NBTTagCompound();
            boolean star = name.startsWith("starlight");
            tag.setString("id", star ? "mmceu:hatch_tickable" : "mmceu:hatch_static");
            tag.setString("Hatch", "mmceu:" + name);
            tag.setLong("Revision", 123L);
            fix.fixTagCompound(tag);
            fix.fixTagCompound(tag);
            assertEquals(
                    star ? "mmceu:" + name : name.endsWith("input") ? "mmceu:hatch_tickable" : "mmceu:hatch_static",
                    tag.getString("id"));
            assertEquals(123L, tag.getLong("Revision"));
        }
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
        public void markChunkDirty(BlockPos pos, TileEntity tile) {}

        @Override
        public void notifyBlockUpdate(BlockPos pos, IBlockState before, IBlockState after, int flags) {
            updates++;
        }
    }
}
