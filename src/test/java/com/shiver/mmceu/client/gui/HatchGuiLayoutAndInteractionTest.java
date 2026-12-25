package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.MachineDefinition;
import com.shiver.mmceu.structure.MachineBehaviorSpec;
import net.minecraft.util.math.BlockPos;
import java.util.Collections;
import com.shiver.mmceu.structure.StructureBlueprint;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.Slot;
import net.minecraft.util.EnumFacing;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import static org.junit.Assert.*;

public class HatchGuiLayoutAndInteractionTest {
    @BeforeClass public static void init() { Bootstrap.register(); }

    static void check(HatchGuiSchema schema) {
        int seen = 0;
        for (int page = 0; page < new HatchGuiLayout(schema, 0).pages; page++) {
            HatchGuiLayout layout = new HatchGuiLayout(schema, page);
            assertEquals(seen, layout.first);
            seen += layout.slots.size();
            assertEquals(36, layout.inventory.size());
            assertTrue(layout.panel.height <= 240);
            for (int i = 0; i < layout.controls.size(); i++) {
                UiRect a = layout.controls.get(i);
                assertTrue(layout.panel.contains(a));
                assertTrue(a.width > 0 && a.height > 0);
                for (int j = 0; j < i; j++) assertFalse(a.overlaps(layout.controls.get(j)));
            }
        }
        assertEquals(schema.count(), seen);
    }

