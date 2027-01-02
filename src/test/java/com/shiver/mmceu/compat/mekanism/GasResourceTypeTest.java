package com.shiver.mmceu.compat.mekanism;

import static java.util.Collections.singletonList;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class GasResourceTypeTest {
    private static final GasResourceType TYPE = MekanismCompatPlugin.GAS;
    private static Gas a, b;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        a = GasRegistry.register(new Gas("mmceu_test_a", 0x112233));
        b = GasRegistry.register(new Gas("mmceu_test_b", 0x445566));
    }

    @Test
    public void oneGasOneSlotAndSnapshotIsolation() {
        FlatGasStorage storage = new FlatGasStorage(2, 100, true);
        assertEquals(200, storage.capacity());
        assertEquals(0, storage.amount());
        AtomicInteger changes = new AtomicInteger();
        storage.setChangeListener(changes::incrementAndGet);
        GasStack offer = new GasStack(a, 200);
        assertEquals(100, storage.receiveGas(null, offer, false));
        assertEquals(0, storage.getRevision());
        assertEquals(100, storage.receiveGas(null, offer, true));
        offer.amount = 0;
        storage.getTank(0).amount = 1;
        storage.getTankInfo()[0].getGas().amount = 2;
        assertEquals(0, storage.fill(a, 1, true));
        assertEquals(100, storage.stored(a));
        assertEquals(100, storage.fill(b, 200, true));
        assertEquals(100, storage.drawGas(null, 110, false).amount);
        assertEquals(2, changes.get());
        assertEquals(2, storage.getRevision());
        storage.drawGas(null, 100, true);
        assertEquals(0, storage.fill(b, 1, true));
        assertNull(storage.getTank(0));
        assertSame(b, storage.getTank(1).getGas());
        assertEquals(3, changes.get());
        storage.setChangeListener(null);
        storage.fill(a, 20, true);
        assertEquals(3, changes.get());
    }

    @Test
    public void distinctSourcesLongBalancesAndResidualDeductions() {
        FlatGasStorage first = new FlatGasStorage(3, Integer.MAX_VALUE);
        FlatGasStorage second = new FlatGasStorage(1, 20);
        long total = 2L * Integer.MAX_VALUE;
        assertEquals(total, first.fill(a, total, true));
        second.fill(a, 20, true);
        GasLedger ledger = TYPE.createLedgerView();
        TYPE.accumulateIntoLedger(first, ledger);
        TYPE.accumulateIntoLedger(first, ledger);
        TYPE.accumulateIntoLedger(second, ledger);
        assertEquals(total + 20, ledger.available(a));
        GasRequirementStack cost = new GasRequirementStack(a, Integer.MAX_VALUE);
        assertEquals(2, TYPE.computeMaxInputParallel(cost, 9, ledger));
        assertEquals(9, TYPE.computeMaxInputParallel(new GasRequirementStack(b, 0), 9, ledger));
        GasLedger copy = TYPE.createLedgerView();
        ledger.copyResidualsTo(copy);
        assertTrue(copy.tryDeduct(cost, 2));
        assertFalse(copy.tryDeduct(cost, 1));
        assertFalse(copy.tryDeduct(new GasRequirementStack(a, Long.MAX_VALUE), 2));
        assertEquals(20, copy.available(a));
        assertEquals(total + 20, ledger.available(a));
        TransactionLog tx = new TransactionLog();
        assertTrue(TYPE.reserveInput(cost, 2, Arrays.asList(first, first, second), tx));
        assertEquals(total, first.stored(a));
        tx.commit();
        assertEquals(0, first.stored(a));
        assertEquals(20, second.stored(a));
    }

    @Test
    public void competingProductsAndUncommittedOutputs() {
        FlatGasStorage tank = new FlatGasStorage(1, 100);
        GasRequirementStack x = new GasRequirementStack(a, 30), y = new GasRequirementStack(b, 20);
        List<FlatGasStorage> shared = Arrays.asList(tank, tank);
        assertEquals(3, TYPE.computeMaxOutputParallel(x, 99, shared));
        assertEquals(1, TYPE.computeMaxOutputParallel(Arrays.asList(x, x), 99, shared));
        assertEquals(0, TYPE.computeMaxOutputParallel(Arrays.asList(x, y), 99, shared));
        assertEquals(0, tank.getRevision());
        TransactionLog tx = new TransactionLog();
        assertTrue(TYPE.reserveOutput(x, 2, shared, tx));
        assertFalse(TYPE.reserveInput(x, 1, shared, tx));
        assertTrue(tx.isEmpty());
        assertEquals(0, tank.stored(a));
        tx.clear();
        assertTrue(TYPE.reserveOutput(x, 2, shared, tx));
        assertTrue(TYPE.reserveOutput(x, 1, shared, tx));
        tx.commit();
        assertEquals(90, tank.stored(a));
        assertEquals(1, tank.getRevision());
        tx.clear();
        assertTrue(TYPE.reserveInput(x, 2, shared, tx));
        assertFalse(TYPE.reserveInput(x, 2, shared, tx));
        assertEquals(90, tank.stored(a));
    }

    @Test
    public void commitFailureRestoresTanksInReverseOrder() {
        FlatGasStorage first = new FlatGasStorage(2, 50), second = new FlatGasStorage(2, 50);
        first.fill(a, 80, true);
        StringBuilder events = new StringBuilder();
        first.setChangeListener(() -> events.append('A'));
        second.setChangeListener(() -> events.append('B'));
        TransactionLog tx = new TransactionLog();
        assertTrue(TYPE.reserveInput(new GasRequirementStack(a, 60), 1, singletonList(first), tx));
        assertTrue(TYPE.reserveOutput(new GasRequirementStack(b, 75), 1, singletonList(second), tx));
        tx.record(new TransactionLog.Action() {
            @Override
            public void commit() {
                throw new IllegalStateException("abort");
            }

            @Override
            public void rollback() {
                events.append('X');
            }
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals("ABXBA", events.toString());
        assertEquals(50, first.getTank(0).amount);
        assertEquals(30, first.getTank(1).amount);
        assertEquals(0, second.stored(b));
    }

    @Test
    public void externalWritesSurviveFailedValidationAndListenerFailureIsReversible() {
        FlatGasStorage tank = new FlatGasStorage(1, 100);
        TransactionLog tx = new TransactionLog();
        GasRequirementStack stack = new GasRequirementStack(a, 25);
        assertTrue(TYPE.reserveOutput(stack, 2, singletonList(tank), tx));
        tank.fill(b, 50, true);
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(50, tank.stored(b));
        tx.clear();
        tank.setChangeListener(() -> {
            throw new IllegalStateException("listener");
        });
        assertTrue(TYPE.reserveInput(new GasRequirementStack(b, 50), 1, singletonList(tank), tx));
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(50, tank.stored(b));
    }

    @Test
    public void roundTripsAndRejectsInvalidGas() {
        GasRequirementStack stack = new GasRequirementStack(a, Long.MAX_VALUE);
        ByteBuf buf = Unpooled.buffer();
        try {
            TYPE.writeStack(buf, stack);
            GasRequirementStack result = TYPE.readStack(buf);
            assertSame(a, result.gas());
            assertEquals(Long.MAX_VALUE, result.amount());
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new GasRequirementStack(a, -1));
    }

    @Test
    public void allTiersArePassiveAndRestoreStorage() {
        MekanismCompatPlugin plugin = new MekanismCompatPlugin();
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        com.shiver.mmceu.hatch.resource.BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        com.shiver.mmceu.hatch.builtin.BuiltinHatches.registerAll(hatches);
        plugin.registerResources(types);
        plugin.registerHatches(hatches);
        assertSame(TYPE, types.getById(new ResourceLocation("mmceu:gas")));
        assertEquals(89, hatches.size());
        for (HatchTier tier : com.shiver.mmceu.core.config.MMCEUConfig.HatchConfig.FLUID_TIERS) {
            assertNull(hatches.getById("mmceu:gas_input_" + tier.getName()));
            assertNull(hatches.getById("mmceu:gas_output_" + tier.getName()));
            for (String prefix : new String[] {"fluid_input_", "fluid_output_"}) {
                HatchSpec spec = hatches.getById("mmceu:" + prefix + tier.getName());
                assertNotNull(spec);
                assertTrue(spec.role() == HatchRole.INPUT || spec.role() == HatchRole.OUTPUT);
                assertFalse(spec.requiresTick());
                assertTrue(spec.resources().contains(com.shiver.mmceu.hatch.resource.BuiltinResources.FLUID));
                assertTrue(spec.resources().contains(TYPE));
                TileHatchStatic tile = new TileHatchStatic(spec);
                List<FlatGasStorage> stores = new ArrayList<>();
                tile.collectResourceHandlers(TYPE, stores);
                assertEquals(1, stores.size());
                stores.get(0).fill(a, 90, true);
                assertEquals(1, tile.getRevision());
                TileHatchStatic restored = new TileHatchStatic(spec);
                restored.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
                restored.collectResourceHandlers(TYPE, stores);
                assertEquals(90, stores.get(1).stored(a));
                assertNotSame(stores.get(0), stores.get(1));
            }
        }
    }

    @Test
    public void unknownGasAndBadSlotsAreSkippedAndDrawSearchesAllTanks() {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList entries = new NBTTagList();
        tag.setTag("Gases", entries);
        for (int slot : new int[] {-1, 5, 0, 0, 2, 3, 1}) {
            NBTTagCompound entry = new NBTTagCompound();
            new GasStack(slot == 1 ? b : a, slot == 3 ? 0 : slot == 0 ? 1000 : 40).write(entry);
            if (slot == 2) {
                for (String key : new ArrayList<>(entry.getKeySet())) {
                    if (entry.hasKey(key, 8)) {
                        entry.setString(key, "missing_gas_mod");
                    }
                }
            }
            entry.setInteger("Tank", slot);
            entries.appendTag(entry);
        }
        FlatGasStorage storage = new FlatGasStorage(4, 100);
        storage.readFromNbt(tag);
        assertEquals(100, storage.stored(a));
        assertEquals(40, storage.stored(b));
        assertTrue(storage.canDrawGas(null, b));
        assertTrue(storage.canDrawGas(null, null));
        assertNull(storage.getTank(2));
        assertNull(storage.getTank(3));
        storage.drain(b, 40, true);
        assertFalse(storage.canDrawGas(null, b));
    }

    @Test
    public void sharedGasLedgerComposesAcrossIsolatedScopesAndIndexesByPresentKeys() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        com.shiver.mmceu.hatch.resource.BuiltinResources.registerAll(types);
        types.register(TYPE);
        FlatGasStorage shared = new FlatGasStorage(2, 1000);
        shared.fill(a, 500, true);
        FlatGasStorage local1 = new FlatGasStorage(1, 1000);
        local1.fill(b, 100, true);
        FlatGasStorage local2 = new FlatGasStorage(1, 1000);
        local2.fill(a, 200, true);
        GasLedger sharedLedger = TYPE.createLedgerView();
        TYPE.accumulateIntoLedger(shared, sharedLedger);
        GasLedger localLedger = TYPE.createLedgerView();
        TYPE.accumulateIntoLedger(local2, localLedger);
        localLedger.shareInputs(sharedLedger);
        assertSame(sharedLedger, localLedger.sharedInputs());
        assertEquals(700, localLedger.available(a));
        assertEquals(1, localLedger.localKeyCount());
        assertSame(a, localLedger.localKey(0));
        GasLedger scratch = TYPE.createLedgerView();
        localLedger.copyResidualsTo(scratch);
        assertTrue(scratch.tryDeduct(new GasRequirementStack(a, 600), 1));
        assertEquals(100, scratch.available(a));
        assertEquals(500, sharedLedger.available(a));

        com.shiver.mmceu.recipe.RecipeInventory inv = new com.shiver.mmceu.recipe.RecipeInventory.Builder(types)
                .add(TYPE, HatchRole.INPUT, "", 0, shared)
                .add(TYPE, HatchRole.INPUT, "", 1, local1)
                .add(TYPE, HatchRole.INPUT, "", 2, local2)
                .build();

        ResourceLocation machine = new ResourceLocation("mmceu:gas_test");
        var recipeA = new com.shiver.mmceu.api.recipe.CompiledRecipe.Builder(
                        machine, new ResourceLocation("mmceu:need_a"))
                .add(new com.shiver.mmceu.api.recipe.RecipeRequirement<>(
                        TYPE, HatchRole.INPUT, new GasRequirementStack(a, 600)))
                .build(types::ordinalOf);
        var recipeB = new com.shiver.mmceu.api.recipe.CompiledRecipe.Builder(
                        machine, new ResourceLocation("mmceu:need_b"))
                .add(new com.shiver.mmceu.api.recipe.RecipeRequirement<>(
                        TYPE, HatchRole.INPUT, new GasRequirementStack(b, 50)))
                .build(types::ordinalOf);
        var book = new com.shiver.mmceu.recipe.CompiledRecipeBook(types, machine, Arrays.asList(recipeA, recipeB));
        var modifiers = new com.shiver.mmceu.machine.component.ModifierLedger(types.size(), () -> {});
        var q = new com.shiver.mmceu.recipe.RecipeQuery(
                inv, 0, 0, modifiers.resolved(), 10, false, com.shiver.mmceu.api.recipe.ConditionContext.EMPTY);
        var match = book.find(q, null);
        assertNotNull(match);
        assertEquals(new ResourceLocation("mmceu:need_a"), match.recipe.id);
        assertEquals(2, match.group);
        assertTrue(match.execution().start());
        assertEquals(0, local2.stored(a));
        assertEquals(100, shared.stored(a));
    }
}
