package com.shiver.mmceu.hatch;

import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import WayofTime.bloodmagic.orb.BloodOrb;
import WayofTime.bloodmagic.orb.IBloodOrb;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.renderer.HatchModelMapper;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.compat.magic.astralsorcery.AstralSorceryPlugin;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType;
import com.shiver.mmceu.compat.magic.bloodmagic.BloodMagicPlugin;
import com.shiver.mmceu.compat.magic.botania.BotaniaPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.magic.thaumicaugmentation.ThaumicAugmentationPlugin;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkHatchBehavior;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasHandler;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import thaumcraft.api.aspects.Aspect;

public class HatchDefaultsAndConfigRegressionTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static Gas testGas;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        Gas existing = GasRegistry.getGas("mmceu_hybrid_test_gas");
        testGas = existing != null ? existing : GasRegistry.register(new Gas("mmceu_hybrid_test_gas", 0x33AACC));
    }

    @SuppressWarnings("unchecked")
    private static <T> Capability<T> token(Class<T> type) throws Exception {
        Constructor<?> constructor = Capability.class.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        return (Capability<T>) constructor.newInstance(type.getName(), null, null);
    }

    private static TileHatch createTile(HatchSpec spec) {
        return spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
    }

    @Test
    public void builtinHatchTiersAndDefaultValuesMatchOriginalBaseline() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        assertEquals(88, registry.size());

        HatchTier[] itemTiers = {
            HatchTier.TINY,
            HatchTier.SMALL,
            HatchTier.NORMAL,
            HatchTier.REINFORCED,
            HatchTier.BIG,
            HatchTier.HUGE,
            HatchTier.LUDICROUS
        };
        int[] itemSlots = {1, 4, 6, 9, 12, 16, 32};
        for (int i = 0; i < itemTiers.length; i++) {
            for (String dir : new String[] {"input", "output"}) {
                HatchSpec spec = registry.getById("item_" + dir + "_" + itemTiers[i].getName());
                assertNotNull(spec);
                TileHatch tile = createTile(spec);
                assertEquals(
                        itemSlots[i],
                        tile.findStorageHandler(FlatItemStorage.class).getSlots());
            }
        }

        HatchTier[] fluidTiers = {
            HatchTier.TINY,
            HatchTier.SMALL,
            HatchTier.NORMAL,
            HatchTier.REINFORCED,
            HatchTier.BIG,
            HatchTier.HUGE,
            HatchTier.LUDICROUS,
            HatchTier.VACUUM
        };
        int[] fluidSizes = {100, 400, 1000, 2000, 4500, 8000, 16000, 32000};
        for (int i = 0; i < fluidTiers.length; i++) {
            for (String dir : new String[] {"input", "output"}) {
                HatchSpec spec = registry.getById("fluid_" + dir + "_" + fluidTiers[i].getName());
                assertNotNull(spec);
                TileHatch tile = createTile(spec);
                assertEquals(
                        fluidSizes[i],
                        tile.findStorageHandler(FlatFluidStorage.class).getTankCapacity(0));
            }
        }
        assertEquals(
                "size=vacuum",
                HatchModelMapper.resolve(registry.getById("fluid_input_vacuum"))
                        .blockState
                        .getVariant());
        assertEquals(
                "size=vacuum",
                HatchModelMapper.resolve(registry.getById("fluid_output_vacuum"))
                        .blockState
                        .getVariant());

        HatchTier[] energyTiers = {
            HatchTier.TINY,
            HatchTier.SMALL,
            HatchTier.NORMAL,
            HatchTier.REINFORCED,
            HatchTier.BIG,
            HatchTier.HUGE,
            HatchTier.LUDICROUS,
            HatchTier.ULTIMATE
        };
        long[] energySizes = {2048, 4096, 8192, 16384, 32768, 131072, 524288, 2097152};
        long[] energyLimits = {128, 512, 512, 2048, 8192, 32768, 131072, 131072};
        for (int i = 0; i < energyTiers.length; i++) {
            for (String dir : new String[] {"input", "output"}) {
                HatchSpec spec = registry.getById("energy_" + dir + "_" + energyTiers[i].getName());
                assertNotNull(spec);
                TileHatch tile = createTile(spec);
                LongEnergyStorage storage = tile.findStorageHandler(LongEnergyStorage.class);
                assertEquals(energySizes[i], storage.getCapacityLong());
                assertEquals(energyLimits[i], storage.maxReceiveLong());
                assertEquals(energyLimits[i], storage.maxExtractLong());
            }
        }

        String[] controlTiers = {"normal", "reinforced", "elite", "super", "ultimate"};
        int[] parallelMax = {4, 16, 64, 256, 1024};
        int[] upgradeSlots = {3, 6, 9, 12, 18};
        for (int i = 0; i < controlTiers.length; i++) {
            HatchSpec pSpec = registry.getById("parallel_controller_" + controlTiers[i]);
            assertNotNull(pSpec);
            assertEquals(
                    parallelMax[i],
                    createTile(pSpec).behavior(ParallelBehavior.class).maxParallel());
            HatchSpec uSpec = registry.getById("upgrade_bus_" + controlTiers[i]);
            assertNotNull(uSpec);
            assertEquals(
                    upgradeSlots[i],
                    createTile(uSpec).behavior(UpgradeBehavior.class).handler().getSlots());
        }

        for (int i = 0; i < 5; i++) {
            int limit = 8 << (i * 2);
            var spec = registry.getById("parallel_controller_tier_" + limit);
            assertEquals(
                    limit, createTile(spec).behavior(ParallelBehavior.class).maxParallel());
            assertTrue(LegacyBlockAliases.isLegacyBlockId(
                    new ResourceLocation("modularmachinery:blockparallelcontroller_whimcraft_" + i)));
        }
        assertNotNull(registry.getById("parallel_equalizer_hatch"));
        assertNotNull(registry.getById("smart_interface"));

        for (String removed : new String[] {
            "item_input_ultimate",
            "item_output_ultimate",
            "item_input_insane",
            "item_output_insane",
            "fluid_input_ultimate",
            "fluid_output_ultimate",
            "fluid_input_insane",
            "fluid_output_insane",
            "energy_input_insane",
            "energy_output_insane",
            "gas_input_tiny",
            "gas_input_normal",
            "gas_output_normal",
            "parallel_controller",
            "upgrade_bus",
            "smart_interface_string",
            "group_input"
        }) {
            assertNull("Removed hatch still registered: " + removed, registry.getById(removed));
        }

        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockparallelcontroller")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockupgradebus")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockgasinputhatch")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blocksmartinterface")));
    }

    @Test
    public void hatchConfigRoundTripsAndAppliesOnReRegistration() throws Exception {
        MMCEUConfig previous = MMCEUConfig.current;
        try {
            File cfgFile = new File(folder.newFolder("cfg"), "mmceu.cfg");
            MMCEUConfig custom = new MMCEUConfig(cfgFile);
            custom.hatches.itemBusSlots.put(HatchTier.TINY, 5);
            custom.hatches.itemBusSlots.put(HatchTier.LUDICROUS, 99);
            custom.hatches.fluidHatchSize.put(HatchTier.VACUUM, 128000);
            custom.hatches.energyHatchSize.put(HatchTier.ULTIMATE, 10_000_000_000L);
            custom.hatches.energyHatchLimit.put(HatchTier.ULTIMATE, 5_000_000_000L);
            custom.hatches.parallelUltimate = 2048;
            custom.hatches.upgradeUltimate = 15;
            custom.hatches.aspectCapacity = 777;
            custom.hatches.aspectOutputMaxStorage = 777;
            custom.hatches.aspectOutputFullAction = "halt";
            custom.hatches.manaCapacity = 250000;
            custom.hatches.impetusCapacity = 3333;
            custom.hatches.starlightCapacity = 44444;
            custom.hatches.willCapacity = 55555;
            custom.hatches.lifeEssenceOrbCacheDivisor = 5;
            custom.hatches.lifeEssenceCapacityOverride = 88888;
            custom.hatches.laserCapacity = 999999L;
            custom.hatches.potentialEnergyCapacity = 750000;
            custom.hatches.dragonBreathCapacity = 35;
            custom.hatches.multiChunkMinIntervalMs = 250;
            custom.hatches.multiChunkMaxIntervalMs = 15000;
            custom.hatches.meFluidBusCapacity = 64000;
            custom.hatches.meFluidBusDefaultTarget = 4000;
            custom.hatches.meGasBusCapacity = 48000;
            custom.hatches.meGasBusDefaultTarget = 2000;
            custom.maintenance.baseDamagePerRecipe = 0.00000025;
            custom.maintenance.autoRepairDelayTicks = 125;
            custom.maintenance.maintenanceItems = new String[] {"minecraft:iron_pickaxe@0:2"};
            custom.muffler.byproductItem = "minecraft:coal";
            custom.muffler.byproductMeta = 1;
            custom.muffler.blockWhenFull = false;
            custom.muffler.meByproductChance = .72;
            custom.muffler.passableBlocks = new String[] {"minecraft:glass"};
            custom.adapters.crucibleTime = 19;
            custom.save();

            MMCEUConfig reloaded = new MMCEUConfig(cfgFile);
            assertEquals(5, reloaded.hatches.itemBusSlots(HatchTier.TINY));
            assertEquals(32, reloaded.hatches.itemBusSlots(HatchTier.LUDICROUS));
            assertEquals(128000, reloaded.hatches.fluidHatchSize(HatchTier.VACUUM));
            assertEquals(10_000_000_000L, reloaded.hatches.energyHatchSize(HatchTier.ULTIMATE));
            assertEquals(5_000_000_000L, reloaded.hatches.energyHatchLimit(HatchTier.ULTIMATE));
            assertEquals(2048, reloaded.hatches.parallelUltimate);
            assertEquals(15, reloaded.hatches.upgradeUltimate);
            assertEquals(777, reloaded.hatches.aspectCapacity);
            assertEquals(777, reloaded.hatches.aspectOutputMaxStorage);
            assertEquals("halt", reloaded.hatches.aspectOutputFullAction);
            assertEquals(250000, reloaded.hatches.manaCapacity);
            assertEquals(3333, reloaded.hatches.impetusCapacity);
            assertEquals(44444, reloaded.hatches.starlightCapacity);
            assertEquals(55555, reloaded.hatches.willCapacity);
            assertEquals(5, reloaded.hatches.lifeEssenceOrbCacheDivisor);
            assertEquals(88888, reloaded.hatches.lifeEssenceCapacityOverride);
            assertEquals(999999L, reloaded.hatches.laserCapacity);
            assertEquals(750000, reloaded.hatches.potentialEnergyCapacity);
            assertEquals(35, reloaded.hatches.dragonBreathCapacity);
            assertEquals(250, reloaded.hatches.multiChunkMinIntervalMs);
            assertEquals(15000, reloaded.hatches.multiChunkMaxIntervalMs);
            assertEquals(64000, reloaded.hatches.meFluidBusCapacity);
            assertEquals(4000, reloaded.hatches.meFluidBusDefaultTarget);
            assertEquals(48000, reloaded.hatches.meGasBusCapacity);
            assertEquals(2000, reloaded.hatches.meGasBusDefaultTarget);

            assertEquals(.00000025, reloaded.maintenance.baseDamagePerRecipe, 0);
            assertEquals(125, reloaded.maintenance.autoRepairDelayTicks);
            assertArrayEquals(custom.maintenance.maintenanceItems, reloaded.maintenance.maintenanceItems);
            assertEquals("minecraft:coal", reloaded.muffler.byproductItem);
            assertEquals(1, reloaded.muffler.byproductMeta);
            assertFalse(reloaded.muffler.blockWhenFull);
            assertEquals(.72, reloaded.muffler.meByproductChance, 0);
            assertArrayEquals(custom.muffler.passableBlocks, reloaded.muffler.passableBlocks);
            assertEquals(19, reloaded.adapters.crucibleTime);
            MMCEUConfig.current = reloaded;
            ResourceTypeRegistry types = new ResourceTypeRegistry();
            BuiltinResources.registerAll(types);
            HatchRegistry hatches = new HatchRegistry();
            BuiltinHatches.registerAll(hatches);
            Set<String> mods = new HashSet<>(Arrays.asList(
                    "mekanism",
                    "appliedenergistics2",
                    "astralsorcery",
                    "bloodmagic",
                    "botania",
                    "thaumcraft",
                    "thaumicaugmentation"));
            CompatPluginManager plugins = new CompatPluginManager(mods::contains).registerDefaults();
            plugins.load(types, hatches);
            assertTrue(plugins.failures().toString(), plugins.failures().isEmpty());

            assertEquals(
                    5,
                    createTile(hatches.getById("item_input_tiny"))
                            .findStorageHandler(FlatItemStorage.class)
                            .getSlots());
            TileHatch vacuum = createTile(hatches.getById("fluid_input_vacuum"));
            assertEquals(
                    128000, vacuum.findStorageHandler(FlatFluidStorage.class).getTankCapacity(0));
            assertEquals(128000, vacuum.findStorageHandler(FlatGasStorage.class).getCapacity());
            LongEnergyStorage ultimateEnergy =
                    createTile(hatches.getById("energy_input_ultimate")).findStorageHandler(LongEnergyStorage.class);
            assertEquals(10_000_000_000L, ultimateEnergy.getCapacityLong());
            assertEquals(5_000_000_000L, ultimateEnergy.maxReceiveLong());
            assertEquals(
                    2048,
                    createTile(hatches.getById("parallel_controller_ultimate"))
                            .behavior(ParallelBehavior.class)
                            .maxParallel());
            assertEquals(
                    15,
                    createTile(hatches.getById("upgrade_bus_ultimate"))
                            .behavior(UpgradeBehavior.class)
                            .handler()
                            .getSlots());

            assertEquals(
                    64000,
                    createTile(hatches.getById("me_fluid_input"))
                            .findStorageHandler(FlatFluidStorage.class)
                            .getTankCapacity(0));
            assertEquals(
                    48000,
                    createTile(hatches.getById("me_gas_input"))
                            .findStorageHandler(FlatGasStorage.class)
                            .getCapacity());

            TileAspectHatch aspectTile = new TileAspectHatch(hatches.getById("aspect_input"));
            assertEquals(
                    777,
                    aspectTile.findStorageHandler(ResourceHandler.Gauge.class).capacity());
            assertEquals(777, aspectTile.addEssentia(Aspect.FIRE, 1000, EnumFacing.NORTH));
            assertEquals(
                    250000L,
                    createTile(hatches.getById("mana_input"))
                            .findStorageHandler(MagicBuffer.class)
                            .capacity());
            assertEquals(
                    3333L,
                    createTile(hatches.getById("impetus_input"))
                            .findStorageHandler(MagicBuffer.class)
                            .capacity());
            assertEquals(
                    2000L,
                    createTile(hatches.getById("starlight_input_basic"))
                            .findStorageHandler(StarlightResourceType.Handler.class)
                            .capacity());
            assertEquals(
                    8000L,
                    createTile(hatches.getById("starlight_input_trait"))
                            .findStorageHandler(StarlightResourceType.Handler.class)
                            .capacity());
            assertEquals(
                    32000L,
                    createTile(hatches.getById("starlight_input_brilliant"))
                            .findStorageHandler(StarlightResourceType.Handler.class)
                            .capacity());
            assertSame(
                    CompatResourceTypes.WILL,
                    createTile(hatches.getById("will_input"))
                            .behavior(MultiChunkHatchBehavior.class)
                            .buffer()
                            .type);
            assertEquals(
                    88888L,
                    createTile(hatches.getById("life_essence_input"))
                            .findStorageHandler(MagicBuffer.class)
                            .capacity());
        } finally {
            MMCEUConfig.current = previous;
        }
    }

    @Test
    public void hybridFluidGasHatchesEnforceStrictMutualExclusionAndDirectionality() throws Exception {
        Capability<IFluidHandler> oldFluid = CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY;
        Capability<IGasHandler> oldGas = Capabilities.GAS_HANDLER_CAPABILITY;
        try {
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = token(IFluidHandler.class);
            Capabilities.GAS_HANDLER_CAPABILITY = token(IGasHandler.class);

            ResourceTypeRegistry types = new ResourceTypeRegistry();
            BuiltinResources.registerAll(types);
            HatchRegistry hatches = new HatchRegistry();
            BuiltinHatches.registerAll(hatches);
            CompatPluginManager plugins = new CompatPluginManager("mekanism"::equals).registerDefaults();
            plugins.load(types, hatches);
            assertTrue(plugins.failures().toString(), plugins.failures().isEmpty());

            for (HatchTier tier : MMCEUConfig.HatchConfig.FLUID_TIERS) {
                assertNull(hatches.getById("gas_input_" + tier.getName()));
                assertNull(hatches.getById("gas_output_" + tier.getName()));
                for (String dir : new String[] {"input", "output"}) {
                    HatchSpec spec = hatches.getById("fluid_" + dir + "_" + tier.getName());
                    assertNotNull(spec);
                    assertTrue(spec.resources().contains(BuiltinResources.FLUID));
                    assertTrue(spec.resources().contains(MekanismCompatPlugin.GAS));
                    assertTrue(spec.tooltips().stream().anyMatch(t -> "tooltip.fluidhatch.tank.mek".equals(t.key)));
                }
            }

            TileHatchStatic input = new TileHatchStatic(hatches.getById("fluid_input_normal"));
            IFluidHandler fluidPipe = input.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
            IGasHandler gasPipe = input.getCapability(Capabilities.GAS_HANDLER_CAPABILITY, null);
            FlatFluidStorage fluidInternal = input.findStorageHandler(FlatFluidStorage.class);
            FlatGasStorage gasInternal = input.findStorageHandler(FlatGasStorage.class);
            assertSame(fluidInternal, input.manualTank());

            assertEquals(500, fluidPipe.fill(new FluidStack(WATER, 500), true));
            assertEquals(500, fluidPipe.drain(500, false).amount);
            assertFalse(gasPipe.canReceiveGas(EnumFacing.NORTH, testGas));
            assertEquals(0, gasPipe.receiveGas(EnumFacing.NORTH, new GasStack(testGas, 100), true));
            TransactionLog gasTx = new TransactionLog();
            assertFalse(MekanismCompatPlugin.GAS.reserveOutput(
                    new GasRequirementStack(testGas, 100), 1, Collections.singletonList(gasInternal), gasTx));
            assertEquals(0, gasInternal.amount());

            assertEquals(500, input.manualTank().drain(500, true).amount);
            assertTrue(gasPipe.canReceiveGas(EnumFacing.NORTH, testGas));
            assertEquals(300, gasPipe.receiveGas(EnumFacing.NORTH, new GasStack(testGas, 300), true));
            assertTrue(gasPipe.canDrawGas(EnumFacing.NORTH, testGas));
            assertEquals(100, gasPipe.drawGas(EnumFacing.NORTH, 100, false).amount);

            assertEquals(0, fluidPipe.fill(new FluidStack(WATER, 100), true));
            assertEquals(0, input.manualTank().fill(new FluidStack(WATER, 100), true));
            assertFalse(fluidPipe.getTankProperties()[0].canFill());
            TransactionLog fluidTx = new TransactionLog();
            assertFalse(BuiltinResources.FLUID.reserveOutput(
                    new FluidRequirementStack(WATER, null, 100), 1, Collections.singletonList(fluidInternal), fluidTx));
            assertTrue(fluidInternal.isEmpty());

            HatchContainer container = new HatchContainer(input, new InventoryPlayer(null));
            Method statusMethod = HatchContainer.class.getDeclaredMethod("status");
            statusMethod.setAccessible(true);
            NBTTagCompound status = (NBTTagCompound) statusMethod.invoke(container);
            assertEquals(testGas.getName(), status.getString("Gas0"));
            assertEquals(300L, status.getLong("Amount0"));
            assertEquals(1000L, status.getLong("Capacity0"));

            TileHatchStatic output = new TileHatchStatic(hatches.getById("fluid_output_vacuum"));
            IFluidHandler outFluidPipe = output.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
            IGasHandler outGasPipe = output.getCapability(Capabilities.GAS_HANDLER_CAPABILITY, null);
            assertEquals(100, outFluidPipe.fill(new FluidStack(WATER, 100), false));
            assertEquals(100, outGasPipe.receiveGas(EnumFacing.NORTH, new GasStack(testGas, 100), false));
            assertEquals(25000, output.findStorageHandler(FlatGasStorage.class).fill(testGas, 25000, true));
            assertTrue(outGasPipe.canDrawGas(EnumFacing.NORTH, testGas));
            assertEquals(25000, outGasPipe.drawGas(EnumFacing.NORTH, 32000, true).amount);
        } finally {
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = oldFluid;
            Capabilities.GAS_HANDLER_CAPABILITY = oldGas;
        }
    }

    private static final class TestOrbItem extends Item implements IBloodOrb {
        private final BloodOrb orb;

        TestOrbItem(BloodOrb orb) {
            this.orb = orb;
        }

        @Override
        public BloodOrb getOrb(ItemStack stack) {
            return orb;
        }
    }

    @Test
    public void magicHatchesUseOriginalDefaultCapacitiesAndDynamicBloodOrbLimit() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = new HatchRegistry();
        for (com.shiver.mmceu.compat.ICompatPlugin plugin : Arrays.asList(
                new ThaumcraftPlugin(),
                new BotaniaPlugin(),
                new ThaumicAugmentationPlugin(),
                new AstralSorceryPlugin(),
                new BloodMagicPlugin())) {
            plugin.registerResources(types);
            plugin.registerHatches(hatches);
        }

        TileAspectHatch aspect = new TileAspectHatch(hatches.getById("aspect_input"));
        assertEquals(
                10_000_000L,
                aspect.findStorageHandler(ResourceHandler.Gauge.class).capacity());
        assertEquals(500, aspect.addEssentia(Aspect.FIRE, 500, EnumFacing.UP));

        assertEquals(
                1_000_000L,
                createTile(hatches.getById("mana_input"))
                        .findStorageHandler(MagicBuffer.class)
                        .capacity());
        assertEquals(
                1000L,
                createTile(hatches.getById("impetus_input"))
                        .findStorageHandler(MagicBuffer.class)
                        .capacity());
        assertEquals(
                2000L,
                createTile(hatches.getById("starlight_input_basic"))
                        .findStorageHandler(StarlightResourceType.Handler.class)
                        .capacity());
        assertEquals(
                32000L,
                createTile(hatches.getById("starlight_input_brilliant"))
                        .findStorageHandler(StarlightResourceType.Handler.class)
                        .capacity());
        assertSame(
                CompatResourceTypes.WILL,
                createTile(hatches.getById("will_input"))
                        .behavior(MultiChunkHatchBehavior.class)
                        .buffer()
                        .type);

        TileHatchTickable life = new TileHatchTickable(hatches.getById("life_essence_input"));
        MagicBuffer lifeBuf = life.findStorageHandler(MagicBuffer.class);
        assertEquals(0L, lifeBuf.capacity());
        assertEquals(0L, lifeBuf.fill("", 100, false));

        BloodOrb orb = new BloodOrb("test_orb", 4, 150000, 50);
        ItemStack orbStack = new ItemStack(new TestOrbItem(orb));
        life.behavior(UpgradeBehavior.class).handler().setStackInSlot(0, orbStack);
        assertEquals(15000L, lifeBuf.capacity());
        assertEquals(15000L, lifeBuf.fill("", 20000, false));
        assertEquals(15000L, lifeBuf.stored(""));

        life.behavior(UpgradeBehavior.class).handler().setStackInSlot(0, ItemStack.EMPTY);
        assertEquals(0L, lifeBuf.capacity());
        assertEquals(0L, lifeBuf.space());
        assertEquals(0L, lifeBuf.fill("", 100, false));
        assertEquals(5000L, lifeBuf.drain("", 5000, false));
        assertEquals(10000L, lifeBuf.stored(""));
    }
}
