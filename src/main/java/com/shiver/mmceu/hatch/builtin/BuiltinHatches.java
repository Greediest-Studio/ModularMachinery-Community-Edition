package com.shiver.mmceu.hatch.builtin;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelEqualizerBehavior;
import com.shiver.mmceu.hatch.behavior.RedstoneBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import java.util.Locale;

public final class BuiltinHatches {
    private BuiltinHatches() {}

    public static void registerAll(HatchRegistry registry) {
        family(registry, HatchTier.TINY, 1, 100, 2048, 128);
        family(registry, HatchTier.SMALL, 4, 400, 4096, 512);
        family(registry, HatchTier.NORMAL, 6, 1000, 8192, 512);
        family(registry, HatchTier.REINFORCED, 9, 2000, 16384, 2048);
        family(registry, HatchTier.BIG, 12, 4500, 32768, 8192);
        family(registry, HatchTier.HUGE, 16, 8000, 131072, 32768);
        family(registry, HatchTier.LUDICROUS, 32, 16000, 524288, 131072);
        family(registry, HatchTier.ULTIMATE, 54, 32000, 2097152, 131072);
        family(registry, HatchTier.INSANE, 81, 64000, 8388608, 524288);

        parallelTier(registry, "", HatchTier.NORMAL, 64);
        parallelTier(registry, "normal", HatchTier.NORMAL, 4);
        parallelTier(registry, "reinforced", HatchTier.REINFORCED, 16);
        parallelTier(registry, "elite", HatchTier.BIG, 64);
        parallelTier(registry, "super", HatchTier.HUGE, 256);
        parallelTier(registry, "ultimate", HatchTier.ULTIMATE, 1024);
        registry.register(HatchSpec.builder("parallel_equalizer_hatch")
                .role(HatchRole.CONTROL)
                .tier(HatchTier.NORMAL)
                .behavior(ParallelEqualizerBehavior::new)
                .tooltip("tile.mmceu.parallel_equalizer_hatch.tip")
                .guiSchema(HatchGuiSchema.none())
                .build());

        upgradeTier(registry, "", HatchTier.NORMAL, 4);
        upgradeTier(registry, "normal", HatchTier.NORMAL, 3);
        upgradeTier(registry, "reinforced", HatchTier.REINFORCED, 6);
        upgradeTier(registry, "elite", HatchTier.BIG, 9);
        upgradeTier(registry, "super", HatchTier.HUGE, 12);
        upgradeTier(registry, "ultimate", HatchTier.ULTIMATE, 18);

        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("smart_interface")
                        .role(HatchRole.CONTROL)
                        .tier(HatchTier.NORMAL)
                        .behavior(SmartInterfaceBehavior::new))
                .guiSchema(HatchGuiSchema.smartInterface())
                .build());
        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("smart_interface_string")
                        .role(HatchRole.CONTROL)
                        .tier(HatchTier.NORMAL)
                        .behavior(() -> new SmartInterfaceBehavior(SmartInterfaceBehavior.ValueMode.STRING)))
                .guiSchema(HatchGuiSchema.smartInterface())
                .build());
        HatchGuiSchema group = HatchGuiSchema.groupInput();
        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("group_input")
                        .role(HatchRole.INPUT)
                        .tier(HatchTier.NORMAL)
                        .resource(BuiltinResources.ITEM)
                        .resource(BuiltinResources.FLUID)
                        .behavior(StorageBehaviors.items(group.filterCount(), 64))
                        .behavior(StorageBehaviors.fluids(group.groupTankCount(), 1000, true)))
                .guiSchema(group)
                .build());
    }

    private static void parallelTier(HatchRegistry registry, String name, HatchTier tier, int maxParallel) {
        registry.register(HatchSpec.builder(name.isEmpty() ? "parallel_controller" : "parallel_controller_" + name)
                .role(HatchRole.CONTROL)
                .tier(tier)
                .behavior(new ParallelBehavior(maxParallel))
                .tooltip("tile.mmceu.blockparallelcontroller.tip", maxParallel)
                .guiSchema(HatchGuiSchema.parallelControl())
                .build());
    }

    private static void upgradeTier(HatchRegistry registry, String name, HatchTier tier, int slots) {
        registry.register(HatchSpec.builder(name.isEmpty() ? "upgrade_bus" : "upgrade_bus_" + name)
                .role(HatchRole.CONTROL)
                .tier(tier)
                .behavior(UpgradeBehavior.upgradeBus(slots))
                .tooltip("tile.mmceu.blockupgradebus.tip", slots)
                .guiSchema(HatchGuiSchema.upgradeBus(slots))
                .build());
    }

    private static void family(HatchRegistry registry, HatchTier tier, int slots, int tank, long energy, long rate) {
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = "_" + role.name().toLowerCase(Locale.ROOT) + "_" + tier.getName();
            HatchSpec.Builder itemBuilder = HatchSpec.builder("item" + suffix)
                    .role(role)
                    .tier(tier)
                    .resource(BuiltinResources.ITEM)
                    .behavior(StorageBehaviors.items(slots, 64))
                    .guiSchema(HatchGuiSchema.itemSlots(slots));
            if (slots == 1) {
                itemBuilder.tooltip("tooltip.itembus.slot");
            } else {
                itemBuilder.tooltip("tooltip.itembus.slots", slots);
            }
            HatchSpec.Builder fluidBuilder = HatchSpec.builder("fluid" + suffix)
                    .role(role)
                    .tier(tier)
                    .resource(BuiltinResources.FLUID)
                    .behavior(StorageBehaviors.fluids(1, tank, true))
                    .tooltip("tooltip.fluidhatch.tank.info", tank)
                    .guiSchema(HatchGuiSchema.singleFluidTank());
            HatchSpec.Builder energyBuilder = HatchSpec.builder("energy" + suffix)
                    .role(role)
                    .tier(tier)
                    .resource(BuiltinResources.ENERGY)
                    .behavior(StorageBehaviors.energy(energy, rate, rate))
                    .tooltip("tooltip.energyhatch.storage", energy)
                    .tooltip(
                            role == HatchRole.INPUT
                                    ? "tooltip.energyhatch.in.accept"
                                    : "tooltip.energyhatch.out.transfer",
                            rate)
                    .behavior(RedstoneBehavior::new)
                    .guiSchema(HatchGuiSchema.energyBar());
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(itemBuilder);
                GroupInputBehavior.addTo(fluidBuilder);
            } else {
                itemBuilder.behavior(AutoIOBehavior.configuredItemPush());
                energyBuilder.behavior(AutoIOBehavior.configuredEnergyPush());
            }
            registry.register(itemBuilder.build());
            registry.register(fluidBuilder.build());
            registry.register(energyBuilder.build());
        }
    }
}
