package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.init.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class HatchJsonLoaderTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @BeforeClass public static void init() { Bootstrap.register(); }

    private static String json(String value) { return value.replace('\'', '"'); }
    private final HatchRegistry registry = new HatchRegistry();
    private HatchSpec load(String value) { return HatchJsonLoader.load(new StringReader(json(value)), registry); }

    @Test
    public void readerCreatesCorrectLayoutsLimitsRolesAndTickPolicy() {
        HatchSpec item = load("{'id':'modularmagic:test','role':'input','resource':'item','tier':'big',"
                + "'color':'#CAFEB0','slots':11,'maxStack':512,'autoIOInterval':5}");
        assertSame(item, registry.getById("mmceu:test"));
        assertEquals(HatchRole.INPUT, item.role());
        assertEquals(HatchTier.BIG, item.tier());
        assertEquals(0xcafeb0, item.color());
        assertEquals(11, item.guiSchema().count());
        assertTrue(item.requiresTick());
        TileHatch a = new TileHatchTickable(item);
        assertEquals(5, a.behavior(AutoIOBehavior.class).interval());
        FlatItemStorage inventory = (FlatItemStorage) a.behavior(StorageBehavior.class).handler();
        assertEquals(512, inventory.getSlotLimit(10));
        HatchSpec fluid = load("{'id':'tank','role':'output','resource':'mmceu:fluid','capacity':12000,"
                + "'tanks':3,'oneFluidOneSlot':true,'colorable':false}");
        assertFalse(fluid.requiresTick());
        assertFalse(fluid.colorable());
        assertSame(BuiltinResources.FLUID, fluid.resource());
        FlatFluidStorage tanks = (FlatFluidStorage) new TileHatchStatic(fluid).behavior(StorageBehavior.class).handler();
        assertTrue(tanks.isOneFluidOneSlot());
        assertEquals(3, tanks.getTankCount());
        assertEquals(12000, tanks.getTankCapacity(2));
        HatchSpec energy = load("{'id':'cell','role':'output','type':'energy','capacity':5000000000,"
                + "'transferRate':500,'maxReceive':600,'autoIOInterval':20}");
        assertTrue(energy.requiresTick());
        LongEnergyStorage power = (LongEnergyStorage) new TileHatchTickable(energy).behavior(StorageBehavior.class).handler();
        assertEquals(5_000_000_000L, power.getCapacityLong());
        assertEquals(600, power.receiveEnergyLong(700, false));
        assertEquals(500, power.extractEnergyLong(700, false));
    }

    private void invalid(String field, String json) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> load(json));
        assertTrue(error.getMessage(), error.getMessage().contains("$." + field));
    }

    @Test
    public void validationReportsSpecificPathIncludingAliasCollision() {
        invalid("id", "{}");
        invalid("role", "{'id':'a','resource':'item'}");
        invalid("resource", "{'id':'a','role':'input','resource':'magic'}");
        invalid("capacity", "{'id':'a','role':'input','resource':'energy','capacity':-5}");
        invalid("capacity", "{'id':'a','role':'input','resource':'fluid','capacity':2147483648}");
        invalid("slots", "{'id':'a','role':'input','resource':'item'}");
        invalid("slots", "{'id':'a','role':'input','resource':'item','slots':1.5}");
        invalid("color", "{'id':'a','role':'input','resource':'item','slots':1,'color':'#QQQQQQ'}");
        invalid("autoIOInterval", "{'id':'a','role':'input','resource':'item','slots':1,'autoIOInterval':0}");
        invalid("autoIOInterval", "{'id':'a','role':'hybrid','resource':'item','slots':1,'autoIOInterval':4}");
        assertThrows(IllegalArgumentException.class, () -> load("{"));
        load("{'id':'a','role':'output','resource':'item','slots':1}");
        invalid("id", "{'id':'modularmachinery:a','role':'input','resource':'item','slots':2}");
        assertEquals(1, registry.size());
    }

    @Test
    public void directoryLoadsInOrderWithoutPartialPublicationOnError() throws Exception {
        Path dir = temp.newFolder("hatches").toPath();
        Files.writeString(dir.resolve("b.json"), json("{'id':'a','role':'input','resource':'energy','capacity':100}"));
        Files.writeString(dir.resolve("a.json"), json("{'id':'b','role':'output','resource':'item','slots':2}"));
        Files.writeString(dir.resolve("readme.txt"), "ignored");
        Files.writeString(dir.resolve("bad.json"), json("{'id':'c','role':'input','resource':'fluid'}"));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> HatchJsonLoader.load(dir, registry));
        assertTrue(error.getMessage().contains("bad.json $.capacity"));
        assertEquals(0, registry.size());
        Files.writeString(dir.resolve("bad.json"), json("{'id':'c','role':'input','resource':'fluid','capacity':20}"));
        assertEquals(3, HatchJsonLoader.load(dir, registry));
        assertEquals("b", registry.all().iterator().next().id().getPath());
        assertThrows(IllegalArgumentException.class, () -> HatchJsonLoader.load(dir.resolve("a.json"), registry));
    }
}
