package com.shiver.mmceu.machine;

import static org.junit.Assert.*;

import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class ControllerGeoModelTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void oldSaveDefaultsOnAndHiddenModelsKeepTheirConfigurationUntilReenabled() {
        for (int slots : new int[] {1, 4}) {
            try (ControllerFixture fixture = new ControllerFixture(1, slots, 0)) {
                MachineDefinition base = fixture.definition;
                ResourceLocation id = new ResourceLocation("mmceu:forge");
                MachineDefinition spec = new MachineDefinition(
                        base.meta, base.blueprint, base.behavior, new MachineVisualSpec(id, true, null, 0));
                TileController tile =
                        new TileController(spec, EnumFacing.NORTH, fixture.types, new ControllerFixture.Driver());
                TileController restored =
                        new TileController(spec, EnumFacing.NORTH, fixture.types, new ControllerFixture.Driver());
                assertTrue(tile.modelEnabled());
                tile.setModelEnabled(false);
                NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
                restored.readFromNBT(saved);
                assertFalse(restored.modelEnabled());
                assertEquals(id, restored.structure().definition.visual.modelId);
                saved.removeTag("ModelDisabled");
                restored.readFromNBT(saved);
                assertTrue(restored.modelEnabled());
                restored.toggleModel();
                assertFalse(restored.modelEnabled());
                tile.handleUpdateTag(restored.writeToNBT(new NBTTagCompound()));
                assertFalse(tile.modelEnabled());
                restored.toggleModel();
                tile.handleUpdateTag(restored.writeToNBT(new NBTTagCompound()));
                assertTrue(tile.modelEnabled());
                assertSame(spec, tile.structure().definition);
            }
        }
    }

    @Test
    public void unchangedVisibilityDoesNotResync() {
        class Counter extends ControllerSync {
            int changes;

            @Override
            protected void syncVisual() {
                changes++;
            }
        }
        Counter counter = new Counter();
        counter.setModelEnabled(false);
        counter.setModelEnabled(false);
        assertEquals(1, counter.changes);
        counter.setModelEnabled(true);
        assertEquals(2, counter.changes);
    }
}
