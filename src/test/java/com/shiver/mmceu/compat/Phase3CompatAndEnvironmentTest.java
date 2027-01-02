package com.shiver.mmceu.compat;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.abyssalcraft.AbyssalCraftPlugin;
import com.shiver.mmceu.compat.abyssalcraft.TilePotentialEnergyHatch;
import com.shiver.mmceu.compat.crafttweaker.builder.MagicPrimer;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipePrimer;
import com.shiver.mmceu.compat.embers.EmberResourceType;
import com.shiver.mmceu.compat.embers.EmbersPlugin;
import com.shiver.mmceu.compat.embers.EmbersTier;
import com.shiver.mmceu.compat.iceandfire.DragonBreathType;
import com.shiver.mmceu.compat.iceandfire.IceAndFirePlugin;
import com.shiver.mmceu.compat.iceandfire.TileDragonBreathHatch;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.magic.bloodmagic.MeteorResourceType;
import com.shiver.mmceu.compat.magic.naturesaura.AuraResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.mekanism.LaserResourceType;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.compat.multichunk.AdaptiveRefreshScheduler;
import com.shiver.mmceu.compat.multichunk.ChunkRangeReader;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.compat.nuclearcraft.NuclearCraftPlugin;
import com.shiver.mmceu.compat.nuclearcraft.ScrubbedChunksCache;
import com.shiver.mmceu.compat.nuclearcraft.ScrubberResourceType;
import com.shiver.mmceu.compat.sereneseasons.SeasonName;
import com.shiver.mmceu.compat.sereneseasons.SereneSeasonsPlugin;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.item.ItemMechanicalBindingTool;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.EnvironmentDetectorBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BiomeResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.DimensionResourceType;
import com.shiver.mmceu.hatch.resource.EnvironmentRequirementStack;
import com.shiver.mmceu.hatch.resource.EnvironmentResourceType;
import com.shiver.mmceu.loader.RecipeDefinitionIR;
import crafttweaker.api.world.IBiome;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.ChunkPos;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.aspects.Aspect;

