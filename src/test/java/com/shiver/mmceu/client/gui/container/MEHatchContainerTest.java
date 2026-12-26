package com.shiver.mmceu.client.gui.container;

import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.client.gui.me.MathExpr;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior;
import com.shiver.mmceu.compat.ae2.network.SettingsTransfer;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.IItemHandlerModifiable;
import org.junit.BeforeClass;
import org.junit.Test;

public class MEHatchContainerTest {
    private static final HatchRegistry SPECS = new HatchRegistry();
    private static Gas gas;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        new AE2CompatPlugin(true).registerHatches(SPECS);
        gas = GasRegistry.register(new Gas("mmceu_container_gas", 0xFFEEDD));
    }

    private TileHatchTickable bus(String name) {
        return new TileHatchTickable(SPECS.getById("mmceu:me_" + name));
    }

    private HatchContainer open(TileHatch tile) {
        return new HatchContainer(tile, new InventoryPlayer(null));
    }

    @Test
    public void markedItemWheelUsesModifiersAndSaturatesWithoutWrapping() {
        assertEquals(501, GhostFilterModel.adjustMarkedItems(500, 120, false, false));
        assertEquals(499, GhostFilterModel.adjustMarkedItems(500, -120, false, false));
        assertEquals(510, GhostFilterModel.adjustMarkedItems(500, 1, true, false));
        assertEquals(490, GhostFilterModel.adjustMarkedItems(500, -1, true, false));
        assertEquals(600, GhostFilterModel.adjustMarkedItems(500, 1, false, true));
        assertEquals(400, GhostFilterModel.adjustMarkedItems(500, -1, false, true));
        assertEquals(1000, GhostFilterModel.adjustMarkedItems(500, 1, true, true));
        assertEquals(250, GhostFilterModel.adjustMarkedItems(501, -1, true, true));
        assertEquals(1, GhostFilterModel.adjustMarkedItems(1, -1, true, true));
        assertEquals(1, GhostFilterModel.adjustMarkedItems(20, -1, false, true));
        assertEquals(Integer.MAX_VALUE, GhostFilterModel.adjustMarkedItems(Integer.MAX_VALUE, 1, true, true));
        assertEquals(65630, GhostFilterModel.adjustMarkedItems(65530, 1, false, true));
    }

    @Test
    public void stackExpressionsHandlePrecedenceInvalidInputAndLargeIntermediateValues() {
        assertEquals(1024, MathExpr.evaluate("64*16", 17));
        assertEquals(160, MathExpr.evaluate("100+20*3", 17));
        assertEquals(1536, MathExpr.evaluate("1024 + 512", 17));
        assertEquals(1024, MathExpr.evaluate("2048/2", 17));
        assertEquals(360, MathExpr.evaluate("(100 + 20) * 3", 17));
        assertEquals(1, MathExpr.evaluate("3 - 9", 17));
        assertEquals(13, MathExpr.evaluate("99999999999999999999 + 13 - 99999999999999999999", 17));
        assertEquals(Integer.MAX_VALUE, MathExpr.evaluate("2147483647*2147483647*3", 17));
        for (String bad : new String[] {null, "", "3/0", "17/(3-3)", "30+", "2(2)", "4)", "(8", "x", "2.0", "3 ** 5"}) {
            assertEquals(bad, 17, MathExpr.evaluate(bad, 17));
        }
    }

    @Test
    public void inventoryClicksAndQuickMovesCannotChangeVirtualStacks() {
        for (String name : new String[] {"item_input", "item_output"}) {
            TileHatch tile = bus(name);
            InventoryPlayer player = new InventoryPlayer(null);
            player.mainInventory.set(9, new ItemStack(Items.COAL, 10));
            FlatItemStorage buffer = tile.findStorageHandler(FlatItemStorage.class);
            buffer.setStackInSlot(0, new ItemStack(Items.COAL, Integer.MAX_VALUE));
            HatchContainer panel = new HatchContainer(tile, player);
            Slot first = panel.getSlot(0);
            assertEquals(1, first.getStack().getCount());
            assertEquals(Integer.MAX_VALUE, panel.bufferCount(0));
            assertEquals(10, panel.getSlot(panel.hatchItemSlots()).getStack().getCount());
            assertFalse(first.canTakeStack(null));
            assertTrue(panel.slotClick(0, 0, net.minecraft.inventory.ClickType.PICKUP, null)
                    .isEmpty());
            assertFalse(panel.getSlot(1).isItemValid(new ItemStack(Items.APPLE)));
            assertTrue(first.decrStackSize(1).isEmpty());
            first.putStack(ItemStack.EMPTY);
            assertTrue(panel.transferStackInSlot(null, 0).isEmpty());
            assertTrue(panel.transferStackInSlot(null, panel.hatchItemSlots()).isEmpty());
            assertEquals(Integer.MAX_VALUE, buffer.getSlotDirect(0).getCount());
            assertTrue(buffer.getSlotDirect(1).isEmpty());
            assertEquals(10, player.mainInventory.get(9).getCount());
            buffer.setStackInSlot(0, new ItemStack(Items.COAL, 10000));
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            try {
                new PanelSnapshot(panel).toBytes(wire);
                PanelSnapshot packet = new PanelSnapshot();
                packet.fromBytes(wire);
                panel.accept(packet.hatch);
            } finally {
                wire.release();
            }
            assertEquals(10000, panel.bufferCount(0));
            assertEquals(1, first.getStack().getCount());
        }
    }

    @Test
    public void patternAndSingleSlotsStayInteractiveAndBothGasStoresAreVisible() {
        FlatItemStorage patterns = new FlatItemStorage(36, 1);
        TileHatch tile = new TileHatchStatic(SPECS.getById("mmceu:me_pattern_provider")) {
            @Override
            public IItemHandlerModifiable guiItemHandler() {
                return patterns;
            }

            @Override
            public IItemHandlerModifiable extraGuiItemHandler() {
                return behavior(MEPatternProviderBehavior.class).table().singleItems();
            }
        };
        HatchContainer panel = open(tile);
        assertEquals(38, panel.hatchItemSlots());
        for (int i : new int[] {0, 35, 36, 37}) {
            Slot slot = panel.getSlot(i);
            assertTrue(slot.isItemValid(new ItemStack(Items.PAPER)));
            slot.putStack(new ItemStack(Items.PAPER));
            assertTrue(slot.canTakeStack(null));
        }
        PatternSlotTable table = tile.behavior(MEPatternProviderBehavior.class).table();
        assertTrue(table.sharedGases().acceptOne(new GasStack(gas, 2500)));
        assertTrue(table.pushGas(7, new GasStack(gas, 256000)));
        NBTTagList entries = panel.status().getTagList("CachedGases", 10);
        assertEquals(2, entries.tagCount());
        assertEquals(gas.getName(), entries.getCompoundTagAt(0).getString("GasName"));
        assertEquals(2500, entries.getCompoundTagAt(0).getInteger("Amount"));
        assertEquals(256000, entries.getCompoundTagAt(1).getInteger("Amount"));
    }

    @Test
    public void pastedFluidWithoutBucketSyncsAndScrollsAfterReload() {
        TileHatch source = bus("fluid_input");
        NBTTagCompound quality = new NBTTagCompound();
        quality.setInteger("Quality", 7);
        source.behavior(MEHatchTransferBehavior.class).setFluidFilter(4, new FluidStack(WATER, 256000, quality));
        SettingsTransfer.SavedSettings card = SettingsTransfer.copySettings(source);
        TileHatch target = bus("fluid_input");
        HatchContainer panel = open(target);
        assertTrue(SettingsTransfer.pasteSettings(target, card.settingsName, card.data));
        panel.accept(panel.status());
        assertNull(panel.filterTemplate(4));
        assertEquals("water", panel.syncedData().getString("FluidFilter4"));
        assertEquals(256000, panel.syncedData().getInteger("FluidFilterAmt4"));
        assertEquals(256000, panel.filterTarget(4));
        TileHatch loaded = bus("fluid_input");
        loaded.readFromNBT(target.writeToNBT(new NBTTagCompound()));
        HatchContainer reopened = open(loaded);
        assertEquals(256000, reopened.filterTarget(4));
        reopened.change(HatchAction.Kind.TANK_SCROLL, 4, 10, ItemStack.EMPTY);
        reopened.change(HatchAction.Kind.TANK_SCROLL, 4, -1, ItemStack.EMPTY);
        FluidStack filter =
                loaded.behavior(MEHatchTransferBehavior.class).fluidFilters().getTankDirect(4);
        assertEquals(265000, filter.amount);
        assertEquals(quality, filter.tag);
        reopened.change(HatchAction.Kind.TEMPLATE, 4, 0, ItemStack.EMPTY);
        assertFalse(reopened.status().hasKey("FluidFilter4"));
    }

    @Test
    public void tankTemplatesKeepFullIntegerTargetsAndGasScrollSaturates() throws Exception {
        HatchGuiLayoutAndInteractionTest.ensureFluidItemCapability();
        TileHatch gasTile = bus("gas_input");
        ItemStack marker = new ItemStack(Items.PAPER);
        NBTTagCompound gasTag = new NBTTagCompound();
        gasTag.setString("GasName", gas.getName());
        marker.setTagCompound(gasTag);
        open(gasTile).change(HatchAction.Kind.TEMPLATE, 3, 256000, marker);
        NBTTagCompound saved = gasTile.writeToNBT(new NBTTagCompound());
        assertTrue(saved.getCompoundTag("Behaviors").getCompoundTag("2").hasKey("GasFilters"));
        TileHatch loaded = bus("gas_input");
        loaded.readFromNBT(saved);
        HatchContainer panel = open(loaded);
        assertEquals(256000, panel.filters.count(3));
        assertEquals(256000, panel.syncedData().getInteger("GasFilterAmt3"));
        assertEquals(gas.getName(), panel.syncedData().getString("GasFilter3"));
        panel.change(HatchAction.Kind.TANK_SCROLL, 3, -10, ItemStack.EMPTY);
        assertEquals(246000, panel.status().getInteger("GasFilterAmt3"));
        panel.change(HatchAction.Kind.TEMPLATE, 3, Integer.MAX_VALUE - 100, marker);
        panel.change(HatchAction.Kind.TANK_SCROLL, 3, 1, ItemStack.EMPTY);
        assertEquals(Integer.MAX_VALUE, panel.status().getInteger("GasFilterAmt3"));
        panel.change(HatchAction.Kind.TEMPLATE, 3, 1000, marker);
        panel.change(HatchAction.Kind.TANK_SCROLL, 3, -10, ItemStack.EMPTY);
        assertEquals(1000, panel.status().getInteger("GasFilterAmt3"));
        TileHatch fluid = bus("fluid_input");
        open(fluid).change(HatchAction.Kind.TEMPLATE, 2, 256000, new ItemStack(Items.WATER_BUCKET));
        assertEquals(256000, fluid.filterData().getCompoundTag("2").getInteger("Target"));
        assertEquals(256000, open(fluid).status().getInteger("FluidFilterAmt2"));
    }
}
