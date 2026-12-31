package com.shiver.mmceu.machine;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.machine.ControllerFixture.Driver;
import com.shiver.mmceu.machine.ControllerFixture.Hatch;
import com.shiver.mmceu.machine.component.DeltaSyncTracker;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.machine.component.ModifierLedger.Factor;
import com.shiver.mmceu.machine.component.ModifierLedger.Layer;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class TileControllerIntegrationTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static void put(Hatch hatch, int amount) {
        hatch.storage.getItems().setStackInSlot(0, new ItemStack(Blocks.STONE, amount));
    }

    private static void launch(ControllerFixture f, long tick) throws Exception {
        f.scheduler.tick(tick);
        f.scheduler.awaitIdle();
        f.scheduler.tick(tick + 1);
    }

    @Test
    public void oneAndFourSlotMachinesUseTheSameNonTickingTile() throws Exception {
        for (int count : new int[] {1, 4}) {
            try (ControllerFixture f = new ControllerFixture(1, count, 6)) {
                BlockController block = new BlockController(f.definition, f.types, Driver::new);
                Object created = block.createTileEntity(null, block.getDefaultState());
                assertTrue(created instanceof TileController);
                assertFalse(created instanceof ITickable);
                Driver d = new Driver();
                d.automatic = true;
                d.duration = 50;
                TileController tile = f.attach(0, d);
                f.form();
                for (int i = 0; i < count; i++) {
                    launch(f, i * 2 + 1);
                }
                assertEquals(count, d.starts);
                assertEquals(count, tile.slots().size());
                for (int i = 0; i < count; i++) {
                    assertTrue(tile.slots().get(i).timedWait());
                }
                assertEquals(1, f.scheduler.stats().timedWaitCount);
            }
        }
    }

    @Test
    public void factoryDebitsDoNotStarveOtherSlotsAndACompletedSlotCanRestart() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 4, 6)) {
            Driver d = new Driver() {
                @Override
                public ResourceLocation presetRecipe(int slot) {
                    return slot == 0 ? ControllerFixture.RECIPE : null;
                }
            };
            d.automatic = d.cost = true;
            d.duration = 12;
            TileController tile = f.attach(0, d);
            Hatch h = f.hatches[0];
            h.storage.getEnergy().setEnergyLong(600);
            h.storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 400), true);
            f.form();
            assertEquals(ControllerFixture.RECIPE, tile.slots().get(0).presetRecipe());
            assertNull(tile.slots().get(1).presetRecipe());
            for (int tick = 1; tick <= 16; tick++) {
                h.tick = tick;
                f.scheduler.tick(tick);
                f.scheduler.awaitIdle();
                if (tick == 8) {
                    assertEquals(4, d.starts);
                    for (int i = 0; i < 4; i++) {
                        // Commits at ticks 2, 3, 4 and 5 dispatch the next search immediately.
                        // A newly started slot must still wait one tick before its first debit.
                        assertEquals(6 - i, tile.slots().get(i).elapsedTicks());
                    }
                    assertEquals(600 - 18 * 3, h.storage.getEnergy().getEnergyLong());
                    assertEquals(400 - 18 * 2, h.storage.getFluids().getTankDirect(0).amount);
                }
            }
            assertEquals(0, f.scheduler.stats().casConflicts);
            assertEquals(3, d.finishes);
            assertEquals(6, d.starts);
            assertEquals(1, tile.slots().get(0).elapsedTicks());
            assertEquals(0, tile.slots().get(1).elapsedTicks());
            assertEquals(600 - 48 * 3, h.storage.getEnergy().getEnergyLong());
            assertEquals(400 - 48 * 2, h.storage.getFluids().getTankDirect(0).amount);
        }
    }

    @Test
    public void hatchNotificationAfterSchedulerShutdownDoesNotInterruptWorldUnload() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new Driver());
            f.form();
            f.scheduler.tick(1);
            assertEquals(MachineState.SLEEP, tile.state());
            assertTrue(tile.sharedHatchIds().length > 0);

            // Server stopping closes the scheduler before AE2 disconnects grids on world unload.
            f.scheduler.close();
            f.hatches[0].tick = 2;
            f.hatches[0].notifyContentChanged(ResourceMask.CONTROL);
            f.scheduler.notifyTopologyChanged(tile);
            tile.onChunkUnload();
            assertEquals(0, f.index.size());
            assertEquals(0, tile.sharedHatchIds().length);
            assertThrows(IllegalStateException.class, () -> f.scheduler.tick(2));
        }
    }

    @Test
    public void formationWakeCompletionSwapAndBreakUseTheWorldIndex() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            TileController tile = f.attach(0, d);
            f.form();
            f.scheduler.tick(1);
            assertEquals(MachineState.SLEEP, tile.state());
            assertEquals(3, tile.sharedHatchIds().length);
            assertTrue(tile.hatches().mainThreadSnapshotRequired());
            assertEquals(2, tile.hatches().size(tile.hatches().bucket(0, HatchRole.HYBRID, "secondary", 9)));
            assertArrayEquals(new int[] {2}, tile.structure().activeDynamicRepeats());
            Hatch first = f.hatches[0];
            first.tick = 2;
            put(first, 1);
            launch(f, 2);
            assertTrue(first.storage.getItems().getSlotDirect(0).isEmpty());
            assertEquals(MachineState.TIMED_WAIT, tile.state());
            f.scheduler.tick(8);
            assertEquals(1, d.finishes);
            assertEquals(MachineState.SLEEP, tile.state());
            assertEquals(ControllerFixture.RECIPE, tile.slots().get(0).lastRecipe());
            long version = tile.structureVersion();
            int reads = f.reads;
            f.hatches[0] = new Hatch();
            f.validator.onBlockChanged(f, 1, 0, 0);
            assertEquals(reads + 1, f.reads);
            assertTrue(tile.structureVersion() > version);
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            f.scheduler.tick(9);
            int before = d.prepares;
            first.tick = 10;
            put(first, 1);
            f.scheduler.tick(10);
            assertEquals(before, d.prepares);
            put(f.hatches[0], 1);
            launch(f, 11);
            assertEquals(2, d.starts);
            f.broken = true;
            f.validator.onBlockChanged(f, 2, 0, 0);
            assertEquals(MachineState.UNFORMED, tile.state());
            assertEquals(1, tile.structure().diagnostic().totalFaults);
            assertEquals(0, tile.sharedHatchIds().length);
            f.scheduler.tick(20);
            assertEquals(1, d.finishes);
            tile.onChunkUnload();
            assertEquals(0, f.index.size());
        }
    }

    @Test(timeout = 10000)
    public void coalescedSecondWriteStillInvalidatesInFlightProposal() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            d.gate = () -> {
                entered.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            };
            f.attach(0, d);
            f.form();
            f.scheduler.tick(1);
            Hatch hatch = f.hatches[0];
            int[] notifications = {0};
            hatch.subscribe((r, m) -> notifications[0]++);
            hatch.tick = 2;
            put(hatch, 1);
            f.scheduler.tick(2);
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            put(hatch, 2);
            release.countDown();
            assertEquals(1, notifications[0]);
            assertEquals(2, hatch.getRevision());
            f.scheduler.awaitIdle();
            f.scheduler.tick(3);
            assertEquals(1, f.scheduler.stats().casConflicts);
            assertEquals(0, d.starts);
            assertEquals(2, hatch.storage.getItems().getSlotDirect(0).getCount());
            launch(f, 4);
            assertEquals(1, d.starts);
            assertEquals(1, hatch.storage.getItems().getSlotDirect(0).getCount());
        }
    }

    @Test
    public void modifiersRebuildOnlyOnChangeAndDeltaRespectsRateLimit() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new Driver());
            f.factor = new Factor(1, 2, 3, 0.5);
            f.form();
            ModifierLedger ledger = tile.modifiers();
            ledger.set(Layer.UPGRADE, 1, new Factor(1, 0.5, 2, 1));
            ledger.set(Layer.SCRIPT, 2, new Factor(0, 0, 1, 2));
            ModifierLedger.ResolvedModifiers previous = ledger.resolved();
            assertEquals(1, previous.zeroCostInputResourceMask);
            assertEquals(1, previous.input(1), 0);
            assertEquals(6, previous.output(1), 0);
            assertEquals(1, previous.duration, 0);
            ledger.set(Layer.SCRIPT, 2, new Factor(0, 0, 1, 2));
            assertSame(previous, ledger.resolved());
            f.factor = new Factor(1, 0, 1, 1);
            f.validator.onBlockChanged(f, 3, 0, 0);
            assertEquals(3, ledger.resolved().zeroCostInputResourceMask);
            assertEquals(previous.modifierVersion + 1, tile.modifierVersion());
            assertEquals(1, previous.input(1), 0);
            DeltaSyncTracker tracker = tile.sync();
            assertNotNull(tracker.poll(tile, 1, 4, false));
            assertTrue(tile.selectMode(1));
            assertFalse(tile.selectMode(1));
            assertEquals(1, tile.modeVersion());
            assertNull(tracker.poll(tile, 2, 4, false));
            assertEquals(DeltaSyncTracker.ALL, tracker.poll(tile, 2, 4, true).mask);
            assertEquals(DeltaSyncTracker.MODE, tracker.poll(tile, 5, 4, false).mask);
            assertNull(tracker.poll(tile, 100, 4, false));
        }
    }

    @Test
    public void persistenceRestoresRemainingTimeAndGuiProgressWithoutSecondDebit() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            d.duration = 12;
            TileController tile = f.attach(0, d);
            f.form();
            tile.setColor(0x123456);
            tile.selectMode(1);
            tile.modifiers().set(Layer.SCRIPT, 2, new Factor(1, 0, 1, 2));
            put(f.hatches[0], 1);
            launch(f, 1);
            f.scheduler.tick(5);
            ByteBuf buf = Unpooled.buffer();
            try {
                tile.sync().poll(tile, 5, 1, true).write(buf);
                DeltaSyncTracker.Snapshot delta = new DeltaSyncTracker.Snapshot(buf);
                assertEquals(0, buf.readableBytes());
                assertEquals(3, delta.slots[0].elapsed);
                assertEquals(7, delta.slots[0].interpolate(4, true));
                assertEquals(12, delta.slots[0].interpolate(100, true));
                assertEquals(0x123456, delta.color);
                assertEquals(2, delta.zeroCostMask);
                assertEquals(1, delta.mode);
                assertEquals(ControllerFixture.RECIPE, delta.slots[0].recipe);
                assertEquals(MachineState.TIMED_WAIT, delta.state);
            } finally {
                buf.release();
            }
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            tile.detach();
            TileController restored = new TileController(f.definition, EnumFacing.NORTH, f.types, d);
            restored.readFromNBT(saved);
            assertEquals(saved, restored.writeToNBT(new NBTTagCompound()));
            restored.attach(f.scheduler, f.index, f);
            f.form();
            f.scheduler.tick(13);
            assertEquals(0, d.finishes);
            f.scheduler.tick(14);
            assertEquals(1, d.finishes);
            assertEquals(1, d.starts);
        }
    }

    @Test
    public void redstoneAndChunkPauseResumeThenRetryBlockedOutput() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            TileController tile = f.attach(0, d);
            put(f.hatches[0], 1);
            f.form();
            launch(f, 1);
            f.scheduler.tick(4);
            tile.setDisabled(true);
            f.scheduler.tick(44);
            assertEquals(2, tile.slots().get(0).elapsedTicks());
            tile.setDisabled(false);
            f.validator.onChunkUnload(0, 0);
            f.scheduler.tick(64);
            assertEquals(MachineState.PARTIAL_UNLOADED, tile.state());
            assertEquals(0, tile.sharedHatchIds().length);
            f.validator.onChunkLoad(f, 0, 0);
            d.full = true;
            f.scheduler.tick(67);
            assertEquals(MachineState.OUTPUT_BLOCKED, tile.state());
            assertEquals(0, d.finishes);
            d.full = false;
            f.hatches[0].tick = 68;
            f.hatches[0].storage.getEnergy().receiveEnergyLong(1, false);
            f.scheduler.tick(68);
            assertEquals(1, d.finishes);
            assertEquals(MachineState.SLEEP, tile.state());
        }
    }

    @Test
    public void activeRestoreAndHotSwapRebindCostsWithoutReplayingStartup() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            d.duration = 3;
            d.cost = d.recipeEvent = true;
            TileController tile = f.attach(0, d);
            Hatch original = f.hatches[0];
            put(original, 1);
            original.storage.getEnergy().setEnergyLong(9);
            original.storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 6), true);
            f.form();
            launch(f, 1);
            f.scheduler.tick(3);
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            tile.detach();
            TileController restored = new TileController(f.definition, EnumFacing.NORTH, f.types, d);
            restored.readFromNBT(saved);
            restored.attach(f.scheduler, f.index, f);
            f.scheduler.tick(4);
            assertEquals(1, restored.slots().get(0).elapsedTicks());
            f.form();
            f.scheduler.tick(5);
            assertEquals(2, restored.slots().get(0).elapsedTicks());
            Hatch replacement = f.hatches[0] = new Hatch();
            replacement.storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 2), true);
            f.validator.onBlockChanged(f, 1, 0, 0);
            f.scheduler.tick(6);
            assertEquals(BlockingReason.ENERGY_INSUFFICIENT, restored.metrics().reason());
            assertEquals(2, replacement.storage.getFluids().getTankDirect(0).amount);
            replacement.storage.getEnergy().setEnergyLong(3);
            f.scheduler.tick(7);
            assertEquals(3, original.storage.getEnergy().getEnergyLong());
            assertEquals(2, original.storage.getFluids().getTankDirect(0).amount);
            assertEquals(0, replacement.storage.getEnergy().getEnergyLong());
            assertNull(replacement.storage.getFluids().getTankDirect(0));
            assertEquals(1, d.starts);
            assertEquals(1, d.finishes);
            assertEquals(3, d.recipeTicks);
        }
    }

    @Test
    public void activeCostChecksBothInputsAndPreservesForkAndAllTickCallbacks() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            d.cost = d.machineEvent = d.recipeEvent = d.factoryEvent = true;
            d.duration = 2;
            TileController tile = f.attach(0, d);
            Hatch h = f.hatches[0];
            put(h, 1);
            h.storage.getEnergy().setEnergyLong(6);
            f.form();
            launch(f, 1);
            f.scheduler.tick(3);
            assertEquals(6, h.storage.getEnergy().getEnergyLong());
            assertEquals(BlockingReason.MISSING_INPUT, tile.metrics().reason());
            h.storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 4), true);
            FlatFluidStorage fork = h.storage.getFluids().fork();
            f.scheduler.tick(4);
            f.scheduler.tick(5);
            assertEquals(4, fork.getTankDirect(0).amount);
            assertNull(h.storage.getFluids().getTankDirect(0));
            assertEquals(0, h.storage.getEnergy().getEnergyLong());
            assertEquals(5, d.machineTicks);
            assertEquals(2, d.recipeTicks);
            assertEquals(2, d.factoryTicks);
            assertEquals(1, d.finishes);
            assertEquals(MachineState.ACTIVE_TICK, tile.state());
        }
    }

    @Test
    public void releasingBoundAndPendingControllersClearsTheirState() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController bound = f.attach(0, new Driver());
            assertNotNull(bound.structure());
            NBTTagCompound saved = bound.writeToNBT(new NBTTagCompound());

            bound.releaseMachine();
            assertNull(bound.structure());

            TileController pending = new TileController();
            pending.readFromNBT(saved);
            assertTrue(pending.hasPendingNbt());
            pending.releaseMachine();
            assertFalse(pending.hasPendingNbt());
            com.shiver.mmceu.recipe.loader.MachineDefinitionIR ir =
                    new com.shiver.mmceu.recipe.loader.MachineDefinitionIR(
                            "test",
                            f.definition.meta,
                            f.definition.blueprint,
                            f.definition.behavior,
                            f.definition.visual);
            com.shiver.mmceu.core.registry.RegistrySnapshot snap =
                    new com.shiver.mmceu.core.registry.RegistrySnapshotCompiler(
                                    f.types, new com.shiver.mmceu.recipe.adapter.AdapterRegistry(), 1)
                            .compile(new com.shiver.mmceu.recipe.loader.DefinitionIRBundle.Builder()
                                    .add(ir)
                                    .build());
            pending.onRegistryReloaded(snap);
            assertNull(pending.structure());
        }
    }

    @Test
    public void controllerBlockSetsOrdinaryAndCoreCapacityAndRemembersModesByMachine() {
        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            MachineMeta meta = new MachineMeta(
                    new ResourceLocation("mmceu", "other_machine"),
                    "",
                    "Other",
                    0,
                    Arrays.asList("first", "second"),
                    2,
                    Collections.emptyList(),
                    Arrays.asList("A", "B", "C"));
            MachineDefinition second =
                    new MachineDefinition(meta, f.definition.blueprint, f.definition.behavior, f.definition.visual);
            for (boolean factory : new boolean[] {false, true}) {
                TileController tile = new TileController();
                tile.controllerKind(factory);
                tile.bind(f.definition, EnumFacing.NORTH, f.types, new Driver());
                assertEquals(factory ? 2 : 1, tile.slots().size());
                assertTrue(tile.selectMode(1));
                tile.clearBinding();
                tile.bind(second, EnumFacing.NORTH, f.types, new Driver());
                assertEquals(0, tile.mode());
                assertEquals(factory ? 5 : 1, tile.slots().size());
                assertEquals(factory ? "A" : "", tile.slots().get(0).threadName());
                assertEquals("", tile.slots().get(factory ? 3 : 0).threadName());
                NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
                TileController loaded = new TileController();
                loaded.controllerKind(factory);
                loaded.bind(second, EnumFacing.NORTH, f.types, new Driver());
                loaded.readFromNBT(saved);
                assertEquals(0, loaded.mode());
                loaded.clearBinding();
                loaded.bind(f.definition, EnumFacing.NORTH, f.types, new Driver());
                assertEquals(1, loaded.mode());
            }
        }
    }

    @Test
    public void loadingTwoRunningSlotsClearsOnlyTheMissingRecipe() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            Driver driver = new Driver();
            driver.automatic = true;
            driver.duration = 50;
            TileController tile = f.attach(0, driver);
            f.form();
            launch(f, 1);
            launch(f, 3);
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            assertTrue(tile.slots().get(0).active());
            assertTrue(tile.slots().get(1).active());
            saved.getTagList("Slots", 10).getCompoundTagAt(0).setString("Recipe", "mmceu:deleted");
            tile.detach();
            Driver filtered = new Driver() {
                @Override
                public boolean hasRecipe(ResourceLocation id) {
                    return ControllerFixture.RECIPE.equals(id);
                }
            };
            TileController loaded = new TileController(f.definition, EnumFacing.NORTH, f.types, filtered);
            loaded.readFromNBT(saved);
            assertFalse(loaded.slots().get(0).active());
            assertTrue(loaded.slots().get(1).active());
            assertEquals(ControllerFixture.RECIPE, loaded.slots().get(1).recipeId());
            assertFalse(loaded.writeToNBT(new NBTTagCompound())
                    .getTagList("Slots", 10)
                    .getCompoundTagAt(0)
                    .hasKey("Recipe"));
        }
    }

    @Test
    public void unboundControllerSyncsOwnerAndActualBlockKindBeforePicking() {
        TileController server = new TileController();
        server.controllerKind(true);
        java.util.UUID id = java.util.UUID.randomUUID();
        server.setOwner(id, "owner");
        TileController client = new TileController();
        client.handleUpdateTag(server.getUpdateTag());
        assertTrue(client.isFactoryMachine());
        assertEquals(id, client.ownerUuid());
        assertEquals("owner", client.ownerName());
        client.handleUpdateTag(new TileController().getUpdateTag());
        assertFalse(client.isFactoryMachine());
        assertNull(client.ownerUuid());
    }
}
