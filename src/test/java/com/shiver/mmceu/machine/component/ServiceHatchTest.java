package com.shiver.mmceu.machine.component;

import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonList;
import static org.junit.Assert.*;

import com.mojang.authlib.GameProfile;
import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.BlockServiceHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.MaintenanceBehavior;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.items.IItemHandler;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class ServiceHatchTest {
    private static final HatchRegistry HATCHES = new HatchRegistry();
    private MMCEUConfig previous;

    @BeforeClass
    public static void register() {
        Bootstrap.register();
        BuiltinHatches.registerAll(HATCHES);
    }

    @Before
    public void configure() {
        previous = MMCEUConfig.current;
        MMCEUConfig.current = new MMCEUConfig(new Configuration());
        MMCEUConfig.current.maintenance.baseDamagePerRecipe = .25;
        MMCEUConfig.current.maintenance.maintenanceItems = new String[] {"minecraft:iron_ingot@0:2"};
        MMCEUConfig.current.maintenance.autoRepairDelayTicks = 3;
        MMCEUConfig.current.muffler.byproductItem = "minecraft:coal";
        MMCEUConfig.current.muffler.smallByproductChance = 1;
    }

    @After
    public void restore() {
        MMCEUConfig.current = previous;
    }

    private static MachineBehaviorSpec rules(boolean maintenance, boolean muffler) {
        return new MachineBehaviorSpec(
                true,
                2,
                2,
                MachineBehaviorSpec.FailurePolicy.STILL,
                emptyList(),
                false,
                false,
                emptyMap(),
                emptyMap(),
                maintenance,
                muffler);
    }

    private static BlockHatch block(String name) {
        return BlockServiceHatch.create(HATCHES.getById("mmceu:" + name));
    }

    private static TileHatch tile(String name) {
        BlockHatch block = block(name);
        return block.createTileEntity(null, block.getDefaultState());
    }

    private static void bind(HatchBusIndex index, int x, TileHatch tile) {
        index.bind(x, new FunctionalSlot(x, 0, 0, FunctionalSlotKind.HATCH, 0, null, null, null), tile, null);
        index.freeze();
    }

    @Test
    public void maintenanceAndMufflerChecksAreIndependentAndOptIn() {
        var types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        var bus = new HatchBusIndex(types, () -> {}, null);
        assertNull(bus.failure(rules(false, false)));
        assertEquals("error.mmceu.maintenance.no_hatch", bus.failure(rules(true, false)));
        assertEquals("error.mmceu.muffler.no_hatch", bus.failure(rules(false, true)));
        var manual = tile("maintenance_hatch");
        var exhaust = tile("muffler_hatch_small");
        bind(bus, 1, manual);
        bind(bus, 2, exhaust);
        assertNull(bus.failure(rules(true, true)));
        bind(bus, 4, manual);
        bind(bus, 5, exhaust);
        assertNull(bus.failure(rules(true, true)));
        bus.completed(rules(false, false), 4);
        assertEquals(0, manual.behavior(MaintenanceBehavior.class).damage(), 0);
        assertTrue(exhaust.guiItemHandler().getStackInSlot(0).isEmpty());
        bus.completed(rules(true, true), 4);
        assertEquals("error.mmceu.maintenance.needs_repair", bus.failure(rules(true, true)));
        assertNull(bus.missingHatch(rules(true, true)));
        assertEquals(1, exhaust.guiItemHandler().getStackInSlot(0).getCount());
        assertNull(bus.failure(rules(false, true)));
        bind(bus, 3, tile("auto_maintenance_hatch"));
        assertEquals("error.mmceu.maintenance.too_many", bus.failure(rules(true, true)));
        assertNull(bus.failure(rules(false, false)));
    }

    @Test
    public void sixFacesAndFaultBitSurviveRotationAndMetadataRoundTrip() {
        for (String name : new String[] {
            "maintenance_hatch",
            "auto_maintenance_hatch",
            "muffler_hatch_small",
            "muffler_hatch_medium",
            "muffler_hatch_large",
            "muffler_hatch_huge"
        }) {
            BlockHatch block = block(name);
            assertEquals(12, block.getBlockState().getValidStates().size());
            assertEquals(EnumFacing.NORTH, block.getStateFromMeta(7).getValue(BlockDirectional.FACING));
            for (EnumFacing face : EnumFacing.values()) {
                IBlockState placed = block.getStateForPlacement(null, BlockPos.ORIGIN, face, 0, 0, 0, 0, null);
                assertEquals(face, placed.getValue(BlockDirectional.FACING));
                assertEquals(face.getIndex(), block.getMetaFromState(placed));
                IBlockState fault = block.getStateFromMeta(8 | face.getIndex());
                assertEquals(8 | face.getIndex(), block.getMetaFromState(fault));
                assertEquals(
                        8 | Rotation.CLOCKWISE_90.rotate(face).getIndex(),
                        block.getMetaFromState(block.withRotation(fault, Rotation.CLOCKWISE_90)));
                assertFalse(block.createTileEntity(null, placed).shouldRefresh(null, BlockPos.ORIGIN, placed, fault));
            }
        }
        assertEquals(
                4,
                block("parallel_controller_normal")
                        .getBlockState()
                        .getValidStates()
                        .size());
    }

    private static final class HatchWorld extends World {
        final BlockPos origin = new BlockPos(5, 64, 5);
        IBlockState state;
        IBlockState obstacle = Blocks.AIR.getDefaultState();
        TileHatch placed;
        int reads;
        long tick;
        boolean loaded = true;

        @Override
        public long getTotalWorldTime() {
            return tick;
        }

        void obstacle(IBlockState next) {
            obstacle = next;
            placed.neighborChanged(origin.up());
        }

        int changes, dirty;

        HatchWorld() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
        }

        TileHatch place(String name) {
            BlockHatch block = block(name);
            state = block.getDefaultState().withProperty(BlockDirectional.FACING, EnumFacing.UP);
            var tile = placed = block.createTileEntity(this, state);
            tile.setWorld(this);
            tile.setPos(origin);
            tile.onLoad();
            return tile;
        }

        @Override
        public BlockPos getSpawnPoint() {
            return origin;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return loaded;
        }

        @Override
        public void markChunkDirty(BlockPos pos, TileEntity tile) {
            dirty++;
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            if (origin.equals(pos)) return state;
            assertEquals(origin.up(), pos);
            assertTrue(loaded);
            reads++;
            return obstacle;
        }

        @Override
        public boolean setBlockState(BlockPos pos, IBlockState next, int flags) {
            assertEquals(origin, pos);
            assertSame(state.getBlock(), next.getBlock());
            state = next;
            changes++;
            return true;
        }
    }

    @Test
    public void newMaintenanceHatchesAreReadyBeforeTheFirstTick() {
        for (String name : new String[] {"maintenance_hatch", "auto_maintenance_hatch"}) {
            var world = new HatchWorld();
            var tile = world.place(name);
            assertEquals(name.startsWith("auto_"), tile instanceof TileHatchTickable);
            var maintenance = tile.behavior(MaintenanceBehavior.class);
            assertFalse(world.state.getValue(BlockServiceHatch.NEEDS_MAINTENANCE));
            assertFalse(maintenance.needsMaintenance());
            assertTrue(maintenance.requiredTools().isEmpty());
            if (tile instanceof TileHatchTickable ticking) ticking.update();
            assertEquals(0, world.changes);
            assertEquals(0, maintenance.damage(), 0);
            assertFalse(maintenance.needsMaintenance());
        }
    }

    @Test
    public void autoRepairOnlyMarksTheCountdownStartAndFinishDirty() {
        MMCEUConfig.current.maintenance.autoRepairDelayTicks = 200;
        var world = new HatchWorld();
        var tile = (TileHatchTickable) world.place("auto_maintenance_hatch");
        var hatch = tile.behavior(MaintenanceBehavior.class);
        hatch.completed(4);
        int before = world.dirty;
        tile.update();
        for (int tick = 1; tick < 200; tick++) tile.update();
        assertEquals(before + 1, world.dirty);
        assertTrue(hatch.needsMaintenance());
        tile.update();
        assertFalse(hatch.needsMaintenance());
        assertEquals(before + 2, world.dirty);
    }

    @Test
    public void manualFaultFlagCanStillBeClearedExternallyWithoutPolling() {
        var world = new HatchWorld();
        var tile = world.place("maintenance_hatch");
        var hatch = tile.behavior(MaintenanceBehavior.class);
        hatch.completed(4);
        assertTrue(hatch.needsMaintenance());
        var old = world.state;
        world.state = old.withProperty(BlockServiceHatch.NEEDS_MAINTENANCE, false);
        assertFalse(tile.shouldRefresh(world, world.origin, old, world.state));
        assertFalse(hatch.needsMaintenance());
        assertEquals(1.0, hatch.damage(), 0);
    }

    @Test
    public void onlySavedFaultsRequireMaintenanceWhenTheToolListGrows() {
        var tile = tile("maintenance_hatch");
        var maintenance = tile.behavior(MaintenanceBehavior.class);
        maintenance.completed(4);
        var saved = new NBTTagCompound();
        maintenance.writeToNbt(tile, saved);
        MMCEUConfig.current.maintenance.maintenanceItems =
                new String[] {"minecraft:iron_ingot@0:2", "minecraft:diamond"};
        assertEquals(1, maintenance.requiredTools().size());
        maintenance.readFromNbt(tile, saved);
        assertEquals(1, maintenance.requiredTools().size());
        assertEquals(1, maintenance.damage(), 0);
        maintenance.readFromNbt(tile, new NBTTagCompound());
        assertFalse(maintenance.needsMaintenance());
    }

    @Test
    public void maintenancePersistsDamageAndResumesAutoRepairCountdown() {
        HatchWorld world = new HatchWorld();
        var auto = (TileHatchTickable) world.place("auto_maintenance_hatch");
        var maintenance = auto.behavior(MaintenanceBehavior.class);
        assertFalse(maintenance.needsMaintenance());
        maintenance.completed(0);
        assertEquals(0, maintenance.damage(), 0);
        maintenance.completed(4);
        assertEquals(1, maintenance.damage(), 0);
        assertTrue(world.state.getValue(BlockServiceHatch.NEEDS_MAINTENANCE));
        assertEquals(1, maintenance.requiredTools().size());
        auto.update(); // Damage before the first tick still requires the full delay.
        assertTrue(maintenance.needsMaintenance());
        auto.update();
        var restored = (TileHatchTickable) tile("auto_maintenance_hatch");
        restored.readFromNBT(auto.writeToNBT(new NBTTagCompound()));
        restored.setWorld(world);
        restored.onLoad();
        var repair = restored.behavior(MaintenanceBehavior.class);
        restored.update();
        assertTrue(repair.needsMaintenance());
        restored.update();
        assertFalse(repair.needsMaintenance());
        assertEquals(0, repair.damage(), 0);
        assertFalse(world.state.getValue(BlockServiceHatch.NEEDS_MAINTENANCE));
        assertEquals(2, world.changes);
    }

    @Test
    public void exhaustUsesClickedFaceAndOnlyUpdatesWhenObstructionChanges() {
        HatchWorld world = new HatchWorld();
        var tile = world.place("muffler_hatch_small");
        var exhaust = tile.behavior(MufflerBehavior.class);
        assertNull(exhaust.failure());
        world.obstacle(Blocks.STONE.getDefaultState());
        assertEquals("error.mmceu.muffler.obstructed", exhaust.failure());
        exhaust.running();
        exhaust.running();
        assertTrue(world.state.getValue(BlockServiceHatch.OBSTRUCTED));
        MMCEUConfig.current.muffler.passableBlocks = new String[] {"minecraft:stone"};
        exhaust.running();
        assertNull(exhaust.failure());
        assertFalse(world.state.getValue(BlockServiceHatch.OBSTRUCTED));
        assertEquals(2, world.changes);
        world.loaded = false;
        world.tick += 10;
        assertTrue(exhaust.obstructed());
    }

    @Test
    public void runningExhaustSharesChecksAndRechecksSilentWorldChanges() {
        var world = new HatchWorld();
        var tile = (TileHatchTickable) world.place("muffler_hatch_small");
        var exhaust = tile.behavior(MufflerBehavior.class);
        exhaust.setMachineRunning(true);
        exhaust.setMachineRunning(true);
        for (int tick = 0; tick < 10; tick++) {
            world.tick = tick;
            tile.update();
            assertNull(exhaust.failure());
            assertFalse(exhaust.obstructed());
            tile.neighborChanged(world.origin.east());
        }
        assertEquals(1, world.reads);
        world.obstacle = Blocks.STONE.getDefaultState();
        world.tick++;
        tile.update();
        assertTrue(world.state.getValue(BlockServiceHatch.OBSTRUCTED));
        int checked = world.reads;
        assertNotNull(exhaust.failure());
        assertEquals(checked, world.reads);
        exhaust.setMachineRunning(false);
        world.obstacle(Blocks.AIR.getDefaultState());
        assertFalse(world.state.getValue(BlockServiceHatch.OBSTRUCTED));
        exhaust.setMachineRunning(false);
        for (int i = 0; i < 4; i++) tile.update();
        var saved = new NBTTagCompound();
        exhaust.writeToNbt(tile, saved);
        assertFalse(saved.getBoolean("isRunning"));
    }

    @Test
    public void exhaustCooldownSurvivesSaveAndStopsFourTicksAfterLastRecipeTick() {
        var original = tile("muffler_hatch_small");
        var running = original.behavior(MufflerBehavior.class);
        running.running();
        var state = new NBTTagCompound();
        running.writeToNbt(original, state);
        var restored = (TileHatchTickable) tile("muffler_hatch_small");
        var hatch = restored.behavior(MufflerBehavior.class);
        hatch.readFromNbt(restored, state);
        for (int ticks = 4; ticks >= 0; ticks--) {
            var tag = new NBTTagCompound();
            hatch.writeToNbt(restored, tag);
            assertEquals(ticks, tag.getInteger("runningCooldown"));
            assertEquals(ticks > 0, tag.getBoolean("isRunning"));
            restored.update();
        }
    }

    @Test
    public void bufferSupportsPlayerTransfersAndIsExcludedFromRecipeHandlers() {
        for (int rows = 1; rows <= 4; rows++) {
            int slots = 4 * rows;
            var tile = tile(MufflerBehavior.Size.values()[rows - 1].id());
            var panel = new HatchContainer(tile, new InventoryPlayer(null));
            assertEquals(slots, panel.hatchItemSlots());
            assertEquals(slots + 36, panel.inventorySlots.size());
            for (int i = 0; i < slots; i++) {
                assertEquals(52 + 18 * (i % 4), panel.getSlot(i).xPos);
                assertEquals(35 + 18 * (i / 4), panel.getSlot(i).yPos);
                assertTrue(panel.getSlot(i).isItemValid(new ItemStack(Items.COAL)));
            }
            assertEquals(84 + 18 * (rows - 1), panel.getSlot(slots).yPos);
            assertEquals(142 + 18 * (rows - 1), panel.getSlot(slots + 27).yPos);
            panel.getSlot(slots).putStack(new ItemStack(Items.GOLD_INGOT, 16));
            assertFalse(panel.transferStackInSlot(null, slots).isEmpty());
            assertEquals(16, panel.getSlot(0).getStack().getCount());
            assertFalse(panel.transferStackInSlot(null, 0).isEmpty());
            assertEquals(16, panel.getSlot(slots + 35).getStack().getCount());
            var handlers = new ArrayList<IItemHandler>();
            tile.collectResourceHandlers(BuiltinResources.ITEM, handlers);
            assertTrue(handlers.isEmpty());
        }
        var tile = tile("muffler_hatch_small");
        var exhaust = tile.behavior(MufflerBehavior.class);
        for (int i = 0; i < 4; i++) exhaust.handler().setStackInSlot(i, new ItemStack(Items.COAL, 64));
        assertEquals("error.mmceu.muffler.buffer_full", exhaust.failure());
        MMCEUConfig.current.muffler.blockWhenFull = false;
        assertNull(exhaust.failure());
        MMCEUConfig.current.muffler.blockWhenFull = true;
        exhaust.handler().extractItem(0, 1, false);
        assertNull(exhaust.failure());
        exhaust.completed();
        assertTrue(exhaust.full());
        exhaust.handler().setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 63));
        assertFalse(exhaust.full());
        exhaust.handler().setStackInSlot(0, new ItemStack(Items.IRON_PICKAXE));
        assertTrue(exhaust.full());
        assertEquals("100.0%", exhaust.size.percentage());
    }

    @Test
    public void manualMaintenanceConsumesOnlyMatchingMaterialsInTheRequiredQuantity() {
        var world = new HatchWorld();
        var tile = world.place("maintenance_hatch");
        var repair = tile.behavior(MaintenanceBehavior.class);
        repair.completed(4);
        var player = new EntityPlayer(world, new GameProfile(UUID.randomUUID(), "tester")) {
            @Override
            public boolean isSpectator() {
                return false;
            }

            @Override
            public boolean isCreative() {
                return capabilities.isCreativeMode;
            }
        };
        var wrong = new ItemStack(Items.GOLD_INGOT, 2);
        player.inventory.setInventorySlotContents(0, wrong);
        assertFalse(repair.repair(player));
        assertEquals(2, wrong.getCount());
        var right = new ItemStack(Items.IRON_INGOT, 1);
        player.inventory.setInventorySlotContents(26, right);
        assertFalse(repair.repair(player));
        assertTrue(repair.needsMaintenance());
        right.grow(2);
        assertTrue(repair.repair(player));
        assertEquals(1, right.getCount());
        assertFalse(repair.needsMaintenance());
        assertFalse(world.state.getValue(BlockServiceHatch.NEEDS_MAINTENANCE));
        assertFalse(repair.repair(player));

        net.minecraftforge.oredict.OreDictionary.registerOre("mmceuRepairGold", new ItemStack(Items.GOLD_INGOT));
        MMCEUConfig.current.maintenance.maintenanceItems = new String[] {
            "ore:mmceuRepairGold:0", "minecraft:iron_pickaxe:2", "minecraft:diamond", "#ignored", "missing:invalid"
        };
        repair.completed(4);
        assertEquals(3, repair.requiredTools().size());
        var worn = new ItemStack(Items.IRON_PICKAXE);
        worn.setItemDamage(worn.getMaxDamage() - 1);
        var second = new ItemStack(Items.IRON_PICKAXE);
        second.setItemDamage(5);
        player.inventory.setInventorySlotContents(1, worn);
        player.inventory.setInventorySlotContents(30, second);
        assertTrue(repair.repair(player));
        assertEquals(7, second.getItemDamage());
        assertEquals(worn.getMaxDamage() - 1, worn.getItemDamage());
        assertEquals(2, wrong.getCount());
        assertEquals(0, repair.damage(), 0);
        assertEquals(1, repair.requiredTools().size());
        assertTrue(world.state.getValue(BlockServiceHatch.NEEDS_MAINTENANCE));
        player.inventory.setInventorySlotContents(40, new ItemStack(Items.DIAMOND));
        assertTrue(repair.repair(player));
        assertTrue(player.inventory.getStackInSlot(40).isEmpty());
        assertFalse(repair.needsMaintenance());
    }

    @Test
    public void blockedOutputRetriesDoNotChargeWearOrIssueExtraByproducts() throws Exception {
        try (var fixture = new ControllerFixture(1, 1, 6)) {
            var def = fixture.definition;
            var machine = new MachineDefinition(def.meta, def.blueprint, rules(true, true), def.visual);
            var recipe = new CompiledRecipe.Builder(def.meta.id, ControllerFixture.RECIPE)
                    .duration(2)
                    .parallel(1)
                    .build(fixture.types::ordinalOf);
            var book = new CompiledRecipeBook(fixture.types, def.meta.id, singletonList(recipe));
            var driver = new CompiledRecipeDriver(book) {
                boolean blocked = true;

                @Override
                public boolean finish(TileController tile, ExecutionSlotView slot) {
                    return !blocked && super.finish(tile, slot);
                }
            };
            var controller = new TileController(machine, EnumFacing.NORTH, fixture.types, driver);
            controller.attach(fixture.scheduler, fixture.index, fixture);
            fixture.form();
            var manual = tile("maintenance_hatch");
            var exhaust = tile("muffler_hatch_small");
            MMCEUConfig.current.maintenance.baseDamagePerRecipe = 1;
            bind(controller.hatches(), 4, manual);
            bind(controller.hatches(), 5, exhaust);
            controller.requestSearch();
            for (int tick = 1; tick <= 6; tick++) {
                fixture.scheduler.tick(tick);
                fixture.scheduler.awaitIdle();
            }
            var maintenance = manual.behavior(MaintenanceBehavior.class);
            assertEquals(0, maintenance.damage(), 0);
            assertTrue(exhaust.guiItemHandler().getStackInSlot(0).isEmpty());
            driver.blocked = false;
            controller.requestSearch();
            fixture.scheduler.tick(7);
            fixture.scheduler.awaitIdle();
            assertEquals(1, maintenance.damage(), 0);
            assertEquals(1, exhaust.guiItemHandler().getStackInSlot(0).getCount());
            controller.detach();
        }
    }

    @Test
    public void maintenanceSuspendsAndResumesBothTimedAndEventRecipes() throws Exception {
        for (boolean events : new boolean[] {false, true}) {
            try (var fixture = new ControllerFixture(1, 1, 6)) {
                var def = fixture.definition;
                var machine = new MachineDefinition(def.meta, def.blueprint, rules(true, false), def.visual);
                var recipe = new CompiledRecipe.Builder(def.meta.id, ControllerFixture.RECIPE)
                        .duration(12)
                        .parallel(1)
                        .events(events, false)
                        .maintenanceMultiplier(0)
                        .build(fixture.types::ordinalOf);
                var book = new CompiledRecipeBook(fixture.types, def.meta.id, singletonList(recipe));
                var controller =
                        new TileController(machine, EnumFacing.NORTH, fixture.types, new CompiledRecipeDriver(book));
                controller.attach(fixture.scheduler, fixture.index, fixture);
                fixture.form();
                var manual = tile("maintenance_hatch");
                bind(controller.hatches(), 4, manual);
                var hatch = manual.behavior(MaintenanceBehavior.class);
                controller.requestSearch();
                for (int tick = 1; tick <= 5; tick++) {
                    fixture.scheduler.tick(tick);
                    fixture.scheduler.awaitIdle();
                }
                var slot = controller.slots().get(0);
                assertTrue(slot.active());
                assertEquals(!events, slot.timedWait());
                assertEquals(events ? 1 : 0, fixture.scheduler.stats().activeTickCount);
                long elapsed = slot.elapsedTicks();
                assertTrue(elapsed > 0);
                hatch.completed(4);
                assertTrue(controller.progressPaused());
                long calls = controller.metrics().activeCalls();
                for (int tick = 6; tick <= 24; tick++) fixture.scheduler.tick(tick);
                assertEquals(elapsed, slot.elapsedTicks());
                assertEquals(calls, controller.metrics().activeCalls());
                hatch.repairAll();
                assertFalse(controller.progressPaused());
                long finish = 24 + slot.durationTicks() - elapsed;
                for (int tick = 25; tick < finish; tick++) fixture.scheduler.tick(tick);
                assertEquals(11, slot.elapsedTicks());
                fixture.scheduler.tick(finish);
                assertFalse(slot.active());
                controller.detach();
            }
        }
    }

    @Test
    public void fullExhaustBeforeLaunchParksTimerUntilSpaceIsFreed() throws Exception {
        try (var fixture = new ControllerFixture(1, 1, 6)) {
            var def = fixture.definition;
            var machine = new MachineDefinition(def.meta, def.blueprint, rules(false, true), def.visual);
            var recipe = new CompiledRecipe.Builder(def.meta.id, ControllerFixture.RECIPE)
                    .duration(8)
                    .parallel(1)
                    .build(fixture.types::ordinalOf);
            var book = new CompiledRecipeBook(fixture.types, def.meta.id, singletonList(recipe));
            var controller =
                    new TileController(machine, EnumFacing.NORTH, fixture.types, new CompiledRecipeDriver(book));
            controller.attach(fixture.scheduler, fixture.index, fixture);
            fixture.form();
            var tile = tile("muffler_hatch_small");
            var buffer = tile.behavior(MufflerBehavior.class).handler();
            for (int i = 0; i < 4; ++i) buffer.setStackInSlot(i, new ItemStack(Items.COAL, 64));
            bind(controller.hatches(), 4, tile);
            controller.requestSearch();
            for (int tick = 1; tick <= 15; tick++) {
                fixture.scheduler.tick(tick);
                fixture.scheduler.awaitIdle();
            }
            var slot = controller.slots().get(0);
            assertTrue(slot.timedWait());
            assertEquals(0, slot.elapsedTicks());
            buffer.extractItem(0, 1, false);
            assertFalse(controller.progressPaused());
            for (int tick = 16; tick < 23; tick++) fixture.scheduler.tick(tick);
            assertEquals(7, slot.elapsedTicks());
            fixture.scheduler.tick(23);
            assertFalse(slot.active());
            assertTrue(controller.progressPaused());
            assertEquals(64, buffer.getSlotDirect(0).getCount());
            assertEquals(0, controller.metrics().activeCalls());
            controller.detach();
        }
    }

    @Test
    public void factoryPausesTimedWorkAndSettlesEachFinishedSlotOnce() throws Exception {
        try (var fixture = new ControllerFixture(1, 2, 6)) {
            var def = fixture.definition;
            var machine = new MachineDefinition(def.meta, def.blueprint, rules(true, true), def.visual);
            var recipe = new CompiledRecipe.Builder(def.meta.id, ControllerFixture.RECIPE)
                    .duration(8)
                    .parallel(1)
                    .maintenanceMultiplier(2f)
                    .build(fixture.types::ordinalOf);
            var book = new CompiledRecipeBook(fixture.types, def.meta.id, singletonList(recipe));
            var controller =
                    new TileController(machine, EnumFacing.NORTH, fixture.types, new CompiledRecipeDriver(book));
            controller.attach(fixture.scheduler, fixture.index, fixture);
            fixture.form();
            var manual = tile("maintenance_hatch");
            MMCEUConfig.current.maintenance.baseDamagePerRecipe = .5;
            var world = new HatchWorld();
            var exhaust = world.place("muffler_hatch_small");
            bind(controller.hatches(), 4, manual);
            bind(controller.hatches(), 5, exhaust);
            controller.requestSearch();
            for (int tick = 1; tick <= 5; tick++) {
                fixture.scheduler.tick(tick);
                fixture.scheduler.awaitIdle();
            }
            var slots = controller.slots();
            assertTrue(slots.get(0).active());
            assertTrue(slots.get(1).active());
            assertTrue(slots.get(0).timedWait());
            assertTrue(slots.get(1).timedWait());
            long elapsed = slots.get(0).elapsedTicks();
            world.obstacle(Blocks.STONE.getDefaultState());
            for (int tick = 6; tick <= 16; tick++) fixture.scheduler.tick(tick);
            assertEquals(elapsed, slots.get(0).elapsedTicks());
            assertEquals("error.mmceu.muffler.obstructed", controller.hatchFailure());
            world.obstacle(Blocks.AIR.getDefaultState());
            for (int tick = 17; tick <= 24; tick++) {
                fixture.scheduler.tick(tick);
                fixture.scheduler.awaitIdle();
            }
            var service = manual.behavior(MaintenanceBehavior.class);
            assertEquals(1, service.damage(), 0);
            assertEquals(1, exhaust.guiItemHandler().getStackInSlot(0).getCount());
            service.repairAll();
            // The two factory threads can start on different ticks.
            for (int tick = 25; tick <= 33 && !service.needsMaintenance(); tick++) {
                fixture.scheduler.tick(tick);
                fixture.scheduler.awaitIdle();
            }
            assertTrue(service.needsMaintenance());
            assertEquals(2, exhaust.guiItemHandler().getStackInSlot(0).getCount());
            assertEquals(0, fixture.scheduler.searchErrors());
            controller.detach();
        }
    }
}
