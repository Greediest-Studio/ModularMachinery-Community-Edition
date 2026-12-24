package com.shiver.mmceu.hatch.builtin;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.RedstoneBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;

import java.util.Locale;

/** Passive by default. Attach AutoIOBehavior explicitly for active transfers. */
public final class BuiltinHatches {
    private BuiltinHatches() {}

    public static void registerAll(HatchRegistry registry) {
        family(registry, HatchTier.TINY,           1,    100,     2048,    128);
        family(registry, HatchTier.SMALL,          4,    400,     4096,    512);
        family(registry, HatchTier.NORMAL,         6,   1000,     8192,    512);
        family(registry, HatchTier.REINFORCED,     9,   2000,    16384,   2048);
        family(registry, HatchTier.BIG,           12,   4500,    32768,   8192);
        family(registry, HatchTier.HUGE,          16,   8000,   131072,  32768);
        family(registry, HatchTier.LUDICROUS,     32,  16000,   524288, 131072);
        family(registry, HatchTier.ULTIMATE,      54,  32000,  2097152, 131072);
        family(registry, HatchTier.INSANE,        81,  64000,  8388608, 524288);

        registry.register(HatchSpec.builder("parallel_controller").role(HatchRole.CONTROL).tier(HatchTier.NORMAL)
                .behavior(new ParallelBehavior(64)).guiSchema(HatchGuiSchema.parallelControl()).build());
        registry.register(HatchSpec.builder("upgrade_bus").role(HatchRole.CONTROL).tier(HatchTier.NORMAL)
                .behavior(new UpgradeBehavior(4)).guiSchema(HatchGuiSchema.upgradeBus(4)).build());
        registry.register(HatchSpec.builder("smart_interface").role(HatchRole.CONTROL).tier(HatchTier.NORMAL)
                .behavior(SmartInterfaceBehavior::new).guiSchema(HatchGuiSchema.smartInterface()).build());
        HatchGuiSchema group = HatchGuiSchema.groupInput();
        registry.register(HatchSpec.builder("group_input").role(HatchRole.INPUT).tier(HatchTier.NORMAL)
                .resource(BuiltinResources.ITEM).resource(BuiltinResources.FLUID)
                .behavior(StorageBehaviors.items(group.filterCount(), 64))
                .behavior(StorageBehaviors.fluids(group.groupTankCount(), 1000, true))
                .behavior(GroupInputBehavior::new).guiSchema(group).build());
    }

    private static void family(HatchRegistry registry, HatchTier tier, int slots, int tank, long energy, long rate) {
        for (HatchRole role : new HatchRole[]{HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = "_" + role.name().toLowerCase(Locale.ROOT) + "_" + tier.getName();
            registry.register(HatchSpec.builder("item" + suffix).role(role).tier(tier).resource(BuiltinResources.ITEM)
                    .behavior(StorageBehaviors.items(slots, 64)).guiSchema(HatchGuiSchema.itemSlots(slots)).build());
            registry.register(HatchSpec.builder("fluid" + suffix).role(role).tier(tier).resource(BuiltinResources.FLUID)
                    .behavior(StorageBehaviors.fluids(1, tank, true)).guiSchema(HatchGuiSchema.singleFluidTank()).build());
            registry.register(HatchSpec.builder("energy" + suffix).role(role).tier(tier).resource(BuiltinResources.ENERGY)
                    .behavior(StorageBehaviors.energy(energy, rate, rate)).behavior(RedstoneBehavior::new)
                    .guiSchema(HatchGuiSchema.energyBar()).build());
        }
    }
}
