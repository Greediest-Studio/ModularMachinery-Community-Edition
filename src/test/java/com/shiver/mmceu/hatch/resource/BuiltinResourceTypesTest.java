package com.shiver.mmceu.hatch.resource;

import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static net.minecraftforge.fluids.FluidRegistry.LAVA;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.energy.EnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.BeforeClass;
import org.junit.Test;

public class BuiltinResourceTypesTest {
    private final TransactionLog tx = new TransactionLog();

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
        OreDictionary.registerOre("mmceuTestDyes", new ItemStack(Items.DYE, 1, OreDictionary.WILDCARD_VALUE));
        OreDictionary.registerOre("mmceuTestDyes", new ItemStack(Items.DYE, 1, 1));
    }

    private static NBTTagCompound tag(int grade) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("grade", grade);
        return tag;
    }

    @Test
    public void exactTagWildcardAndOverlappingOresShareResiduals() {
        FlatItemStorage items = new FlatItemStorage(3);
        ItemStack tagged = new ItemStack(Items.DYE, 6, 1);
        tagged.setTagCompound(tag(1));
        items.setStackInSlot(0, tagged);
        items.setStackInSlot(1, new ItemStack(Items.DYE, 3, 1));
        items.setStackInSlot(2, new ItemStack(Items.DYE, 2, 4));
        ItemRequirementStack exact = new ItemRequirementStack(Items.DYE, 1, tag(1), 3);
        ItemRequirementStack wildcard = new ItemRequirementStack(Items.DYE, OreDictionary.WILDCARD_VALUE, 1);
        ItemRequirementStack ore = new ItemRequirementStack("mmceuTestDyes", 1);
        List<Integer> index = new ArrayList<>();
        ITEM.collectIndexKeys(ore, index::add);
        assertTrue(index.contains(FlatItemStorage.key(Items.DYE, OreDictionary.WILDCARD_VALUE)));
        ItemLedger ledger = ITEM.createLedgerView();
        ITEM.accumulateIntoLedger(items, ledger);
        ITEM.accumulateIntoLedger(items, ledger);
        assertEquals(2, ITEM.computeMaxInputParallel(exact, 50, ledger));
        assertEquals(0, ledger.available(new ItemRequirementStack(Items.DYE, 1, tag(2), 1)));
        assertEquals(9, ledger.available(FlatItemStorage.key(Items.DYE, 1)));
        assertEquals(11, ledger.available(ore));
        ItemLedger scratch = ITEM.createLedgerView();
        ledger.copyResidualsTo(scratch);
        assertTrue(scratch.tryDeduct(exact, 2));
        assertFalse(scratch.tryDeduct(ore, 6));
        assertEquals(5, scratch.available(wildcard));
        assertTrue(scratch.tryDeduct(ore, 3));
        assertTrue(scratch.tryDeduct(wildcard, 2));
        assertTrue(scratch.isEmpty());
        assertEquals(11, ledger.available(ore));
        ledger.copyResidualsTo(scratch);
        assertEquals(11, scratch.available(ore));
        assertTrue(ITEM.reserveInput(ore, 10, singletonList(items), tx));
        assertEquals(9, items.countItemMeta(Items.DYE, 1));
        ITEM.commit(tx);
        assertEquals(0, items.countItemMeta(Items.DYE, 1));
        assertEquals(1, items.countItemMeta(Items.DYE, 4));
    }

    @Test
    public void itemOutputsCompeteForOneSlotAndInputsSpanNativeAndForge() {
        FlatItemStorage storage = new FlatItemStorage(1, 512);
        ItemRequirementStack iron = new ItemRequirementStack(Items.IRON_INGOT, 0, 100);
        ItemRequirementStack gold = new ItemRequirementStack(Items.GOLD_INGOT, 0, 1);
        assertEquals(5, ITEM.computeMaxOutputParallel(iron, 10, asList(storage, storage)));
        assertEquals(2, ITEM.computeMaxOutputParallel(asList(iron, iron), 10, singletonList(storage)));
        assertEquals(0, ITEM.computeMaxOutputParallel(asList(iron, gold), 10, singletonList(storage)));
        assertEquals(0, storage.getRevision());
        assertTrue(ITEM.reserveOutput(iron, 5, singletonList(storage), tx));
        assertFalse(ITEM.reserveOutput(gold, 1, singletonList(storage), tx));
        assertTrue(storage.getSlotDirect(0).isEmpty());
        tx.clear();
        ItemStackHandler external = new ItemStackHandler(1);
        assertTrue(ITEM.reserveOutput(
                new ItemRequirementStack(Items.IRON_INGOT, 0, 550), 1, asList(storage, external), tx));
        tx.commit();
        assertEquals(512, storage.getSlotDirect(0).getCount());
        assertEquals(38, external.getStackInSlot(0).getCount());
        tx.clear();
        assertTrue(ITEM.reserveInput(iron, 5, asList(external, storage), tx));
        tx.commit();
        assertEquals(50, storage.getSlotDirect(0).getCount());
        assertTrue(external.getStackInSlot(0).isEmpty());
    }

    @Test
    public void fluidResidualsAndSpaceRespectTagsUniquenessAndSharedHandlers() {
        FlatFluidStorage unique = new FlatFluidStorage(2, 100, true);
        FlatFluidStorage ordinary = new FlatFluidStorage(2, 100);
        FluidRequirementStack water = new FluidRequirementStack(WATER, 50);
        FluidRequirementStack lava = new FluidRequirementStack(LAVA, 50);
        assertEquals(2, FLUID.computeMaxOutputParallel(water, 20, asList(unique, unique)));
        assertEquals(4, FLUID.computeMaxOutputParallel(water, 20, singletonList(ordinary)));
        assertEquals(2, FLUID.computeMaxOutputParallel(asList(water, lava), 20, singletonList(unique)));
        assertEquals(1, FLUID.computeMaxOutputParallel(asList(water, water), 20, singletonList(unique)));
        assertTrue(FLUID.reserveOutput(water, 2, singletonList(unique), tx));
        assertNull(unique.getTankDirect(0));
        tx.commit();
        ordinary.fill(new FluidStack(WATER, 150, tag(2)), true);
        FluidLedger ledger = FLUID.createLedgerView();
        FLUID.accumulateIntoLedger(unique, ledger);
        FLUID.accumulateIntoLedger(unique, ledger);
        FLUID.accumulateIntoLedger(ordinary, ledger);
        assertEquals(250, ledger.available(WATER));
        assertEquals(2, FLUID.computeMaxInputParallel(water, 10, ledger));
        FluidLedger scratch = FLUID.createLedgerView();
        ledger.copyResidualsTo(scratch);
        assertTrue(scratch.tryDeduct(water, 2));
        assertFalse(scratch.tryDeduct(water, 1));
        assertEquals(150, scratch.available(WATER));
        assertEquals(250, ledger.available(WATER));
        assertTrue(scratch.tryDeduct(new FluidRequirementStack(WATER, tag(2), 50), 3));
        assertTrue(scratch.isEmpty());
    }

    @Test
    public void largeEnergyAndImpossibleProductsNeverWrap() {
        LongEnergyStorage energy = new LongEnergyStorage(Long.MAX_VALUE);
        EnergyRequirementStack big = new EnergyRequirementStack(4_000_000_000L, true);
        assertEquals(Integer.MAX_VALUE, ENERGY.computeMaxOutputParallel(big, Integer.MAX_VALUE, singletonList(energy)));
        assertTrue(ENERGY.reserveOutput(big, 3, singletonList(energy), tx));
        tx.commit();
        assertEquals(12_000_000_000L, energy.getEnergyLong());
        EnergyLedger ledger = ENERGY.createLedgerView();
        ENERGY.accumulateIntoLedger(energy, ledger);
        ENERGY.accumulateIntoLedger(energy, ledger);
        assertEquals(3, ENERGY.computeMaxInputParallel(big, 20, ledger));
        assertTrue(ledger.tryDeduct(big, 2));
        assertFalse(ledger.tryDeduct(big, 2));
        assertEquals(4_000_000_000L, ledger.available(ENERGY.id()));
        tx.clear();
        assertTrue(ENERGY.reserveInput(big, 3, singletonList(energy), tx));
        tx.commit();
        assertEquals(0, energy.getEnergyLong());
        energy.receiveEnergyLong(Long.MAX_VALUE, false);
        ledger.clear();
        ENERGY.accumulateIntoLedger(energy, ledger);
        ENERGY.accumulateIntoLedger(new EnergyStorage(100, 100, 100, 100), ledger);
        assertEquals(Long.MAX_VALUE, ledger.available(ENERGY.id()));
        EnergyRequirementStack huge = new EnergyRequirementStack(Long.MAX_VALUE, false);
        assertFalse(ledger.tryDeduct(huge, 2));
        assertEquals(1, ENERGY.computeMaxInputParallel(huge, 40, ledger));
        tx.clear();
        assertFalse(ENERGY.reserveInput(huge, 2, singletonList(energy), tx));
        assertEquals(Long.MAX_VALUE, energy.getEnergyLong());
        assertEquals(40, ENERGY.computeMaxInputParallel(new EnergyRequirementStack(0, false), 40, ledger));
    }

    @Test
    public void laterInsufficientReservationAbortsAllWithoutWriting() {
        FlatItemStorage items = new FlatItemStorage(1);
        items.setStackInSlot(0, new ItemStack(Items.DIAMOND, 12));
        LongEnergyStorage energy = new LongEnergyStorage(50);
        FluidTank tank = new FluidTank(new FluidStack(WATER, 80), 100);
        assertTrue(ITEM.reserveInput(new ItemRequirementStack(Items.DIAMOND, 0, 5), 2, singletonList(items), tx));
        assertTrue(ENERGY.reserveOutput(new EnergyRequirementStack(5, true), 2, singletonList(energy), tx));
        assertFalse(FLUID.reserveInput(new FluidRequirementStack(WATER, 90), 1, asList(tank, tank), tx));
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(12, items.getSlotDirect(0).getCount());
        assertEquals(1, items.getRevision());
        assertEquals(0, energy.getRevision());
        assertEquals(80, tank.getFluidAmount());
    }

    @Test
    public void realPartialFailureRestoresAllPriorHandlersAndExactTankLayout() {
        FlatItemStorage items = new FlatItemStorage(1);
        items.setStackInSlot(0, new ItemStack(Items.DIAMOND, 4));
        FlatFluidStorage fluids = new FlatFluidStorage(2, 100);
        fluids.fill(new FluidStack(WATER, 120), true);
        fluids.drain(30, true);
        LongEnergyStorage nativeEnergy = new LongEnergyStorage(500, 0, 500, 500);
        EnergyStorage external = new EnergyStorage(100) {
            @Override
            public int receiveEnergy(int max, boolean simulate) {
                return super.receiveEnergy(simulate ? max : max / 2, simulate);
            }
        };
        assertTrue(ITEM.reserveInput(new ItemRequirementStack(Items.DIAMOND, 0, 4), 1, singletonList(items), tx));
        assertTrue(FLUID.reserveInput(new FluidRequirementStack(WATER, 80), 1, singletonList(fluids), tx));
        assertTrue(ENERGY.reserveInput(new EnergyRequirementStack(500, false), 1, singletonList(nativeEnergy), tx));
        assertTrue(ENERGY.reserveOutput(new EnergyRequirementStack(80, false), 1, singletonList(external), tx));
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(4, items.countItemMeta(Items.DIAMOND, 0));
        assertEquals(70, fluids.getTankDirect(0).amount);
        assertEquals(20, fluids.getTankDirect(1).amount);
        assertEquals(500, nativeEnergy.getEnergyLong());
        assertEquals(0, external.getEnergyStored());
    }

    @Test
    public void pendingProductCannotBeConsumedAsExistingStock() {
        FlatItemStorage items = new FlatItemStorage(1);
        ItemRequirementStack iron = new ItemRequirementStack(Items.IRON_INGOT, 0, 40);
        assertTrue(ITEM.reserveOutput(iron, 1, singletonList(items), tx));
        assertFalse(ITEM.reserveInput(iron, 1, singletonList(items), tx));
        assertTrue(items.getSlotDirect(0).isEmpty());
        tx.clear();
        FlatFluidStorage fluids = new FlatFluidStorage(2, 100);
        FluidRequirementStack water = new FluidRequirementStack(WATER, 100);
        assertTrue(FLUID.reserveOutput(water, 1, singletonList(fluids), tx));
        assertFalse(FLUID.reserveInput(water, 1, singletonList(fluids), tx));
        assertNull(fluids.getTankDirect(0));
    }

    @Test
    public void forgeExceptionAfterMutationRestoresAllThreeBalances() {
        EnergyStorage power = new EnergyStorage(100, 100, 100, 60);
        ItemStackHandler items = new ItemStackHandler(1);
        items.setStackInSlot(0, new ItemStack(Items.DIAMOND, 10));
        FluidTank tank = new FluidTank(100) {
            @Override
            public int fill(FluidStack resource, boolean doFill) {
                int result = super.fill(resource, doFill);
                if (doFill) {
                    throw new IllegalStateException("after fill");
                }
                return result;
            }
        };
        assertTrue(ENERGY.reserveInput(new EnergyRequirementStack(20, false), 2, singletonList(power), tx));
        assertTrue(ITEM.reserveInput(new ItemRequirementStack(Items.DIAMOND, 0, 3), 3, singletonList(items), tx));
        assertTrue(FLUID.reserveOutput(new FluidRequirementStack(WATER, 60), 1, singletonList(tank), tx));
        IllegalStateException failure = assertThrows(IllegalStateException.class, tx::commit);
        assertEquals("after fill", failure.getMessage());
        assertEquals(0, failure.getSuppressed().length);
        assertEquals(60, power.getEnergyStored());
        assertEquals(10, items.getStackInSlot(0).getCount());
        assertEquals(0, tank.getFluidAmount());
    }

    @Test
    public void knownOneWayForgeHandlersAreSkippedBeforeAnyWrite() {
        EnergyStorage onlyExtract = new EnergyStorage(100, 0, 100, 90);
        EnergyStorage onlyReceive = new EnergyStorage(100, 100, 0);
        EnergyRequirementStack cost = new EnergyRequirementStack(25, false);
        assertFalse(ENERGY.reserveInput(cost, 1, singletonList(onlyExtract), tx));
        assertEquals(90, onlyExtract.getEnergyStored());
        assertEquals(0, ENERGY.computeMaxOutputParallel(cost, 4, singletonList(onlyReceive)));
        tx.clear();
        FluidTank onlyDrain = new FluidTank(new FluidStack(WATER, 60), 100);
        onlyDrain.setCanFill(false);
        FluidRequirementStack water = new FluidRequirementStack(WATER, 50);
        assertFalse(FLUID.reserveInput(water, 1, singletonList(onlyDrain), tx));
        assertEquals(60, onlyDrain.getFluidAmount());
        tx.clear();
        FlatFluidStorage reversible = new FlatFluidStorage(1, 100);
        reversible.fill(new FluidStack(WATER, 50), true);
        assertTrue(FLUID.reserveInput(water, 1, asList(onlyDrain, reversible), tx));
        tx.commit();
        assertNull(reversible.getTankDirect(0));
        assertEquals(60, onlyDrain.getFluidAmount());
    }

    @Test
    public void repeatedForgeReservationsUseOnlyRemainingSpace() {
        FluidTank tank = new FluidTank(100);
        FluidRequirementStack water = new FluidRequirementStack(WATER, 40);
        FluidRequirementStack lava = new FluidRequirementStack(LAVA, 40);
        assertEquals(0, FLUID.computeMaxOutputParallel(asList(water, lava), 8, singletonList(tank)));
        assertEquals(1, FLUID.computeMaxOutputParallel(asList(water, water), 8, asList(tank, tank)));
        assertTrue(FLUID.reserveOutput(water, 1, singletonList(tank), tx));
        assertTrue(FLUID.reserveOutput(water, 1, singletonList(tank), tx));
        tx.commit();
        assertEquals(80, tank.getFluidAmount());
        EnergyStorage power = new EnergyStorage(100);
        EnergyRequirementStack charge = new EnergyRequirementStack(15, false);
        assertEquals(3, ENERGY.computeMaxOutputParallel(asList(charge, charge), 10, asList(power, power)));
        assertEquals(0, power.getEnergyStored());
    }

    @Test
    public void multiTankAndMultiSlotAmountsExceedSignedInt() {
        FlatFluidStorage tanks = new FlatFluidStorage(2, Integer.MAX_VALUE);
        FluidRequirementStack water = new FluidRequirementStack(WATER, 3_000_000_000L);
        assertEquals(1, FLUID.computeMaxOutputParallel(water, 5, singletonList(tanks)));
        assertTrue(FLUID.reserveOutput(water, 1, singletonList(tanks), tx));
        tx.commit();
        FluidLedger ledger = FLUID.createLedgerView();
        FLUID.accumulateIntoLedger(tanks, ledger);
        assertEquals(3_000_000_000L, ledger.available(WATER));
        tx.clear();
        FlatItemStorage slots = new FlatItemStorage(2, Integer.MAX_VALUE);
        ItemRequirementStack iron = new ItemRequirementStack(Items.IRON_INGOT, 0, 3_000_000_000L);
        assertTrue(ITEM.reserveOutput(iron, 1, singletonList(slots), tx));
        tx.commit();
        assertEquals(3_000_000_000L, slots.countItemMeta(Items.IRON_INGOT, 0));
        tx.clear();
        assertTrue(FLUID.reserveInput(water, 1, singletonList(tanks), tx));
        assertTrue(ITEM.reserveInput(iron, 1, singletonList(slots), tx));
        tx.commit();
        assertNull(tanks.getTankDirect(1));
        assertEquals(0, slots.countItemMeta(Items.IRON_INGOT, 0));
    }

    @Test
    public void forgeFluidAndEnergyCommitAndStaleInputIsRejectedBeforeWriting() {
        FluidTank tank = new FluidTank(new FluidStack(WATER, 75), 100);
        EnergyStorage energy = new EnergyStorage(100);
        assertTrue(ENERGY.reserveOutput(new EnergyRequirementStack(10, false), 5, singletonList(energy), tx));
        assertTrue(FLUID.reserveInput(new FluidRequirementStack(WATER, 10), 4, singletonList(tank), tx));
        tank.drain(1, true);
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(0, energy.getEnergyStored());
        assertEquals(74, tank.getFluidAmount());
        tx.clear();
        assertTrue(ENERGY.reserveOutput(new EnergyRequirementStack(10, false), 5, singletonList(energy), tx));
        assertTrue(FLUID.reserveInput(new FluidRequirementStack(WATER, 10), 4, singletonList(tank), tx));
        tx.commit();
        assertEquals(50, energy.getEnergyStored());
        assertEquals(34, tank.getFluidAmount());
    }

    @Test
    public void networkRoundTripPreservesTagsAndLongAmounts() {
        ItemRequirementStack item =
                new ItemRequirementStack(Items.DYE, OreDictionary.WILDCARD_VALUE, tag(2), 4_000_000_000L);
        ItemRequirementStack ore = new ItemRequirementStack("mmceuTestDyes", 5);
        FluidRequirementStack fluid = new FluidRequirementStack(WATER, tag(3), 5_000_000_000L);
        EnergyRequirementStack energy = new EnergyRequirementStack(Long.MAX_VALUE, true);
        item.tag().setInteger("grade", 999);
        fluid.tag().setInteger("grade", 999);
        ByteBuf buf = Unpooled.buffer();
        try {
            ITEM.writeStack(buf, item);
            ITEM.writeStack(buf, ore);
            FLUID.writeStack(buf, fluid);
            ENERGY.writeStack(buf, energy);
            ItemRequirementStack decoded = ITEM.readStack(buf);
            assertSame(Items.DYE, decoded.item());
            assertEquals(OreDictionary.WILDCARD_VALUE, decoded.meta());
            assertEquals(tag(2), decoded.tag());
            assertEquals(4_000_000_000L, decoded.amount());
            assertEquals("mmceuTestDyes", ITEM.readStack(buf).oreName());
            FluidRequirementStack water = FLUID.readStack(buf);
            assertSame(WATER, water.fluid());
            assertEquals(tag(3), water.tag());
            assertEquals(5_000_000_000L, water.amount());
            EnergyRequirementStack power = ENERGY.readStack(buf);
            assertTrue(power.perTick());
            assertEquals(Long.MAX_VALUE, power.amount());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new EnergyRequirementStack(-1, false));
    }

    @Test
    public void repeatedKeysAndRestoredProbesDoNotLeakIntoAnotherInventory() {
        var store = new FlatItemStorage(4);
        for (int i = 0; i < 4; i++) store.setStackInSlot(i, new ItemStack(Items.DYE, 5, 1));
        ItemLedger original = ITEM.createLedgerView();
        ITEM.accumulateIntoLedger(store, original);
        var keys = original.localKeys();
        assertEquals(FlatItemStorage.key(Items.DYE, 1), keys.nextInt());
        assertFalse(keys.hasNext());
        ItemLedger scratch = ITEM.createLedgerView();
        original.copyResidualsTo(scratch);
        var dye = new ItemRequirementStack(Items.DYE, 1, 1);
        for (int count : new int[] {20, 10, 15, 19}) {
            assertTrue(scratch.tryDeduct(dye, count));
            assertEquals(20 - count, scratch.available(dye));
            scratch.restoreAmounts(original);
            assertEquals(20, scratch.available(dye));
        }
        ItemLedger other = ITEM.createLedgerView();
        var next = new FlatItemStorage(1);
        next.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 3));
        ITEM.accumulateIntoLedger(next, other);
        other.copyResidualsTo(scratch);
        assertEquals(0, scratch.available(dye));
        assertEquals(3, scratch.available(FlatItemStorage.key(Items.IRON_INGOT, 0)));
    }

    @Test
    public void oreRegistrationPublishesWildcardWithSmallAndSortedMemberships() {
        for (int count : new int[] {2, 6}) {
            String name = "mmceuWildcardRefresh" + count;
            for (int i = 0; i < count; i++) OreDictionary.registerOre(name, new ItemStack(Items.DYE, 1, i));
            var membership = OreMembership.acquire(name);
            assertTrue(membership.matches(FlatItemStorage.key(Items.DYE, 1)));
            assertFalse(membership.matches(FlatItemStorage.key(Items.DYE, 12)));
            var wildcard = new ItemStack(Items.DYE, 1, OreDictionary.WILDCARD_VALUE);
            OreDictionary.registerOre(name, wildcard);
            OreMembership.registered(new OreDictionary.OreRegisterEvent(name, wildcard));
            assertTrue(membership.matches(FlatItemStorage.key(Items.DYE, 12)));
            assertFalse(membership.matches(FlatItemStorage.key(Items.APPLE, 12)));
        }
    }
}
