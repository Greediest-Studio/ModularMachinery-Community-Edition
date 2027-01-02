package com.shiver.mmceu.hatch.builtin;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.behavior.EnvironmentDetectorBehavior;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.LiquidEnergizerBehavior;
import com.shiver.mmceu.hatch.behavior.MaintenanceBehavior;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelEqualizerBehavior;
import com.shiver.mmceu.hatch.behavior.ProcessingBehavior;
import com.shiver.mmceu.hatch.behavior.RedstoneBehavior;
import com.shiver.mmceu.hatch.behavior.SelfCycleBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import java.math.BigDecimal;
import java.util.Locale;
import net.minecraft.util.text.TextFormatting;

public final class BuiltinHatches {
    private BuiltinHatches() {}

    public static void registerAll(HatchRegistry registry) {
        MMCEUConfig.HatchConfig cfg = MMCEUConfig.current.hatches;

        for (HatchTier tier : MMCEUConfig.HatchConfig.ITEM_TIERS) {
            itemFamily(registry, tier, cfg.itemBusSlots(tier));
        }
        for (HatchTier tier : MMCEUConfig.HatchConfig.FLUID_TIERS) {
            fluidFamily(registry, tier, cfg.fluidHatchSize(tier));
        }
        for (HatchTier tier : MMCEUConfig.HatchConfig.ENERGY_TIERS) {
            energyFamily(registry, tier, cfg.energyHatchSize(tier), cfg.energyHatchLimit(tier));
        }

        var processing = MMCEUConfig.current.processing;
        String fuel = "liquid_energizer_hatch";
        registry.register(HatchSpec.builder(fuel + "_vacuum")
                .tier(HatchTier.VACUUM)
                .translucent(true)
                .fixedRole()
                .internalEnergy()
                .strength(2, 10)
                .model(fuel, "size=vacuum", fuel + "_vacuum")
                .noComparator()
                .resource(BuiltinResources.ENERGY)
                .behavior(StorageBehaviors.energy(processing.energyCapacity, 0, processing.energyCapacity)
                        .internalOnly())
                .behavior(() -> new LiquidEnergizerBehavior(processing))
                .guiSchema(HatchGuiSchema.energyBar())
                .guiFactoryKey(fuel)
                .tooltip("tile.mmceu.liquid_energizer_hatch.tip.fluid_capacity", processing.fluidCapacity)
                .tooltip("tile.mmceu.liquid_energizer_hatch.tip.energy_capacity", processing.energyCapacity)
                .tooltip("tile.mmceu.liquid_energizer_hatch.tip.conversion")
                .build());
        registry.register(selfCycle(false).build());
        for (int tier = 0; tier < 6; tier++) {
            processingTier(registry, tier, false);
            processingTier(registry, tier, true);
        }
        for (boolean automatic : new boolean[] {false, true}) {
            String id = automatic ? "auto_maintenance_hatch" : "maintenance_hatch";
            registry.register(HatchSpec.builder(id)
                    .role(HatchRole.CONTROL)
                    .indicator(HatchSpec.Indicator.NEEDS_MAINTENANCE)
                    .model(id, "facing=north,needs_maintenance=false", id)
                    .behavior(() -> new MaintenanceBehavior(automatic))
                    .build());
        }
        for (MufflerBehavior.Size size : MufflerBehavior.Size.values()) {
            if (size != MufflerBehavior.Size.ME) {
                registry.register(
                        muffler(size).behavior(() -> new MufflerBehavior(size)).build());
            }
        }

        parallelTier(registry, "normal", HatchTier.NORMAL, Math.max(1, cfg.parallelNormal));
        parallelTier(registry, "tier_8", HatchTier.NORMAL, 8);
        parallelTier(registry, "reinforced", HatchTier.REINFORCED, Math.max(1, cfg.parallelReinforced));
        parallelTier(registry, "tier_32", HatchTier.REINFORCED, 32);
        parallelTier(registry, "elite", HatchTier.BIG, Math.max(1, cfg.parallelElite));
        parallelTier(registry, "tier_128", HatchTier.BIG, 128);
        parallelTier(registry, "super", HatchTier.HUGE, Math.max(1, cfg.parallelSuper));
        parallelTier(registry, "tier_512", HatchTier.HUGE, 512);
        parallelTier(registry, "ultimate", HatchTier.ULTIMATE, Math.max(1, cfg.parallelUltimate));
        parallelTier(registry, "tier_2048", HatchTier.ULTIMATE, 2048);
        registry.register(HatchSpec.builder("parallel_equalizer_hatch")
                .role(HatchRole.CONTROL)
                .tier(HatchTier.NORMAL)
                .model("parallel_equalizer_hatch")
                .behavior(ParallelEqualizerBehavior::new)
                .tooltip("tile.mmceu.parallel_equalizer_hatch.tip")
                .guiSchema(HatchGuiSchema.none())
                .build());

        upgradeTier(registry, "normal", HatchTier.NORMAL, Math.max(1, Math.min(18, cfg.upgradeNormal)));
        upgradeTier(registry, "reinforced", HatchTier.REINFORCED, Math.max(1, Math.min(18, cfg.upgradeReinforced)));
        upgradeTier(registry, "elite", HatchTier.BIG, Math.max(1, Math.min(18, cfg.upgradeElite)));
        upgradeTier(registry, "super", HatchTier.HUGE, Math.max(1, Math.min(18, cfg.upgradeSuper)));
        upgradeTier(registry, "ultimate", HatchTier.ULTIMATE, Math.max(1, Math.min(18, cfg.upgradeUltimate)));

        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("smart_interface")
                        .role(HatchRole.CONTROL)
                        .tier(HatchTier.NORMAL)
                        .model("blocksmartinterface", "type=number", "blocksmartinterface_number")
                        .behavior(SmartInterfaceBehavior::new))
                .guiSchema(HatchGuiSchema.smartInterface())
                .build());

        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("biome_input")
                        .role(HatchRole.INPUT)
                        .fixedRole()
                        .resource(BuiltinResources.BIOME)
                        .model("blockbiomeproviderinput")
                        .behavior(() -> new EnvironmentDetectorBehavior.BiomeBehavior(false)))
                .guiSchema(HatchGuiSchema.none())
                .build());
        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("configurable_biome_input")
                        .role(HatchRole.INPUT)
                        .fixedRole()
                        .resource(BuiltinResources.BIOME)
                        .model("configurable_biome_provider")
                        .behavior(() -> new EnvironmentDetectorBehavior.BiomeBehavior(true)))
                .guiSchema(HatchGuiSchema.none())
                .build());
        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("dimension_input")
                        .role(HatchRole.INPUT)
                        .fixedRole()
                        .resource(BuiltinResources.DIMENSION)
                        .model("blockdimensionproviderinput")
                        .behavior(() -> new EnvironmentDetectorBehavior.DimensionBehavior(false)))
                .guiSchema(HatchGuiSchema.none())
                .build());
        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("configurable_dimension_input")
                        .role(HatchRole.INPUT)
                        .fixedRole()
                        .resource(BuiltinResources.DIMENSION)
                        .model("configurable_dimension_provider")
                        .behavior(() -> new EnvironmentDetectorBehavior.DimensionBehavior(true)))
                .guiSchema(HatchGuiSchema.none())
                .build());
        registry.register(GroupInputBehavior.addTo(HatchSpec.builder("environment_hatch")
                        .role(HatchRole.INPUT)
                        .fixedRole()
                        .resource(BuiltinResources.ENVIRONMENT)
                        .model("environmenthatch")
                        .behavior(EnvironmentDetectorBehavior.SensorBehavior::new))
                .guiSchema(HatchGuiSchema.none())
                .build());
    }

    public static HatchSpec.Builder selfCycle(boolean gas) {
        String id = "self_cycle_assembly_hatch";
        int capacity = MMCEUConfig.current.processing.cycleTankCapacity;
        HatchSpec.Builder builder = HatchSpec.builder(id)
                .tier(HatchTier.HUGE)
                .noComparator()
                .fixedRole()
                .cutoutHollow()
                .strength(2, 10)
                .model(id, "tier=huge", id)
                .guiFactoryKey(id)
                .guiSchema(HatchGuiSchema.itemGrid(5, 4))
                .resource(BuiltinResources.ITEM)
                .resource(BuiltinResources.FLUID)
                .behavior(SelfCycleBehavior::new)
                .behavior(StorageBehaviors.items(20, 64))
                .behavior(StorageBehaviors.fluids(6, capacity, true))
                .tooltip("tile.mmceu.self_cycle_assembly_hatch.tip.slots", 20)
                .tooltip("tile.mmceu.self_cycle_assembly_hatch.tip.fluids", 6, capacity);
        if (gas) {
            builder.tooltip("tooltip.fluidhatch.tank.mek");
        }
        return GroupInputBehavior.addTo(builder.tooltip("tile.mmceu.self_cycle_assembly_hatch.tip.cycle")
                .tooltip("tile.mmceu.self_cycle_assembly_hatch.tip.priority"));
    }

    private static String decimal(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static void processingTier(HatchRegistry registry, int tier, boolean overclock) {
        var config = MMCEUConfig.current.processing;
        String family = overclock ? "overclock_hatch" : "thread_hatch";
        String id = family + "_mk" + (tier + 1);
        String tip = "tile.mmceu." + family + ".tip";
        HatchSpec.Builder builder = HatchSpec.builder(id)
                .role(HatchRole.CONTROL)
                .fixedRole()
                .strength(2, 10)
                .model(family, "tier=mk" + (tier + 1), id)
                .behavior(new ProcessingBehavior(overclock, tier));
        if (overclock) {
            builder.tooltip(tip + ".energy", TextFormatting.GRAY, () -> decimal(config.energy[tier]))
                    .tooltip(tip + ".duration", TextFormatting.GRAY, () -> decimal(config.duration[tier]));
        } else {
            builder.tooltip(tip, TextFormatting.GRAY, () -> decimal(config.threads[tier]))
                    .tooltip(tip + ".normal_threads_only");
        }
        boolean stacking = overclock ? config.stackOverclocks : config.stackThreads;
        registry.register(builder.tooltip(tip + (stacking ? ".stacking" : ".highest_only"))
                .build());
    }

    public static HatchSpec.Builder muffler(MufflerBehavior.Size size) {
        return HatchSpec.builder(size.id())
                .role(HatchRole.OUTPUT)
                .model(size.id(), "facing=north,obstructed=false", size.id())
                .indicator(HatchSpec.Indicator.OBSTRUCTED)
                .tooltip("tooltip.mmceu.muffler.byproduct_chance", TextFormatting.GRAY, size::percentage)
                .guiSchema(HatchGuiSchema.muffler(size.slots / 4));
    }

    private static void parallelTier(HatchRegistry registry, String name, HatchTier tier, int maxParallel) {
        registry.register(HatchSpec.builder("parallel_controller_" + name)
                .role(HatchRole.CONTROL)
                .tier(tier)
                .model("blockparallelcontroller", "type=" + name, "blockparallelcontroller_" + name)
                .behavior(new ParallelBehavior(maxParallel))
                .tooltip("tile.mmceu.blockparallelcontroller.tip", maxParallel)
                .guiSchema(HatchGuiSchema.parallelControl())
                .build());
    }

    private static void upgradeTier(HatchRegistry registry, String name, HatchTier tier, int slots) {
        registry.register(HatchSpec.builder("upgrade_bus_" + name)
                .role(HatchRole.CONTROL)
                .tier(tier)
                .model("blockupgradebus", "type=" + name, "blockupgradebus_" + name)
                .behavior(UpgradeBehavior.upgradeBus(slots))
                .tooltip("tile.mmceu.blockupgradebus.tip", slots)
                .guiSchema(HatchGuiSchema.upgradeBus(slots))
                .build());
    }

    private static void itemFamily(HatchRegistry registry, HatchTier tier, int slots) {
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
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(itemBuilder);
                itemBuilder.behavior(AutoIOBehavior.configuredItemPull());
            } else {
                itemBuilder.behavior(AutoIOBehavior.configuredItemPush());
            }
            registry.register(itemBuilder.build());
        }
    }

    private static void fluidFamily(HatchRegistry registry, HatchTier tier, int tank) {
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = "_" + role.name().toLowerCase(Locale.ROOT) + "_" + tier.getName();
            HatchSpec.Builder fluidBuilder = HatchSpec.builder("fluid" + suffix)
                    .role(role)
                    .tier(tier)
                    .resource(BuiltinResources.FLUID)
                    .behavior(StorageBehaviors.fluids(1, tank, true))
                    .tooltip("tooltip.fluidhatch.tank.info", tank)
                    .guiSchema(HatchGuiSchema.singleFluidTank());
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(fluidBuilder);
            }
            registry.register(fluidBuilder.build());
        }
    }

    private static void energyFamily(HatchRegistry registry, HatchTier tier, long energy, long rate) {
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = "_" + role.name().toLowerCase(Locale.ROOT) + "_" + tier.getName();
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
            if (role == HatchRole.OUTPUT) {
                energyBuilder.behavior(AutoIOBehavior.configuredEnergyPush());
            }
            registry.register(energyBuilder.build());
        }
    }
}