public class Phase3CompatAndEnvironmentTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @After
    public void cleanupScrubberCache() {
        ScrubbedChunksCache.clear();
    }

    private static TileHatch createTile(HatchSpec spec) {
        return spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
    }

    // =========================================================================
    // 1. Unified Environment Detection & Binding Tool
    // =========================================================================

    @Test
    public void configurableBiomeAndDimensionDetectorsBindPersistAndMatch() {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);

        TileHatch biomeHatch = createTile(hatches.getById("configurable_biome_input"));
        EnvironmentDetectorBehavior.BiomeBehavior biome =
                biomeHatch.behavior(EnvironmentDetectorBehavior.BiomeBehavior.class);
        assertNotNull(biome);
        assertTrue(biome.isConfigurable());
        assertNull(biome.boundBiomeRegistryName());

        // TOP displays unbound before binding
        List<String> topLines = new ArrayList<>();
        TopSectionChain.defaults()
                .appendHatch(biomeHatch, new TopContext(false, false, false, null, m -> false), topLines::add);
        assertEquals(Collections.singletonList("{*top.mmceu.detector.unbound*}"), topLines);

        // Bind via tool NBT & persist through tile NBT
        ItemStack tool = new ItemStack(new ItemMechanicalBindingTool());
        ItemMechanicalBindingTool.writeBinding(tool, -1, "minecraft:hell");
        NBTTagCompound binding = ItemMechanicalBindingTool.getBinding(tool);
        assertNotNull(binding);
        assertEquals(-1, binding.getInteger(ItemMechanicalBindingTool.TAG_DIMENSION));
        assertEquals("minecraft:hell", binding.getString(ItemMechanicalBindingTool.TAG_BIOME));

        biome.bindBiome(binding.getString(ItemMechanicalBindingTool.TAG_BIOME));
        assertEquals("minecraft:hell", biome.activeBiomeRegistryName());

        TileHatch restoredBiome = createTile(hatches.getById("configurable_biome_input"));
        restoredBiome.readFromNBT(biomeHatch.writeToNBT(new NBTTagCompound()));
        BiomeResourceType.Detector restoredBiomeDetector =
                restoredBiome.findStorageHandler(BiomeResourceType.Detector.class);
        assertEquals("minecraft:hell", restoredBiomeDetector.boundBiomeRegistryName());
        assertEquals("minecraft:hell", restoredBiomeDetector.activeBiomeRegistryName());

        var biomeLedger = BuiltinResources.BIOME.createLedgerView();
        BuiltinResources.BIOME.accumulateIntoLedger(restoredBiomeDetector, biomeLedger);
        assertEquals(
                8,
                BuiltinResources.BIOME.computeMaxInputParallel(
                        BuiltinResources.BIOME.cost("MINECRAFT:HELL"), 8, biomeLedger));
        assertEquals(
                0,
                BuiltinResources.BIOME.computeMaxInputParallel(
                        BuiltinResources.BIOME.cost("minecraft:plains"), 8, biomeLedger));

        // Configurable dimension detector
        TileHatch dimHatch = createTile(hatches.getById("configurable_dimension_input"));
        EnvironmentDetectorBehavior.DimensionBehavior dim =
                dimHatch.behavior(EnvironmentDetectorBehavior.DimensionBehavior.class);
        assertNotNull(dim);
        assertTrue(dim.isConfigurable());
        dim.bindDimension(binding.getInteger(ItemMechanicalBindingTool.TAG_DIMENSION));
        assertTrue(dim.hasActiveDimension());
        assertEquals(-1, dim.activeDimensionId());

        TileHatch restoredDim = createTile(hatches.getById("configurable_dimension_input"));
        restoredDim.readFromNBT(dimHatch.writeToNBT(new NBTTagCompound()));
        DimensionResourceType.Detector restoredDimDetector =
                restoredDim.findStorageHandler(DimensionResourceType.Detector.class);
        assertEquals(Integer.valueOf(-1), restoredDimDetector.boundDimensionId());
        assertEquals(-1, restoredDimDetector.activeDimensionId());

        var dimLedger = BuiltinResources.DIMENSION.createLedgerView();
        BuiltinResources.DIMENSION.accumulateIntoLedger(restoredDimDetector, dimLedger);
        assertEquals(
                4, BuiltinResources.DIMENSION.computeMaxInputParallel(BuiltinResources.DIMENSION.cost(-1), 4, dimLedger));
        assertEquals(
                0, BuiltinResources.DIMENSION.computeMaxInputParallel(BuiltinResources.DIMENSION.cost(0), 4, dimLedger));
    }

    @Test
    public void guguEnvironmentSensorMatchesAllSixKindsAndRoundTripsByteBuf() {
        final int[] altitude = {70};
        final long[] timeOfDay = {23000L};
        final int[] dimension = {0};
        final int[] moonPhase = {4};
        final boolean[] daytime = {false};
        final String[] biomeName = {"minecraft:plains"};
        final boolean[] raining = {false};
        final boolean[] snowing = {false};
        final boolean[] thundering = {false};

        EnvironmentResourceType.Handler sensor = new EnvironmentResourceType.Handler() {
            public int altitude() {
                return altitude[0];
            }

            public long worldTime() {
                return timeOfDay[0];
            }

            public int dimension() {
                return dimension[0];
            }

            public int moonPhase() {
                return moonPhase[0];
            }

            public boolean isDaytime() {
                return daytime[0];
            }

            public String biomeRegistryName() {
                return biomeName[0];
            }

            public boolean hasBiomeType(String typeName) {
                return "PLAINS".equalsIgnoreCase(typeName);
            }

            public boolean isRaining() {
                return raining[0];
            }

            public boolean canSnowAt() {
                return snowing[0];
            }

            public boolean isThundering() {
                return thundering[0];
            }

            public long getRevision() {
                return 1L;
            }

            public void setChangeListener(Runnable callback) {}
        };

        // Altitude (inclusive)
        EnvironmentRequirementStack altReq = EnvironmentRequirementStack.altitude(64, 128);
        assertTrue(altReq.matches(sensor));
        altitude[0] = 63;
        assertFalse(altReq.matches(sensor));
        altitude[0] = 128;
        assertTrue(altReq.matches(sensor));

        // Time wrap-around across midnight (22000..2000)
        EnvironmentRequirementStack nightWrap = EnvironmentRequirementStack.time(22000, 2000);
        assertTrue(nightWrap.matches(sensor));
        timeOfDay[0] = 500L;
        assertTrue(nightWrap.matches(sensor));
        timeOfDay[0] = 12000L;
        assertFalse(nightWrap.matches(sensor));

        // Normal time range (1000..6000)
        EnvironmentRequirementStack morning = EnvironmentRequirementStack.time(1000, 6000);
        timeOfDay[0] = 3000L;
        assertTrue(morning.matches(sensor));
        timeOfDay[0] = 7000L;
        assertFalse(morning.matches(sensor));

        // Dimension
        EnvironmentRequirementStack dimReq = EnvironmentRequirementStack.dimensions(new int[] {-1, 0});
        assertTrue(dimReq.matches(sensor));
        dimension[0] = 1;
        assertFalse(dimReq.matches(sensor));

        // Moon phase requires night (!isDaytime)
        EnvironmentRequirementStack moonReq = EnvironmentRequirementStack.moonPhases(new int[] {0, 4});
        assertTrue(moonReq.matches(sensor));
        daytime[0] = true;
        assertFalse(moonReq.matches(sensor));
        daytime[0] = false;

        // Biome list matching (case-insensitive)
        EnvironmentRequirementStack biomeReq =
                EnvironmentRequirementStack.biomes(Arrays.asList("minecraft:forest", "MINECRAFT:PLAINS"), "PLAINS");
        assertTrue(biomeReq.matches(sensor));
        biomeName[0] = "minecraft:desert";
        assertFalse(biomeReq.matches(sensor));

        // Weather
        EnvironmentRequirementStack sunny =
                EnvironmentRequirementStack.weather(EnvironmentRequirementStack.Weather.parse("sunny"));
        assertTrue(sunny.matches(sensor));
        raining[0] = true;
        assertFalse(sunny.matches(sensor));
        assertTrue(EnvironmentRequirementStack.weather(EnvironmentRequirementStack.Weather.RAINING).matches(sensor));
        snowing[0] = true;
        assertTrue(EnvironmentRequirementStack.weather(EnvironmentRequirementStack.Weather.SNOWING).matches(sensor));
        thundering[0] = true;
        assertTrue(EnvironmentRequirementStack.weather(EnvironmentRequirementStack.Weather.THUNDERING).matches(sensor));
        assertThrows(IllegalArgumentException.class, () -> EnvironmentRequirementStack.Weather.parse("acid_rain"));

        // ByteBuf round-trip for every kind
        for (EnvironmentRequirementStack req : Arrays.asList(altReq, nightWrap, dimReq, moonReq, biomeReq, sunny)) {
            ByteBuf buf = Unpooled.buffer();
            try {
                BuiltinResources.ENVIRONMENT.writeStack(buf, req);
                EnvironmentRequirementStack decoded = BuiltinResources.ENVIRONMENT.readStack(buf);
                assertTrue(req.sameKey(decoded));
                assertEquals(0, buf.readableBytes());
            } finally {
                buf.release();
            }
        }
    }

    @Test
    public void sereneSeasonsParsesSeasonsAndRegistersDetectorHatch() {
        assertEquals(SeasonName.SPRING, SeasonName.parse("spring"));
        assertEquals(SeasonName.SUMMER, SeasonName.parse("SUMMER"));
        assertEquals(SeasonName.AUTUMN, SeasonName.parse("Autumn"));
        assertEquals(SeasonName.WINTER, SeasonName.parse(" winter "));
        assertThrows(IllegalArgumentException.class, () -> SeasonName.parse("monsoon"));

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = new HatchRegistry();
        SereneSeasonsPlugin plugin = new SereneSeasonsPlugin();
        plugin.registerResources(types);
        plugin.registerHatches(hatches);
        assertSame(CompatResourceTypes.SEASON, types.getById(new ResourceLocation("mmceu:season")));
        assertNotNull(hatches.getById("season_input"));
    }

    // =========================================================================
    // 2. Single-Block Mod Hatches
    // =========================================================================

    @Test
    public void mekanismLaserStoresDoublePrecisionAndRollsBackCleanly() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        MekanismCompatPlugin plugin = new MekanismCompatPlugin();
        plugin.registerResources(types);
        plugin.registerHatches(hatches);

        HatchSpec laserSpec = hatches.getById("laser_input");
        assertNotNull(laserSpec);
        TileHatch tile = createTile(laserSpec);
        LaserResourceType.Storage storage = tile.findStorageHandler(LaserResourceType.Storage.class);
        assertNotNull(storage);
        assertFalse(storage.canLasersDig());
        assertEquals((double) Long.MAX_VALUE, storage.maxEnergy(), 1.0D);

        storage.receiveLaserEnergy(1234.5D, EnumFacing.NORTH);
        assertEquals(1234.5D, storage.storedEnergy(), 1.0E-6D);

        TransactionLog tx = new TransactionLog();
        assertTrue(LaserResourceType.INSTANCE.reserveInput(
                LaserResourceType.INSTANCE.cost(500.25D), 2, Collections.singletonList(storage), tx));
        tx.record(new TransactionLog.Action() {
            public void commit() {
                throw new IllegalStateException("fail");
            }

            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(1234.5D, storage.storedEnergy(), 1.0E-6D);

        TransactionLog ok = new TransactionLog();
        assertTrue(LaserResourceType.INSTANCE.reserveInput(
                LaserResourceType.INSTANCE.cost(500.25D), 2, Collections.singletonList(storage), ok));
        ok.commit();
        assertEquals(234.0D, storage.storedEnergy(), 1.0E-6D);
    }

    @Test
    public void abyssalCraftPotentialEnergyInterfacesAndCapacityWork() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = new HatchRegistry();
        AbyssalCraftPlugin plugin = new AbyssalCraftPlugin();
        plugin.registerResources(types);
        plugin.registerHatches(hatches);

        TilePotentialEnergyHatch input = new TilePotentialEnergyHatch(hatches.getById("potential_energy_input"));
        TilePotentialEnergyHatch output = new TilePotentialEnergyHatch(hatches.getById("potential_energy_output"));
        assertEquals(1_000_000, input.getMaxEnergy());
        assertTrue(input.canAcceptPE());
        assertFalse(input.canTransferPE());
        input.addEnergy(250.5F);
        assertEquals(250.5F, input.getContainedEnergy(), 0.01F);

        assertFalse(output.canAcceptPE());
        assertFalse(output.canTransferPE());
        output.addEnergy(100.0F);
        assertTrue(output.canTransferPE());
        assertEquals(40.0F, output.consumeEnergy(40.0F), 0.01F);
        assertEquals(60.0F, output.getContainedEnergy(), 0.01F);
    }

    @Test
    public void embersEnforcesEightTiersVolatileThresholdAndMinimumHatchTier() {
        assertEquals(8, EmbersTier.values().length);
        assertFalse(EmbersTier.TINY.acceptsVolatile());
        assertFalse(EmbersTier.MEDIUM.acceptsVolatile());
        assertTrue(EmbersTier.REINFORCED.acceptsVolatile());
        assertTrue(EmbersTier.EXTREME.acceptsVolatile());

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = new HatchRegistry();
        EmbersPlugin plugin = new EmbersPlugin();
        plugin.registerResources(types);
        plugin.registerHatches(hatches);

        HatchSpec tinySpec = hatches.getById("ember_input_tiny");
        HatchSpec smallSpec = hatches.getById("ember_input_small");
        assertNotNull(tinySpec);
        assertNotNull(smallSpec);
        assertTrue(tinySpec.preservesNbtOnDrop());

        EmberResourceType.Storage tinyA = createTile(tinySpec).findStorageHandler(EmberResourceType.Storage.class);
        EmberResourceType.Storage tinyB = createTile(tinySpec).findStorageHandler(EmberResourceType.Storage.class);
        EmberResourceType.Storage small = createTile(smallSpec).findStorageHandler(EmberResourceType.Storage.class);
        tinyA.setStoredEmber(400);
        tinyB.setStoredEmber(400);
        small.setStoredEmber(200);

        // Cost 500 requires at least SMALL (800 cap). Two TINY hatches total 800 ember, but MUST be rejected!
        EmberResourceType.Cost cost500 = EmberResourceType.INSTANCE.cost(500);
        assertEquals(EmbersTier.SMALL, cost500.minTier);
        var tinyLedger = EmberResourceType.INSTANCE.createLedgerView();
        EmberResourceType.INSTANCE.accumulateIntoLedger(tinyA, tinyLedger);
        EmberResourceType.INSTANCE.accumulateIntoLedger(tinyB, tinyLedger);
        assertEquals(0, EmberResourceType.INSTANCE.computeMaxInputParallel(cost500, 4, tinyLedger));
        assertFalse(EmberResourceType.INSTANCE.reserveInput(
                cost500, 1, Arrays.asList(tinyA, tinyB), new TransactionLog()));

        // Adding a SMALL hatch meets minimum tier and lets combined ember (400 + 200 = 600 >= 500) succeed
        var mixedLedger = EmberResourceType.INSTANCE.createLedgerView();
        EmberResourceType.INSTANCE.accumulateIntoLedger(tinyA, mixedLedger);
        EmberResourceType.INSTANCE.accumulateIntoLedger(small, mixedLedger);
        assertEquals(1, EmberResourceType.INSTANCE.computeMaxInputParallel(cost500, 4, mixedLedger));

        TransactionLog tx = new TransactionLog();
        assertTrue(EmberResourceType.INSTANCE.reserveInput(cost500, 1, Arrays.asList(tinyA, small), tx));
        tx.commit();
        assertEquals(0.0D, tinyA.storedEmber(), 1.0E-6D);
        assertEquals(100.0D, small.storedEmber(), 1.0E-6D);
    }

    @Test
    public void dragonBreathHatchCapturesChargesEnforcesTypeAndResetsOnUnlock() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = new HatchRegistry();
        IceAndFirePlugin plugin = new IceAndFirePlugin();
        plugin.registerResources(types);
        plugin.registerHatches(hatches);

        TileDragonBreathHatch tile = new TileDragonBreathHatch(hatches.getById("dragon_breath_input"));
        IceAndFirePlugin.DragonBreathBehavior behavior = tile.behavior(IceAndFirePlugin.DragonBreathBehavior.class);
        assertNotNull(behavior);
        assertEquals(DragonBreathType.EMPTY, behavior.type());
        assertEquals(20L, behavior.capacity());

        // Receive fire dragon breath
        tile.onHitWithFlame(DragonBreathType.FIRE);
        tile.onHitWithFlame(DragonBreathType.FIRE);
        assertEquals(DragonBreathType.FIRE, behavior.type());
        assertEquals(2L, behavior.charges());

        // Ice breath rejected while fire is active
        tile.onHitWithFlame(DragonBreathType.ICE);
        assertEquals(DragonBreathType.FIRE, behavior.type());
        assertEquals(2L, behavior.charges());

        // Consume both charges via recipe transaction
        MagicBuffer buf = tile.findStorageHandler(MagicBuffer.class);
        TransactionLog tx = new TransactionLog();
        assertTrue(CompatResourceTypes.DRAGON_BREATH.reserveInput(
                CompatResourceTypes.DRAGON_BREATH.cost("fire", 2, Integer.MIN_VALUE, Integer.MAX_VALUE),
                1,
                Collections.singletonList(buf),
                tx));
        tx.commit();
        assertEquals(0L, behavior.charges());

        // Empty-hand right-click unlocks and resets to EMPTY
        behavior.applyRightClick(ItemStack.EMPTY);
        assertEquals(DragonBreathType.EMPTY, behavior.type());
        assertFalse(behavior.isTypeLocked());
    }

    @Test
    public void meteorResourceEnforcesSingleSpawnAndRollback() {
        boolean[] canSpawn = {false};
        boolean[] spawned = {false};
        MeteorResourceType.Handler handler = new MeteorResourceType.Handler() {
            public boolean canSpawnMeteor() {
                return canSpawn[0] && !spawned[0];
            }

            public boolean hasAliveMeteor() {
                return spawned[0];
            }

            public boolean canSeeSky() {
                return canSpawn[0];
            }

            public boolean spawnMeteor(String catalystItemName) {
                spawned[0] = true;
                return true;
            }

            public void cancelSpawnedMeteor() {
                spawned[0] = false;
            }

            public long secondsUntilNextRefresh() {
                return 0L;
            }

            public long getRevision() {
                return 1L;
            }

            public void setChangeListener(Runnable callback) {}
        };
        MeteorResourceType.Cost cost = MeteorResourceType.INSTANCE.cost("minecraft:diamond");
        assertEquals(0, MeteorResourceType.INSTANCE.computeMaxOutputParallel(cost, 4, Collections.singletonList(handler)));
        canSpawn[0] = true;
        assertEquals(1, MeteorResourceType.INSTANCE.computeMaxOutputParallel(cost, 4, Collections.singletonList(handler)));

        TransactionLog failing = new TransactionLog();
        assertTrue(MeteorResourceType.INSTANCE.reserveOutput(cost, 1, Collections.singletonList(handler), failing));
        failing.record(new TransactionLog.Action() {
            public void commit() {
                throw new IllegalStateException("rollback meteor");
            }

            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, failing::commit);
        assertFalse(spawned[0]);

        TransactionLog ok = new TransactionLog();
        assertTrue(MeteorResourceType.INSTANCE.reserveOutput(cost, 1, Collections.singletonList(handler), ok));
        ok.commit();
        assertTrue(spawned[0]);
        assertEquals(0, MeteorResourceType.INSTANCE.computeMaxOutputParallel(cost, 4, Collections.singletonList(handler)));
    }

    @Test
    public void guguAspectOutputHonorsHaltVsSpillModes() {
        String prevAction = MMCEUConfig.current.hatches.aspectOutputFullAction;
        int prevMax = MMCEUConfig.current.hatches.aspectOutputMaxStorage;
        try {
            MMCEUConfig.current.hatches.aspectOutputMaxStorage = 10;
            ResourceTypeRegistry types = new ResourceTypeRegistry();
            HatchRegistry hatches = new HatchRegistry();
            ThaumcraftPlugin plugin = new ThaumcraftPlugin();
            plugin.registerResources(types);
            plugin.registerHatches(hatches);

            TileAspectHatch out = new TileAspectHatch(hatches.getById("aspect_output"));
            out.aspectList().add(Aspect.FIRE, 8);
            var list = Collections.singletonList(out.aspectList());

            MMCEUConfig.current.hatches.aspectOutputFullAction = "halt";
            assertEquals(
                    0,
                    AspectResourceType.INSTANCE.computeMaxOutputParallel(
                            new AspectResourceType.Cost(Aspect.FIRE, 5), 4, list));

            MMCEUConfig.current.hatches.aspectOutputFullAction = "spill_all";
            assertEquals(
                    4,
                    AspectResourceType.INSTANCE.computeMaxOutputParallel(
                            new AspectResourceType.Cost(Aspect.FIRE, 5), 4, list));
            TransactionLog tx = new TransactionLog();
            assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                    new AspectResourceType.Cost(Aspect.FIRE, 5), 1, list, tx));
            tx.commit();
            // Clamped at capacity 10; overflow 3 spilled
            assertEquals(10, out.containerContains(Aspect.FIRE));
        } finally {
            MMCEUConfig.current.hatches.aspectOutputFullAction = prevAction;
            MMCEUConfig.current.hatches.aspectOutputMaxStorage = prevMax;
        }
    }

    // =========================================================================
    // 3. Multi-Chunk Snapshot Aggregation, Backoff Scheduler & Transactions
    // =========================================================================

    @Test
    public void chunkRangeReaderAndAdaptiveBackoffSchedulerBehaveAccurately() {
        assertEquals(1, ChunkRangeReader.chunkCount(0));
        assertEquals(9, ChunkRangeReader.chunkCount(1));
        assertEquals(25, ChunkRangeReader.chunkCount(2));

        long packed = ChunkRangeReader.pack(-15, -32);
        assertEquals(-15, ChunkRangeReader.unpackX(packed));
        assertEquals(-32, ChunkRangeReader.unpackZ(packed));
        assertTrue(ChunkRangeReader.isWithinRange(packed, -14, -31, 1));
        assertFalse(ChunkRangeReader.isWithinRange(packed, -14, -31, 0));

        AtomicLong clock = new AtomicLong(1000L);
        AdaptiveRefreshScheduler scheduler = new AdaptiveRefreshScheduler(clock::get, 500L, 30_000L);
        assertTrue(scheduler.isRefreshDue());
        scheduler.recordSuccess();
        scheduler.markRefreshed();
        assertFalse(scheduler.isRefreshDue());

        // Right after success, interval starts at minIntervalMs (500ms) and increases logarithmically
        assertEquals(500L, scheduler.computeIntervalMs(0L));
        long midInterval = scheduler.computeIntervalMs(5_000L);
        assertTrue("Expected logarithmic backoff between 500 and 30000, got " + midInterval,
                midInterval > 500L && midInterval < 30_000L);
        clock.set(1499L);
        assertFalse(scheduler.isRefreshDue());
        clock.set(1000L + scheduler.computeIntervalMs(30_000L));
        assertTrue(scheduler.isRefreshDue());
        scheduler.markRefreshed();

        // After prolonged idle (30s), interval grows toward maxIntervalMs (30000ms)
        clock.set(35_000L);
        long idleInterval = scheduler.computeIntervalMs(clock.get() - 1000L);
        assertEquals(30_000L, idleInterval);
        scheduler.markRefreshed();
        assertEquals(30L, scheduler.secondsUntilNextRefresh());

        // Recording a success immediately resets backoff back to minIntervalMs
        scheduler.recordSuccess();
        assertEquals(500L, scheduler.computeIntervalMs(0L));
    }

    private static final class InMemoryChunkBackend implements MultiChunkResourceType.Backend {
        final Map<Long, Double> values = new HashMap<>();
        final String variant;

        InMemoryChunkBackend(String variant) {
            this.variant = variant;
        }

        void set(int cx, int cz, double val) {
            values.put(ChunkRangeReader.pack(cx, cz), val);
        }

        double get(int cx, int cz) {
            return values.getOrDefault(ChunkRangeReader.pack(cx, cz), 0.0D);
        }

        @Override
        public Object worldKey() {
            return "mem";
        }

        @Override
        public int centerChunkX() {
            return 0;
        }

        @Override
        public int centerChunkZ() {
            return 0;
        }

        @Override
        public Iterable<String> variants() {
            return Collections.singletonList(variant);
        }

        @Override
        public double readChunk(int cx, int cz, String v) {
            return variant.equals(v) ? get(cx, cz) : 0.0D;
        }

        @Override
        public double drainChunk(int cx, int cz, String v, double amount) {
            double curr = get(cx, cz);
            double drained = Math.min(curr, amount);
            set(cx, cz, curr - drained);
            return drained;
        }

        @Override
        public double addChunk(int cx, int cz, String v, double amount, double maxPerChunk) {
            double curr = get(cx, cz);
            double add = Math.min(amount, Math.max(0.0D, maxPerChunk - curr));
            set(cx, cz, curr + add);
            return add;
        }
    }

    @Test
    public void multiChunkSnapshotInputOutputLowestFirstWaterFillAndRollbackWork() {
        // 1) LOWEST_FIRST (Thaumcraft Vis) + minPerChunk input floor + full rollback
        InMemoryChunkBackend visBackend = new InMemoryChunkBackend("");
        visBackend.set(-1, -1, 5.0D);
        visBackend.set(0, 0, 20.0D);
        visBackend.set(1, 1, 50.0D);
        MultiChunkResourceType.SnapshotBuffer visBuf = new MultiChunkResourceType.SnapshotBuffer(CompatResourceTypes.VIS);
        visBuf.attach(visBackend);
        visBuf.refresh(); // initial range 0 -> only chunk (0,0)

        MultiChunkResourceType.Cost visInput = CompatResourceTypes.VIS.cost("", 30.0D, 1, 10.0D, 32766.0D);
        // Range 1 exceeds coveredRange 0 -> requests expansion and returns 0 until refreshed
        assertEquals(0.0D, visBuf.sampledInputAvailable(visInput), 1.0E-6D);
        assertTrue(visBuf.needsRangeExpansion());
        visBuf.refresh();
        assertFalse(visBuf.needsRangeExpansion());
        // Available above minPerChunk=10: (0,0) gives 10, (1,1) gives 40, (-1,-1) gives 0 => total 50
        assertEquals(50.0D, visBuf.sampledInputAvailable(visInput), 1.0E-6D);

        // Rollback test: reserve 30, fail downstream, confirm every chunk restored
        TransactionLog failTx = new TransactionLog();
        assertTrue(CompatResourceTypes.VIS.reserveInput(visInput, 1, Collections.singletonList(visBuf), failTx));
        failTx.record(new TransactionLog.Action() {
            public void commit() {
                throw new IllegalStateException("downstream failure");
            }

            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, failTx::commit);
        assertEquals(5.0D, visBackend.get(-1, -1), 1.0E-6D);
        assertEquals(20.0D, visBackend.get(0, 0), 1.0E-6D);
        assertEquals(50.0D, visBackend.get(1, 1), 1.0E-6D);

        // Commit input of 30
        TransactionLog okIn = new TransactionLog();
        assertTrue(CompatResourceTypes.VIS.reserveInput(visInput, 1, Collections.singletonList(visBuf), okIn));
        okIn.commit();
        assertEquals(45.0D, visBackend.get(-1, -1) + visBackend.get(0, 0) + visBackend.get(1, 1), 1.0E-6D);
        assertTrue(visBackend.get(0, 0) >= 10.0D - 1.0E-6D);
        assertTrue(visBackend.get(1, 1) >= 10.0D - 1.0E-6D);

        // 2) EQUALIZE water-filling (Blood Magic Demon Will)
        InMemoryChunkBackend willBackend = new InMemoryChunkBackend("default");
        // 3x3 = 9 chunks; set 7 chunks to 100 (capped), leaving 2 chunks at 10 and 30
        ChunkRangeReader.forEachChunk(0, 0, 1, (x, z) -> willBackend.set(x, z, 100.0D));
        willBackend.set(0, 0, 10.0D);
        willBackend.set(1, 0, 30.0D);
        MultiChunkResourceType.SnapshotBuffer willBuf =
                new MultiChunkResourceType.SnapshotBuffer(CompatResourceTypes.WILL);
        willBuf.attach(willBackend);
        willBuf.ensureRange(1);
        willBuf.refresh();

        // Output 40 with maxPerChunk=100: water-filling raises (0,0) from 10->30 (uses 20), then splits remaining 20 equally -> both become 40!
        MultiChunkResourceType.Cost willOut = CompatResourceTypes.WILL.cost("raw", 40.0D, 1, 0.0D, 100.0D);
        TransactionLog eqTx = new TransactionLog();
        assertTrue(CompatResourceTypes.WILL.reserveOutput(willOut, 1, Collections.singletonList(willBuf), eqTx));
        eqTx.commit();
        assertEquals(40.0D, willBackend.get(0, 0), 1.0E-6D);
        assertEquals(40.0D, willBackend.get(1, 0), 1.0E-6D);
    }

    @Test
    public void nuclearCraftScrubberCacheRefCountsOverlappingRanges() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = new HatchRegistry();
        NuclearCraftPlugin plugin = new NuclearCraftPlugin();
        plugin.registerResources(types);
        plugin.registerHatches(hatches);
        assertNotNull(hatches.getById("radiation_input"));
        assertNotNull(hatches.getById("radiation_output"));
        assertNotNull(hatches.getById("scrubber_input"));

        ScrubbedChunksCache.Key shared = ScrubbedChunksCache.Key.of(0, new ChunkPos(0, 0));
        ScrubbedChunksCache.Key edge = ScrubbedChunksCache.Key.of(0, new ChunkPos(1, 0));
        ScrubbedChunksCache.addChunks(Arrays.asList(shared, edge));
        ScrubbedChunksCache.addChunks(Collections.singletonList(shared));
        assertTrue(ScrubbedChunksCache.isChunkScrubbed(0, new ChunkPos(0, 0)));
        assertTrue(ScrubbedChunksCache.isChunkScrubbed(0, new ChunkPos(1, 0)));
        assertEquals(2, ScrubbedChunksCache.activeChunkCount());

        ScrubbedChunksCache.removeChunks(Arrays.asList(shared, edge));
        // shared still ref-counted at 1; edge removed
        assertTrue(ScrubbedChunksCache.isChunkScrubbed(0, new ChunkPos(0, 0)));
        assertFalse(ScrubbedChunksCache.isChunkScrubbed(0, new ChunkPos(1, 0)));

        ScrubbedChunksCache.removeChunks(Collections.singletonList(shared));
        assertFalse(ScrubbedChunksCache.isChunkScrubbed(0, new ChunkPos(0, 0)));
        assertEquals(0, ScrubbedChunksCache.activeChunkCount());
    }

    // =========================================================================
    // 4. CraftTweaker Parameter Parsing & Legacy Block Aliases
    // =========================================================================

    @Test
    public void craftTweakerPhase3MethodsParseEveryParameterCorrectly() {
        RecipePrimer p = RecipeBuilder.newBuilder("phase3_ct", "mmceu:test", 40);
        IBiome fakeBiome = (IBiome) Proxy.newProxyInstance(
                IBiome.class.getClassLoader(),
                new Class<?>[] {IBiome.class},
                (proxy, method, args) -> "getId".equals(method.getName()) ? "minecraft:taiga" : null);

        MagicPrimer.addBiomeInput(p, "minecraft:desert");
        MagicPrimer.addDimensionInput(p, -1);
        MagicPrimer.addSeasonInput(p, "autumn");
        MagicPrimer.setBiome(p, new IBiome[] {fakeBiome});
        MagicPrimer.setAltitude(p, 10, 60);
        MagicPrimer.setTime(p, 22000, 2000);
        MagicPrimer.setDimension(p, new int[] {0, -1});
        MagicPrimer.setMoonPhase(p, new int[] {0});
        MagicPrimer.setWeather(p, "raining");
        MagicPrimer.addLaserInput(p, 2500.5D);
        MagicPrimer.addPotentialEnergyInput(p, 125.0F);
        MagicPrimer.addPotentialEnergyOutput(p, 60.0F);
        MagicPrimer.addEmberInput(p, 1200);
        MagicPrimer.addEmberOutput(p, 400);
        MagicPrimer.addFireDragonBreathInput(p, 5);
        MagicPrimer.addIceDragonBreathInput(p, 3);
        MagicPrimer.addLightningDragonBreathInput(p, 7);
        MagicPrimer.addRadiationInput(p, 2, 500);
        MagicPrimer.addRadiationOutput(p, 1, 250);
        MagicPrimer.addScrubber(p, 2);
        MagicPrimer.addVisInput(p, 50.0F, 1, 10);
        MagicPrimer.addVisOutput(p, 25.0F, 2, 300);
        MagicPrimer.addFluxInput(p, 12.5F, 1, 5);
        MagicPrimer.addFluxOutput(p, 7.5F, 0, 200);
        MagicPrimer.addWillInput(p, 2, 40, 5, 90, "destructive");
        MagicPrimer.addWillOutput(p, "steadfast", 20, 0, 80);
        MagicPrimer.addMeteorOutput(p, "minecraft:diamond");
        MagicPrimer.addAuraInput(p, 1500, true);
        MagicPrimer.addStarlightInput(p, 2400, "discidia");
        MagicPrimer.addManaPerTickInput(p, 100);
        MagicPrimer.addManaPerTickOutput(p, 50);
        MagicPrimer.addAspectInput(p, 16, "ignis");
        MagicPrimer.addAspcetOutput(p, 8, "aqua");

        RecipeDefinitionIR ir = p.definition();
        assertEquals(33, ir.requirements.size());

        // Check Radiation parameter order: (chunkRange=2, amount=500)
        RecipeRequirement<?, ?, ?> radIn = ir.requirements.get(17);
        assertSame(CompatResourceTypes.RADIATION, radIn.type);
        assertEquals(HatchRole.INPUT, radIn.io);
        MultiChunkResourceType.Cost radCost = (MultiChunkResourceType.Cost) radIn.stack;
        assertEquals(2, radCost.chunkRange);
        assertEquals(500.0D, radCost.amount, 1.0E-6D);

        // Check Scrubber
        RecipeRequirement<?, ?, ?> scrub = ir.requirements.get(19);
        assertSame(ScrubberResourceType.INSTANCE, scrub.type);
        assertTrue(scrub.perTick);
        assertEquals(2, ((ScrubberResourceType.Cost) scrub.stack).chunkRange);

        // Check Vis parameter order: (amount=50, chunkRange=1, min=10)
        MultiChunkResourceType.Cost visCost = (MultiChunkResourceType.Cost) ir.requirements.get(20).stack;
        assertEquals(50.0D, visCost.amount, 1.0E-6D);
        assertEquals(1, visCost.chunkRange);
        assertEquals(10.0D, visCost.minPerChunk, 1.0E-6D);

        // Check Will multi-chunk & ModularMagic overloads
        MultiChunkResourceType.Cost willIn = (MultiChunkResourceType.Cost) ir.requirements.get(24).stack;
        assertEquals(2, willIn.chunkRange);
        assertEquals(40.0D, willIn.amount, 1.0E-6D);
        assertEquals(5.0D, willIn.minPerChunk, 1.0E-6D);
        assertEquals(90.0D, willIn.maxPerChunk, 1.0E-6D);
        assertEquals("destructive", willIn.variant);

        MultiChunkResourceType.Cost willOut = (MultiChunkResourceType.Cost) ir.requirements.get(25).stack;
        assertEquals(0, willOut.chunkRange);
        assertEquals(20.0D, willOut.amount, 1.0E-6D);
        assertEquals(80.0D, willOut.maxPerChunk, 1.0E-6D);
        assertEquals("steadfast", willOut.variant);

        // Check Aura force + perTick
        RecipeRequirement<?, ?, ?> auraReq = ir.requirements.get(27);
        assertSame(AuraResourceType.INSTANCE, auraReq.type);
        assertTrue(auraReq.perTick);
        assertTrue(((AuraResourceType.Cost) auraReq.stack).force);

        // Check Botania perTick mana
        RecipeRequirement<?, ?, ?> manaIn = ir.requirements.get(29);
        assertTrue(manaIn.perTick);
        assertEquals(HatchRole.INPUT, manaIn.io);
        RecipeRequirement<?, ?, ?> manaOut = ir.requirements.get(30);
        assertTrue(manaOut.perTick);
        assertEquals(HatchRole.OUTPUT, manaOut.io);

        // Check Embers minimum tier computation
        EmberResourceType.Cost emberCost = (EmberResourceType.Cost) ir.requirements.get(12).stack;
        assertEquals(EmbersTier.MEDIUM, emberCost.minTier);

        // Check Dragon Breath variants
        assertEquals("fire", ((MagicResourceType.Cost) ir.requirements.get(14).stack).variant);
        assertEquals("ice", ((MagicResourceType.Cost) ir.requirements.get(15).stack).variant);
        assertEquals("lightning", ((MagicResourceType.Cost) ir.requirements.get(16).stack).variant);
    }

    @Test
    public void legacyBlockAliasesCoverAddonsComplementAndGugu() {
        for (String legacy : Arrays.asList(
                "modularmachineryaddons:blockbiomeproviderinput",
                "modularmachineryaddons:blockdimensionproviderinput",
                "modularmachineryaddons:blocklaserinput",
                "modularmachineryaddons:blockpotentialenergyproviderinput",
                "modularmachineryaddons:blockpotentialenergyprovideroutput",
                "modularmachineryaddons:blockdragonbreathinput",
                "modularmachineryaddons:blockmeteorprovideroutput",
                "modularmachineryaddons:blockradiationproviderinput",
                "modularmachineryaddons:blockradiationprovideroutput",
                "modularmachineryaddons:blockscrubberproviderinput",
                "modularmachineryaddons:blockvisproviderinput",
                "modularmachineryaddons:blockvisprovideroutput",
                "modularmachineryaddons:blockfluxproviderinput",
                "modularmachineryaddons:blockfluxprovideroutput",
                "modularmachineryaddons:blockwillmultichunkproviderinput",
                "modularmachineryaddons:blockwillmultichunkprovideroutput",
                "mmce_complement:configurable_biome_provider",
                "mmce_complement:configurable_dimension_provider",
                "mmce_complement:season_detector_hatch",
                "gugu-utils:environmenthatch",
                "gugu-utils:emberinputhatch",
                "gugu-utils:aurainputhatch",
                "gugu-utils:auraoutputhatch",
                "gugu-utils:aspecthatch",
                "gugu-utils:starlightinputhatch",
                "gugu-utils:sparkmanahatch")) {
            assertTrue("Missing legacy alias: " + legacy, LegacyBlockAliases.isLegacyBlockId(new ResourceLocation(legacy)));
        }
    }
}
