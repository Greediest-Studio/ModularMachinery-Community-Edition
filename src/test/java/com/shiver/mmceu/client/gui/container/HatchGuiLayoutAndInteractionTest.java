package com.shiver.mmceu.client.gui.container;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.Collections;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class HatchGuiLayoutAndInteractionTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void ghostQuantityClampsAndSearchSeesBothPages() {
        GhostFilterModel<String> filters = new GhostFilterModel<>(81, 64, 16, GhostFilterModel.Mode.INPUT);
        assertFalse(filters.adjust(0, 1, false));
        for (int i = 0; i < 81; i++) {
            filters.drop(i, "#" + i, i % 20 == 0 ? "Iron ore" : "Copper", 1);
        }
        filters.adjust(80, 120, false);
        assertEquals(2, filters.count(80));
        filters.adjust(80, 120, true);
        assertEquals(18, filters.count(80));
        filters.adjust(80, -120, true);
        filters.adjust(80, -120, false);
        assertEquals(1, filters.count(80));
        filters.adjust(80, -1, true);
        assertEquals(1, filters.count(80));
        for (int i = 0; i < 6; i++) {
            filters.adjust(80, 1, true);
        }
        assertEquals(64, filters.count(80));
        for (int i = 0; i < 81; i++) {
            assertEquals(i % 20 == 0, filters.matches(i, "iRoN"));
        }
        filters.toggle();
        assertEquals(GhostFilterModel.Mode.OUTPUT, filters.mode());
        filters.drop(80, null, "", 0);
        assertNull(filters.template(80));
        assertEquals(0, filters.count(80));
    }

    @Test
    public void customSpecAndLiveDirectionChangesRefreshTheControllerIndex() {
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

    @Test
    public void bindingStatusRequiresTheActualFormedHatchAndDoesNotReadTheWorld() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        TileHatchStatic bus = new TileHatchStatic(registry.getById("mmceu:upgrade_bus_normal"));
        TileHatchStatic smart = new TileHatchStatic(registry.getById("mmceu:smart_interface"));
        bus.setPos(new BlockPos(1, 0, 0));
        smart.setPos(new BlockPos(2, 0, 0));
        HatchContainer upgrades = new HatchContainer(bus, new InventoryPlayer(null));
        HatchContainer sensor = new HatchContainer(smart, new InventoryPlayer(null));
        sensor.changeText(0, "heat");
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint blueprint = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(2, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineBehaviorSpec spec = new MachineBehaviorSpec(
                    true,
                    1,
                    4,
                    MachineBehaviorSpec.FailurePolicy.STILL,
                    Collections.singletonList("heat"),
                    false,
                    false,
                    Collections.emptyMap(),
                    Collections.singletonMap("heat", new MachineBehaviorSpec.SmartInfo("title", "%.2f", "note", 5F)));
            TileController tile = new TileController(
                    new MachineDefinition(f.definition.meta, blueprint, spec, f.definition.visual),
                    EnumFacing.NORTH,
                    f.types,
                    new ControllerFixture.Driver());
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int cx, int cz) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return f.getBlockState(x, y, z);
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    f.reads++;
                    return x == 1 ? bus : smart;
                }
            };
            tile.attach(f.scheduler, f.index, world);
            assertTrue(upgrades.status(f.index).getTagList("BoundMachines", 10).isEmpty());
            assertFalse(sensor.status(f.index).hasKey("SmartBoundMachine"));
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            int reads = f.reads;
            var machines = upgrades.status(f.index).getTagList("BoundMachines", 10);
            assertEquals(1, machines.tagCount());
            assertEquals(
                    f.definition.meta.localizedName(),
                    machines.getCompoundTagAt(0).getString("Name"));
            assertEquals("0, 0, 0", machines.getCompoundTagAt(0).getString("Pos"));
            sensor.accept(sensor.status(f.index));
            NBTTagCompound data = sensor.syncedData();
            assertEquals(f.definition.meta.localizedName(), data.getString("SmartBoundMachine"));
            assertEquals("0, 0, 0", data.getString("SmartBoundPos"));
            assertEquals("title", data.getString("SmartHeader"));
            assertEquals("%.2f", data.getString("SmartValueFmt"));
            assertEquals("note", data.getString("SmartFooter"));
            assertEquals(5F, data.getFloat("SmartDefaultValue"), 0F);
            TileHatchStatic replacement = new TileHatchStatic(registry.getById("mmceu:upgrade_bus_normal"));
            replacement.setPos(bus.getPos());
            assertTrue(new HatchContainer(replacement, new InventoryPlayer(null))
                    .status(f.index)
                    .getTagList("BoundMachines", 10)
                    .isEmpty());
            assertEquals(reads, f.reads);
            tile.detach();
            assertTrue(upgrades.status(f.index).getTagList("BoundMachines", 10).isEmpty());
            assertFalse(sensor.status(f.index).hasKey("SmartBoundMachine"));
        }
    }

    @Test
    public void groupControlRoutesItemsAndFluidsTogether() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        assertNull(registry.getById("mmceu:group_input"));
        TileHatchStatic group = new TileHatchStatic(
                com.shiver.mmceu.hatch.behavior.GroupInputBehavior.addTo(HatchSpec.builder("test_group_input")
                                .role(HatchRole.INPUT)
                                .resource(com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM)
                                .resource(com.shiver.mmceu.hatch.resource.BuiltinResources.FLUID)
                                .behavior(StorageBehaviors.items(9, 64))
                                .behavior(StorageBehaviors.fluids(2, 1000, true)))
                        .guiSchema(HatchGuiSchema.itemSlots(9))
                        .build());
        HatchContainer panel = new HatchContainer(group, new InventoryPlayer(null));
        assertEquals(9, panel.itemSlots);
        assertEquals(1000, panel.status().getLong("Capacity1"));
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MachineDefinition def = f.definition;
            StructureBlueprint blueprint = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            TileController tile = new TileController(
                    new MachineDefinition(def.meta, blueprint, def.behavior, def.visual),
                    EnumFacing.NORTH,
                    f.types,
                    new ControllerFixture.Driver());
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return f.getBlockState(x, y, z);
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    return group;
                }
            };
            tile.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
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

    @Test
    public void realSlotsPreserveInPlaceMergesAndPageIndices() {
        HatchSpec spec = HatchSpec.builder("large_bus")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.itemSlots(81))
                .behavior(StorageBehaviors.items(81, 64))
                .build();
        TileHatchStatic tile = new TileHatchStatic(spec);
        HatchContainer panel = new HatchContainer(tile, new InventoryPlayer(null));
        assertEquals(117, panel.inventorySlots.size());
        assertFalse(panel.getSlot(80).isEnabled());
        int[][] page2Coords = new int[27][2];
        for (int i = 0; i < 27; i++) {
            page2Coords[i] = new int[] {8 + (i % 9) * 18, 18 + (i / 9) * 18};
        }
        panel.positionOriginal(page2Coords, 54, 8, 84);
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

    @Test
    public void templateAndDirectionPersistWithoutCreatingInventoryItems() {
        HatchSpec spec = HatchSpec.builder("ghost")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.itemSlots(81))
                .build();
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

    @Test
    public void smartInterfacePreservesFloatPrecisionOverHatchAction() {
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
            java.lang.reflect.Field providersField =
                    net.minecraftforge.common.capabilities.CapabilityManager.class.getDeclaredField("providers");
            providersField.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.IdentityHashMap<String, net.minecraftforge.common.capabilities.Capability<?>> providers =
                    (java.util.IdentityHashMap<String, net.minecraftforge.common.capabilities.Capability<?>>)
                            providersField.get(net.minecraftforge.common.capabilities.CapabilityManager.INSTANCE);
            net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY =
                    (net.minecraftforge.common.capabilities.Capability<
                                    net.minecraftforge.fluids.capability.IFluidHandlerItem>)
                            providers.get(net.minecraftforge.fluids.capability.IFluidHandlerItem.class
                                    .getName()
                                    .intern());
        }
    }

    @Test
    public void waterBucketsFillAndDrainBothKindsOfOrdinaryHatches() throws Exception {
        ensureFluidItemCapability();
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        InventoryPlayer player = new InventoryPlayer(null);
        var emptyBucket = new net.minecraft.item.Item() {
            @Override
            public net.minecraftforge.common.capabilities.ICapabilityProvider initCapabilities(
                    ItemStack stack, NBTTagCompound nbt) {
                return new net.minecraftforge.fluids.capability.wrappers.FluidBucketWrapper(stack) {
                    @Override
                    public net.minecraftforge.fluids.FluidStack getFluid() {
                        return null;
                    }
                };
            }
        };
        for (String id : new String[] {"fluid_input_normal", "fluid_output_normal"}) {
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

    @Test
    public void fluidTankInteractionPreservesStackedContainers() throws Exception {
        ensureFluidItemCapability();
        net.minecraft.item.Item testCell = new net.minecraft.item.Item() {
            @Override
            public net.minecraftforge.common.capabilities.ICapabilityProvider initCapabilities(
                    ItemStack stack, net.minecraft.nbt.NBTTagCompound nbt) {
                return new net.minecraftforge.fluids.capability.templates.FluidHandlerItemStack(stack, 1000);
            }
        };
        com.shiver.mmceu.hatch.storage.FlatFluidStorage tank =
                new com.shiver.mmceu.hatch.storage.FlatFluidStorage(new int[] {4000}, false);
        tank.fill(new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER, 1000), true);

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
        assertFalse(
                "Filled cell must be stowed in inventory without deleting the remaining 15 cells", stowed.isEmpty());
        assertEquals(1, stowed.getCount());
        assertEquals(1000, net.minecraftforge.fluids.FluidUtil.getFluidContained(stowed).amount);

        inv.setItemStack(stowed.copy());
        assertTrue(HatchContainer.interactFluidTank(tank, inv, null));
        assertEquals(1000, tank.getTankDirect(0).amount);
        assertSame(testCell, inv.getItemStack().getItem());
        assertEquals(1, inv.getItemStack().getCount());
        assertNull(net.minecraftforge.fluids.FluidUtil.getFluidContained(inv.getItemStack()));
    }

    @Test
    public void gasHatchAndPatternProviderStatusSyncWithoutLoaderNpeAndBeyond18CachedStacks() {
        com.shiver.mmceu.core.registry.ResourceTypeRegistry types =
                new com.shiver.mmceu.core.registry.ResourceTypeRegistry();
        com.shiver.mmceu.hatch.resource.BuiltinResources.registerAll(types);
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerResources(types);
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerHatches(registry);
        com.shiver.mmceu.compat.ae2.AE2CompatPlugin ae2 = new com.shiver.mmceu.compat.ae2.AE2CompatPlugin();
        ae2.registerResources(types);
        ae2.registerHatches(registry);

        mekanism.api.gas.Gas h2 = mekanism.api.gas.GasRegistry.getGas("mmceu_gui_h2");
        if (h2 == null) {
            h2 = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_gui_h2", 0xFFFFFF));
        }

        com.shiver.mmceu.hatch.TileHatchTickable meGas =
                new com.shiver.mmceu.hatch.TileHatchTickable(registry.getById("mmceu:me_gas_input"));
        meGas.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class)
                .fill(h2, 500, true);
        meGas.behavior(com.shiver.mmceu.compat.ae2.bus.MEGasTransferBehavior.class)
                .setGasFilter(0, new mekanism.api.gas.GasStack(h2, 16000));
        HatchContainer gasContainer = new HatchContainer(meGas, new InventoryPlayer(null));
        assertEquals("mmceu_gui_h2", gasContainer.syncedData().getString("Gas0"));
        assertEquals(500L, gasContainer.syncedData().getLong("Amount0"));
        assertEquals("mmceu_gui_h2", gasContainer.syncedData().getString("GasFilter0"));

        TileHatchStatic provider = new TileHatchStatic(registry.getById("mmceu:me_pattern_provider"));
        com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable table = provider.behavior(
                        com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior.class)
                .table();
        for (int i = 0; i < 24; i++) {
            table.sharedItems().setStackInSlot(i, new ItemStack(Items.IRON_INGOT, i + 1));
        }
        HatchContainer providerContainer = new HatchContainer(provider, new InventoryPlayer(null));
        assertEquals(
                24, providerContainer.syncedData().getTagList("CachedItems", 10).tagCount());
    }

    @Test
    public void typedHatchActionsAndCustomBehaviorGuiHooksWorkWithoutModifyingContainer() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);

        TileHatchStatic parallel = new TileHatchStatic(registry.getById("mmceu:parallel_controller_normal"));
        HatchContainer parallelPanel = new HatchContainer(parallel, new InventoryPlayer(null));
        parallelPanel.change(HatchAction.Kind.SET_PARALLEL, 0, 3, ItemStack.EMPTY);
        assertEquals(3, parallelPanel.status().getInteger("Parallel"));

        TileHatchStatic smart = new TileHatchStatic(registry.getById("mmceu:smart_interface"));
        HatchContainer smartPanel = new HatchContainer(smart, new InventoryPlayer(null));
        smartPanel.change(HatchAction.Kind.SET_GROUP_ID, 0, 11, ItemStack.EMPTY);
        smartPanel.change(HatchAction.Kind.SET_GROUP_ISOLATED, 0, 1, ItemStack.EMPTY);
        smartPanel.change(HatchAction.Kind.SET_SMART_VALUE, 0, Float.floatToRawIntBits(7.25f), ItemStack.EMPTY);
        NBTTagCompound smartStatus = smartPanel.status();
        assertEquals(11, smartStatus.getInteger("GroupId"));
        assertTrue(smartStatus.getBoolean("GroupIsolated"));
        assertEquals(7.25, smartStatus.getDouble("SmartValue"), 1e-5);

        for (HatchAction packet : new HatchAction[] {
            HatchAction.setParallel(4, 3),
            HatchAction.setGroupId(4, 11),
            HatchAction.setGroupIsolated(4, true),
            HatchAction.setSmartValue(4, 7.25f),
            HatchAction.interactTank(4),
            HatchAction.scrollTank(4, 2, -10)
        }) {
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            try {
                packet.toBytes(wire);
                HatchAction decoded = new HatchAction();
                decoded.fromBytes(wire);
            } finally {
                wire.release();
            }
        }

        final int[] customValue = {5};
        HatchSpec customSpec = HatchSpec.builder("custom_gui_behavior")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.singleBarWithHeader())
                .behavior(() -> new com.shiver.mmceu.api.hatch.HatchBehavior() {
                    @Override
                    public void appendGuiStatus(com.shiver.mmceu.api.hatch.HatchContext ctx, NBTTagCompound tag) {
                        tag.setInteger("CustomLevel", customValue[0]);
                    }

                    @Override
                    public boolean handleGuiAction(
                            com.shiver.mmceu.api.hatch.HatchContext ctx,
                            net.minecraft.entity.player.EntityPlayerMP player,
                            com.shiver.mmceu.api.hatch.HatchGuiAction action) {
                        if (action.type() == com.shiver.mmceu.api.hatch.HatchGuiAction.Type.SET_PARALLEL) {
                            customValue[0] = action.amount();
                            return true;
                        }
                        return false;
                    }
                })
                .build();
        HatchContainer customPanel = new HatchContainer(new TileHatchStatic(customSpec), new InventoryPlayer(null));
        assertEquals(5, customPanel.status().getInteger("CustomLevel"));
        customPanel.change(HatchAction.Kind.SET_PARALLEL, 0, 42, ItemStack.EMPTY);
        assertEquals(42, customPanel.status().getInteger("CustomLevel"));
    }

    @Test
    public void multiStorageGuiStatusKeepsPrimaryTankAndGasGaugeAndSingleTankInteract() {
        final int[] interactCalls = {0, 0};
        HatchSpec multiFluid = HatchSpec.builder("multi_fluid_primary")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.singleFluidTank())
                .behavior(StorageBehaviors.fluids(1, 1000, true))
                .behavior(StorageBehaviors.fluids(1, 9000, true).internalOnly())
                .behavior(() -> new com.shiver.mmceu.api.hatch.HatchBehavior() {
                    @Override
                    public boolean handleGuiAction(
                            com.shiver.mmceu.api.hatch.HatchContext ctx,
                            net.minecraft.entity.player.EntityPlayerMP player,
                            com.shiver.mmceu.api.hatch.HatchGuiAction action) {
                        if (action.type() == com.shiver.mmceu.api.hatch.HatchGuiAction.Type.TANK_INTERACT) {
                            interactCalls[0]++;
                            return true;
                        }
                        return false;
                    }
                })
                .behavior(() -> new com.shiver.mmceu.api.hatch.HatchBehavior() {
                    @Override
                    public boolean handleGuiAction(
                            com.shiver.mmceu.api.hatch.HatchContext ctx,
                            net.minecraft.entity.player.EntityPlayerMP player,
                            com.shiver.mmceu.api.hatch.HatchGuiAction action) {
                        if (action.type() == com.shiver.mmceu.api.hatch.HatchGuiAction.Type.TANK_INTERACT) {
                            interactCalls[1]++;
                            return true;
                        }
                        return false;
                    }
                })
                .build();
        TileHatchStatic multiTile = new TileHatchStatic(multiFluid);
        HatchContainer multiPanel = new HatchContainer(multiTile, new InventoryPlayer(null));
        NBTTagCompound multiStatus = multiPanel.status();
        assertEquals(1000L, multiStatus.getLong("Capacity0"));
        multiPanel.change(HatchAction.Kind.TANK_INTERACT, 0, 0, ItemStack.EMPTY);
        assertEquals(1, interactCalls[0]);
        assertEquals(0, interactCalls[1]);

        mekanism.api.gas.Gas o2 = mekanism.api.gas.GasRegistry.getGas("mmceu_gauge_o2");
        if (o2 == null) {
            o2 = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_gauge_o2", 0xDDEEFF));
        }
        HatchSpec gasGaugeSpec = HatchSpec.builder("gas_header_bar")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.singleBarWithHeader())
                .behavior(com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin.gasStorage(1, 4000, true))
                .build();
        TileHatchStatic gasTile = new TileHatchStatic(gasGaugeSpec);
        gasTile.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class)
                .fill(o2, 750, true);
        NBTTagCompound gasStatus = new HatchContainer(gasTile, new InventoryPlayer(null)).status();
        assertEquals(750L, gasStatus.getLong("Amount"));
        assertEquals(4000L, gasStatus.getLong("Capacity"));
        assertEquals("mmceu_gauge_o2", gasStatus.getString("Unit"));
        assertEquals("mmceu_gauge_o2", gasStatus.getString("Gas0"));
        assertEquals(750L, gasStatus.getLong("Amount0"));
        assertEquals(4000L, gasStatus.getLong("Capacity0"));

        HatchSpec gasBeforeFluidSpec = HatchSpec.builder("gas_before_fluid")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.singleFluidTank())
                .behavior(com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin.gasStorage(1, 4000, true))
                .behavior(StorageBehaviors.fluids(1, 1000, true))
                .build();
        TileHatchStatic gasBeforeFluid = new TileHatchStatic(gasBeforeFluidSpec);
        gasBeforeFluid
                .findStorageHandler(com.shiver.mmceu.hatch.storage.FlatFluidStorage.class)
                .fill(
                        new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER, 1000),
                        true);
        NBTTagCompound fluidStatus = new HatchContainer(gasBeforeFluid, new InventoryPlayer(null)).status();
        assertEquals("water", fluidStatus.getString("Fluid0"));
        assertEquals(1000L, fluidStatus.getLong("Amount0"));
        assertEquals(1000L, fluidStatus.getLong("Capacity0"));
    }

    @Test
    public void filterChangesAndReloadInvalidateCachedTemplatesAndLimits() {
        var tile = new TileHatchStatic(HatchSpec.builder("filter_cache")
                .role(HatchRole.INPUT)
                .guiSchema(HatchGuiSchema.itemSlots(9))
                .build());
        var item = new ItemStack(Items.IRON_INGOT);
        var tag = new NBTTagCompound();
        tag.setString("kind", "a");
        item.setTagCompound(tag);
        var expected = item.copy();
        tile.setFilter(8, item, 7);
        tag.setString("kind", "b");
        assertEquals(7, tile.filterLimit(8, expected));
        assertFalse(tile.acceptsFilter(8, item));
        tile.updateFilterTarget(8, 12);
        var saved = tile.writeToNBT(new NBTTagCompound());
        assertEquals(12, tile.filterLimit(8, expected));
        assertEquals(12, saved.getCompoundTag("Filters").getCompoundTag("8").getInteger("Target"));
        tile.setFilter(8, item, 3);
        assertEquals(0, tile.filterLimit(8, expected));
        assertEquals(3, tile.filterLimit(8, item));
        tile.readFromNBT(saved);
        assertEquals(12, tile.filterLimit(8, expected));
        assertFalse(tile.acceptsFilter(8, item));
        tile.setFilter(8, ItemStack.EMPTY, 0);
        assertEquals(Integer.MAX_VALUE, tile.filterLimit(8, item));
        tile.readFromNBT(saved);
        assertEquals(12, tile.filterLimit(8, expected));
        saved.removeTag("Filters");
        tile.readFromNBT(saved);
        assertEquals(Integer.MAX_VALUE, tile.filterLimit(8, item));
    }
}
