package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.hatch.HatchJsonLoader;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.MachineDefinition;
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
        assertEquals(58, registry.size());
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

    @Test public void jsonAndLiveDirectionChangesRefreshTheControllerIndex() {
        HatchSpec spec = HatchJsonLoader.parse(new java.io.StringReader(
                "{id:'custom_bus',role:'INPUT',resource:'item',slots:81}"));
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
        HatchSpec spec = HatchJsonLoader.parse(new java.io.StringReader(
                "{id:'large_bus',role:'INPUT',resource:'item',slots:81}"));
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
}