    @Test public void allBuiltinsAndAllSchemaKindsFitIncludingCustomSizes() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        assertEquals(70, registry.size());
        for (HatchSpec spec : registry.all()) check(spec.guiSchema());
        List<HatchGuiSchema> layouts = Arrays.asList(HatchGuiSchema.itemGrid(9, 9), HatchGuiSchema.itemGrid(15, 17),
                HatchGuiSchema.singleFluidTank(), HatchGuiSchema.multiFluidTanks(33), HatchGuiSchema.energyBar(),
                HatchGuiSchema.singleBarWithHeader(), HatchGuiSchema.parallelControl(), HatchGuiSchema.upgradeBus(4),
                HatchGuiSchema.smartInterface(), HatchGuiSchema.groupInput(), HatchGuiSchema.none());
        EnumSet<HatchGuiSchema.Kind> kinds = EnumSet.noneOf(HatchGuiSchema.Kind.class);
        for (HatchGuiSchema schema : layouts) { kinds.add(schema.kind()); check(schema); }
        assertEquals(EnumSet.allOf(HatchGuiSchema.Kind.class), kinds);
        HatchGuiLayout group = new HatchGuiLayout(HatchGuiSchema.groupInput(), 0);
        assertEquals(9, group.groupItems.size());
        assertEquals(2, group.groupTanks.size());
        assertEquals(27, new HatchGuiLayout(HatchGuiSchema.itemSlots(81), 1).slots.size());
        System.out.println("58 hatch specs, " + kinds.size() + " schema kinds, all pages disjoint and bounded");
    }

    @Test public void ghostQuantityClampsAndSearchSeesBothPages() {
        GhostFilterModel<String> filters = new GhostFilterModel<>(81, 64, 16, GhostFilterModel.Mode.INPUT);
        assertFalse(filters.adjust(0, 1, false));
        for (int i = 0; i < 81; i++) filters.drop(i, "#" + i, i % 20 == 0 ? "Iron ore" : "Copper", 1);
        filters.adjust(80, 120, false);
        assertEquals(2, filters.count(80));
        filters.adjust(80, 120, true);
        assertEquals(18, filters.count(80));
        filters.adjust(80, -120, true);
        filters.adjust(80, -120, false);
        assertEquals(1, filters.count(80));
        filters.adjust(80, -1, true);
        assertEquals(1, filters.count(80));
        for (int i = 0; i < 6; i++) filters.adjust(80, 1, true);
        assertEquals(64, filters.count(80));
        for (int i = 0; i < 81; i++) assertEquals(i % 20 == 0, filters.matches(i, "iRoN"));
        filters.toggle();
        assertEquals(GhostFilterModel.Mode.OUTPUT, filters.mode());
        filters.drop(80, null, "", 0);
        assertNull(filters.template(80));
        assertEquals(0, filters.count(80));
    }

    @Test public void panelRoutesInputAndClipsEdgesWithoutGl() {
        UiPanel panel = new UiPanel(new UiRect(0, 0, 100, 60));
        UiSearchField field = panel.add(new UiSearchField(new UiRect(0, 0, 60, 18), s -> {}));
        UiScrollList list = panel.add(new UiScrollList(new UiRect(0, 18, 100, 28)));
        list.rows(Arrays.asList("one", "two", "three", "four"));
        assertTrue(panel.click(59, 17, 0));
        assertTrue(panel.key('A', 30));
        assertTrue(field.matches("quartz"));
        assertFalse(field.matches("iron"));
        assertFalse(panel.click(60, 17, 0));
        assertFalse(panel.key('B', 48));
        assertTrue(panel.wheel(9, 22, -120, false));
        assertEquals("two", list.rowAt(9, 22));
        assertTrue(panel.wheel(9, 22, -120, true));
        assertEquals("three", list.rowAt(9, 22));
        assertEquals("", list.rowAt(9, 46));
        assertEquals(3, panel.bounds.clip(new UiRect(97, 1, 10, 20)).width);
        assertThrows(IllegalArgumentException.class, () -> panel.add(new UiProgressBar(new UiRect(0, 17, 20, 10))));
    }

    @Test public void customSpecAndLiveDirectionChangesRefreshTheControllerIndex() {
        HatchSpec spec = HatchSpec.builder("custom_bus")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.itemSlots(81))
                .behavior(StorageBehaviors.items(81, 64))
                .build();
        check(spec.guiSchema());
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new ControllerFixture.Driver());
            f.form();
            assertTrue(tile.hatches().bucket(0, HatchRole.HYBRID, "primary", 7) >= 0);
            f.hatches[0].setIoRole(HatchRole.OUTPUT);
            assertEquals(-1, tile.hatches().bucket(0, HatchRole.HYBRID, "primary", 7));
            assertTrue(tile.hatches().bucket(0, HatchRole.OUTPUT, "primary", 7) >= 0);
            f.hatches[0].setIoRole(HatchRole.INPUT);
            assertEquals(-1, tile.hatches().bucket(0, HatchRole.OUTPUT, "primary", 7));
            assertTrue(tile.hatches().bucket(0, HatchRole.INPUT, "primary", 7) >= 0);
        }
    }

    @Test public void bindingStatusRequiresTheActualFormedHatchAndDoesNotReadTheWorld() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        TileHatchStatic bus = new TileHatchStatic(registry.getById("mmceu:upgrade_bus"));
        TileHatchStatic smart = new TileHatchStatic(registry.getById("mmceu:smart_interface"));
        bus.setPos(new BlockPos(1, 0, 0));
        smart.setPos(new BlockPos(2, 0, 0));
        HatchContainer upgrades = new HatchContainer(bus, new InventoryPlayer(null));
        HatchContainer sensor = new HatchContainer(smart, new InventoryPlayer(null));
        sensor.changeText(0, "heat");
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint blueprint = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(2, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH).build();
            MachineBehaviorSpec spec = new MachineBehaviorSpec(true, 1, 4, MachineBehaviorSpec.FailurePolicy.STILL,
                    Collections.singletonList("heat"), false, false, Collections.emptyMap(),
                    Collections.singletonMap("heat", new MachineBehaviorSpec.SmartInfo("title", "%.2f", "note", 5F)));
            TileController tile = new TileController(new MachineDefinition(f.definition.meta, blueprint, spec,
                    f.definition.visual), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int cx, int cz) { return true; }
                public IBlockState getBlockState(int x, int y, int z) { return f.getBlockState(x, y, z); }
                public NBTTagCompound getTileNbt(int x, int y, int z) { return null; }
                public Object getTileEntity(int x, int y, int z) { f.reads++; return x == 1 ? bus : smart; }
            };
            tile.attach(f.scheduler, f.index, world);
            assertTrue(upgrades.status(f.index).getTagList("BoundMachines", 10).isEmpty());
            assertFalse(sensor.status(f.index).hasKey("SmartBoundMachine"));
            while (f.index.pendingCount() > 0) assertTrue(f.validator.tick(world) > 0);
            int reads = f.reads;
            var machines = upgrades.status(f.index).getTagList("BoundMachines", 10);
            assertEquals(1, machines.tagCount());
            assertEquals(f.definition.meta.localizedName(), machines.getCompoundTagAt(0).getString("Name"));
            assertEquals("0, 0, 0", machines.getCompoundTagAt(0).getString("Pos"));
            sensor.accept(sensor.status(f.index));
            NBTTagCompound data = sensor.syncedData();
            assertEquals(f.definition.meta.localizedName(), data.getString("SmartBoundMachine"));
            assertEquals("0, 0, 0", data.getString("SmartBoundPos"));
            assertEquals("title", data.getString("SmartHeader"));
            assertEquals("%.2f", data.getString("SmartValueFmt"));
            assertEquals("note", data.getString("SmartFooter"));
            assertEquals(5F, data.getFloat("SmartDefaultValue"), 0F);
            TileHatchStatic replacement = new TileHatchStatic(registry.getById("mmceu:upgrade_bus"));
            replacement.setPos(bus.getPos());
            assertTrue(new HatchContainer(replacement, new InventoryPlayer(null))
                    .status(f.index).getTagList("BoundMachines", 10).isEmpty());
            assertEquals(reads, f.reads);
            tile.detach();
            assertTrue(upgrades.status(f.index).getTagList("BoundMachines", 10).isEmpty());
            assertFalse(sensor.status(f.index).hasKey("SmartBoundMachine"));
        }
    }

    @Test public void groupControlRoutesItemsAndFluidsTogether() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        TileHatchStatic group = new TileHatchStatic(registry.getById("mmceu:group_input"));
        HatchContainer panel = new HatchContainer(group, new InventoryPlayer(null));
        assertEquals(9, panel.itemSlots);
        assertEquals(1000, panel.status().getLong("Capacity1"));
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MachineDefinition def = f.definition;
            StructureBlueprint blueprint = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE),
                            FunctionalSlotKind.HATCH).build();
            TileController tile = new TileController(
                    new MachineDefinition(def.meta, blueprint, def.behavior, def.visual),
                    EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) { return true; }
                public IBlockState getBlockState(int x, int y, int z) { return f.getBlockState(x, y, z); }
                public NBTTagCompound getTileNbt(int x, int y, int z) { return null; }
                public Object getTileEntity(int x, int y, int z) { return group; }
            };
            tile.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) assertTrue(f.validator.tick(world) > 0);
            for (int n = 1; n <= 2; n++) {
                panel.change(HatchAction.Kind.CONTROL, 0, 1, ItemStack.EMPTY);
                for (int ordinal = 0; ordinal < 2; ordinal++) {
                    assertEquals(-1, tile.hatches().bucket(ordinal, HatchRole.INPUT, "", n - 1));
                    assertTrue(tile.hatches().bucket(ordinal, HatchRole.INPUT, "", n) >= 0);
                }
            }
            tile.detach();
        }
    }

    @Test public void realSlotsPreserveInPlaceMergesAndPageIndices() {
        HatchSpec spec = HatchSpec.builder("large_bus")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.itemSlots(81))
                .behavior(StorageBehaviors.items(81, 64))
                .build();
        TileHatchStatic tile = new TileHatchStatic(spec);
        HatchContainer panel = new HatchContainer(tile, new InventoryPlayer(null));
        assertEquals(117, panel.inventorySlots.size());
        assertFalse(panel.getSlot(80).isEnabled());
        panel.position(new HatchGuiLayout(spec.guiSchema(), 1));
        assertTrue(panel.getSlot(80).isEnabled());
        assertFalse(panel.getSlot(0).isEnabled());
        Slot slot = panel.getSlot(80);
        slot.putStack(new ItemStack(Items.IRON_INGOT, 3));
        slot.getStack().grow(2);
        slot.onSlotChanged();
        assertEquals(5, slot.getStack().getCount());
        assertEquals(2, slot.decrStackSize(2).getCount());
        slot.onSlotChanged();
        assertEquals(3, slot.getStack().getCount());
        panel.change(HatchAction.Kind.TEMPLATE, 80, 16, new ItemStack(Items.GOLD_INGOT));
        assertFalse(slot.isItemValid(new ItemStack(Items.IRON_INGOT)));
        assertEquals(3, slot.getStack().getCount());
    }

    @Test public void templateAndDirectionPersistWithoutCreatingInventoryItems() {
        HatchSpec spec = HatchSpec.builder("ghost").role(HatchRole.INPUT).guiSchema(HatchGuiSchema.itemSlots(81)).build();
        TileHatchStatic tile = new TileHatchStatic(spec);
        ItemStack iron = new ItemStack(Items.IRON_INGOT, 9);
        tile.setFilter(80, iron, 32);
        tile.setIoRole(HatchRole.OUTPUT);
        TileHatchStatic copy = new TileHatchStatic(spec);
        copy.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
        assertEquals(9, iron.getCount());
        assertTrue(copy.acceptsFilter(80, iron));
        assertEquals(32, copy.filterLimit(80, iron));
        assertEquals(0, copy.filterLimit(80, new ItemStack(Items.GOLD_INGOT)));
        assertEquals(Integer.MAX_VALUE, copy.filterLimit(79, iron));
        assertFalse(copy.acceptsFilter(80, new ItemStack(Items.GOLD_INGOT)));
        assertEquals(32, copy.filterData().getCompoundTag("80").getInteger("Target"));
        assertEquals(HatchRole.OUTPUT, copy.ioRole());
    }

    @Test public void smartInterfacePreservesFloatPrecisionOverHatchAction() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        TileHatchStatic smart = new TileHatchStatic(registry.getById("mmceu:smart_interface"));
        HatchContainer panel = new HatchContainer(smart, new InventoryPlayer(null));
        panel.change(HatchAction.Kind.CONTROL, 2, Float.floatToRawIntBits(12.375f), ItemStack.EMPTY);
        assertEquals(12.375, panel.status().getDouble("SmartValue"), 1e-5);
        panel.change(HatchAction.Kind.CONTROL, 2, Float.floatToRawIntBits(-0.25f), ItemStack.EMPTY);
        assertEquals(-0.25, panel.status().getDouble("SmartValue"), 1e-5);
    }

    static void ensureFluidItemCapability() throws Exception {
        if (net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY == null) {
            net.minecraftforge.fluids.capability.CapabilityFluidHandler.register();
            java.lang.reflect.Field providersField = net.minecraftforge.common.capabilities.CapabilityManager.class.getDeclaredField("providers");
            providersField.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.IdentityHashMap<String, net.minecraftforge.common.capabilities.Capability<?>> providers =
                    (java.util.IdentityHashMap<String, net.minecraftforge.common.capabilities.Capability<?>>)
                            providersField.get(net.minecraftforge.common.capabilities.CapabilityManager.INSTANCE);
            net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY =
                    (net.minecraftforge.common.capabilities.Capability<net.minecraftforge.fluids.capability.IFluidHandlerItem>)
                            providers.get(net.minecraftforge.fluids.capability.IFluidHandlerItem.class.getName().intern());
        }
    }

    @Test public void waterBucketsFillAndDrainBothKindsOfOrdinaryHatches() throws Exception {
        ensureFluidItemCapability();
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        InventoryPlayer player = new InventoryPlayer(null);
        // Without FML startup ForgeModContainer is null. Only substitute the empty bucket's
        // universal-bucket lookup, retaining Forge's transfer and filled-bucket conversion.
        var emptyBucket = new net.minecraft.item.Item() {
            @Override public net.minecraftforge.common.capabilities.ICapabilityProvider initCapabilities(
                    ItemStack stack, NBTTagCompound nbt) {
                return new net.minecraftforge.fluids.capability.wrappers.FluidBucketWrapper(stack) {
                    @Override public net.minecraftforge.fluids.FluidStack getFluid() { return null; }
                };
            }
        };
        for (String id : new String[]{"fluid_input_normal", "fluid_output_normal"}) {
            var tank = new TileHatchStatic(registry.getById(id)).manualTank();
            player.setItemStack(new ItemStack(Items.WATER_BUCKET));
            assertTrue(id, HatchContainer.interactFluidTank(tank, player, null));
            assertSame(Items.BUCKET, player.getItemStack().getItem());
            assertEquals(1000, tank.getTankDirect(0).amount);
            player.setItemStack(new ItemStack(emptyBucket));
            assertTrue(id, HatchContainer.interactFluidTank(tank, player, null));
            assertSame(Items.WATER_BUCKET, player.getItemStack().getItem());
            assertNull(tank.getTankDirect(0));
        }
    }

    @Test public void fluidTankInteractionPreservesStackedContainers() throws Exception {
        ensureFluidItemCapability();
        net.minecraft.item.Item testCell = new net.minecraft.item.Item() {
            @Override
            public net.minecraftforge.common.capabilities.ICapabilityProvider initCapabilities(
                    ItemStack stack, net.minecraft.nbt.NBTTagCompound nbt) {
                return new net.minecraftforge.fluids.capability.templates.FluidHandlerItemStack(stack, 1000);
            }
        };
        com.shiver.mmceu.hatch.storage.FlatFluidStorage tank =
                new com.shiver.mmceu.hatch.storage.FlatFluidStorage(new int[]{4000}, false);
        tank.fill(new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER, 1000), true);

        // Holding 16 stacked empty fluid cells and clicking a filled tank fills 1 cell and keeps 15 on cursor.
        InventoryPlayer inv = new InventoryPlayer(null);
        inv.setItemStack(new ItemStack(testCell, 16));
        assertTrue(HatchContainer.interactFluidTank(tank, inv, null));
        assertEquals(0, tank.getTankDirect(0) == null ? 0 : tank.getTankDirect(0).amount);
        assertSame(testCell, inv.getItemStack().getItem());
        assertEquals(15, inv.getItemStack().getCount());
        ItemStack stowed = ItemStack.EMPTY;
        for (int i = 0; i < inv.mainInventory.size(); i++) {
            ItemStack s = inv.mainInventory.get(i);
            if (!s.isEmpty() && s.getItem() == testCell) {
                stowed = s;
                break;
            }
        }
        assertFalse("Filled cell must be stowed in inventory without deleting the remaining 15 cells", stowed.isEmpty());
        assertEquals(1, stowed.getCount());
        assertEquals(1000, net.minecraftforge.fluids.FluidUtil.getFluidContained(stowed).amount);

        // Single filled cell empties back into tank and replaces cursor with 1 empty cell.
        inv.setItemStack(stowed.copy());
        assertTrue(HatchContainer.interactFluidTank(tank, inv, null));
        assertEquals(1000, tank.getTankDirect(0).amount);
        assertSame(testCell, inv.getItemStack().getItem());
        assertEquals(1, inv.getItemStack().getCount());
        assertNull(net.minecraftforge.fluids.FluidUtil.getFluidContained(inv.getItemStack()));
    }

    @Test public void gasHatchAndPatternProviderStatusSyncWithoutLoaderNpeAndBeyond18CachedStacks() {
        com.shiver.mmceu.core.registry.ResourceTypeRegistry types = new com.shiver.mmceu.core.registry.ResourceTypeRegistry();
        com.shiver.mmceu.hatch.resource.BuiltinResources.registerAll(types);
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerResources(types);
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerHatches(registry);
        com.shiver.mmceu.compat.ae2.AE2CompatPlugin ae2 = new com.shiver.mmceu.compat.ae2.AE2CompatPlugin();
        ae2.registerResources(types);
        ae2.registerHatches(registry);

        mekanism.api.gas.Gas h2 = mekanism.api.gas.GasRegistry.getGas("mmceu_gui_h2");
        if (h2 == null) h2 = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_gui_h2", 0xFFFFFF));

        com.shiver.mmceu.hatch.TileHatchTickable meGas = new com.shiver.mmceu.hatch.TileHatchTickable(registry.getById("mmceu:me_gas_input"));
        meGas.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class).fill(h2, 500, true);
        meGas.behavior(com.shiver.mmceu.compat.ae2.MEGasTransferBehavior.class)
                .setGasFilter(0, new mekanism.api.gas.GasStack(h2, 16000));
        HatchContainer gasContainer = new HatchContainer(meGas, new InventoryPlayer(null));
        assertEquals("mmceu_gui_h2", gasContainer.syncedData().getString("Gas0"));
        assertEquals(500L, gasContainer.syncedData().getLong("Amount0"));
        assertEquals("mmceu_gui_h2", gasContainer.syncedData().getString("GasFilter0"));

        TileHatchStatic provider = new TileHatchStatic(registry.getById("mmceu:me_pattern_provider"));
        com.shiver.mmceu.compat.ae2.PatternSlotTable table =
                provider.behavior(com.shiver.mmceu.compat.ae2.MEPatternProviderBehavior.class).table();
        for (int i = 0; i < 24; i++) {
            table.sharedItems().setStackInSlot(i, new ItemStack(Items.IRON_INGOT, i + 1));
        }
        HatchContainer providerContainer = new HatchContainer(provider, new InventoryPlayer(null));
        assertEquals(24, providerContainer.syncedData().getTagList("CachedItems", 10).tagCount());
    }
}
