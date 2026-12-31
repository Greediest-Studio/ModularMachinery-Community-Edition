package com.shiver.mmceu.hatch.behavior;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.TileHatchTickable;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.config.Configuration;
import org.junit.Test;

public class MaintenanceBehaviorTest {
    @Test
    public void rollsEachWorkingToolAgainstAccumulatedWearAndRestoresItsState() {
        Bootstrap.register();
        var previous = MMCEUConfig.current;
        try {
            MMCEUConfig.current = new MMCEUConfig(new Configuration());
            var config = MMCEUConfig.current.maintenance;
            config.baseDamagePerRecipe = .125;
            config.maintenanceItems =
                    new String[] {"minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:diamond"};
            var spec = HatchSpec.builder("maintenance_hatch")
                    .behavior(() -> new MaintenanceBehavior(false))
                    .build();
            var tile = new TileHatchTickable(spec);
            var service = tile.behavior(MaintenanceBehavior.class);
            assertTrue(service.requiredTools().isEmpty());
            var random = new java.util.Random(0) {
                final float[] rolls = {.25f, .3f, .9f, .2f, .5f, .49f, .6f};
                int next;

                @Override
                public float nextFloat() {
                    return rolls[next++];
                }
            };
            service.completed(0, random);
            service.completed(2, random);
            assertEquals(.25f, service.damage(), 0);
            assertFalse(service.needsMaintenance());
            service.completed(2, random);
            assertEquals(.5f, service.damage(), 0);
            assertEquals(2, service.requiredTools().size());
            var tag = new NBTTagCompound();
            service.writeToNbt(tile, tag);
            assertTrue(tag.getBoolean("maintenanceNeeded0"));
            assertFalse(tag.getBoolean("maintenanceNeeded1"));
            assertTrue(tag.getBoolean("maintenanceNeeded2"));
            var restored = new TileHatchTickable(spec);
            var loaded = restored.behavior(MaintenanceBehavior.class);
            loaded.readFromNbt(restored, tag);
            assertEquals(service.requiredTools(), loaded.requiredTools());
            assertEquals(.5f, loaded.damage(), 0);
            loaded.completed(2, random);
            assertEquals(3, loaded.requiredTools().size());
        } finally {
            MMCEUConfig.current = previous;
        }
    }
}
