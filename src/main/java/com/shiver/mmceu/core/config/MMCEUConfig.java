package com.shiver.mmceu.core.config;

import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.core.registry.ReloadPolicy;
import com.shiver.mmceu.structure.validation.IncrementalStructureValidator;
import java.io.File;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

public final class MMCEUConfig {
    public static volatile MMCEUConfig current = new MMCEUConfig();
    public final ServerConfig server = new ServerConfig();
    public final RuntimeConfig runtime = new RuntimeConfig();
    public final ClientConfig client = new ClientConfig();
    public final PreviewConfig preview = new PreviewConfig();
    public final TopConfig top = new TopConfig();
    public final GeneralConfig general = new GeneralConfig();
    public final ParallelConfig parallel = new ParallelConfig();
    public final FactoryConfig factory = new FactoryConfig();
    public final HatchConfig hatches = new HatchConfig();
    public final ProcessingConfig processing = new ProcessingConfig();

    public static final class ProcessingConfig {
        public boolean stackThreads;
        public boolean stackOverclocks;
        public final double[] threads = {2, 3, 5, 8, 12, 16};
        public final double[] duration = {.5, .25, .125, .0625, .03125, .015625};
        public final double[] energy = {4, 16, 64, 256, 1024, 4096};
        public int cycleTankCapacity = 512_000;
        public long fluidCapacity = 1_638_400L;
        public long energyCapacity = 1_638_400_000_000_000L;
        public String[] fluidEnergyRatios = {"flux=1000000000"};

        public long ratio(String fluid) {
            long result = 0;
            for (String entry : fluidEnergyRatios) {
                if (entry == null) {
                    continue;
                }
                int split = entry.lastIndexOf('=');
                if (split <= 0
                        || split == entry.length() - 1
                        || !fluid.equals(entry.substring(0, split).trim())) {
                    continue;
                }
                try {
                    long ratio = Long.parseLong(entry.substring(split + 1).trim());
                    result = Math.max(0, ratio);
                } catch (NumberFormatException ignored) {
                    result = 0;
                }
            }
            return result;
        }
    }

    public final AdapterConfig adapters = new AdapterConfig();

    public static final class AdapterConfig {
        public int transposerTime = 160;
        public int transposerPower = 80;
        public int crucibleTime = 40;
        public int infusionMatrixTime = 80;
        public int infusionMatrixTimeMul = 1000;
    }

    public final MaintenanceConfig maintenance = new MaintenanceConfig();
    public final MufflerConfig muffler = new MufflerConfig();

    public static final class MaintenanceConfig {
        public double baseDamagePerRecipe = 1.0E-5;
        public String[] maintenanceItems = {
            "tconstruct:pickaxe@0:1", "tconstruct:shovel@0:1", "tconstruct:hatchet@0:1", "tcomplement:chisel@0:1"
        };
        public int autoRepairDelayTicks = 200;
    }

    public static final class MufflerConfig {
        public boolean blockWhenFull = true;
        public String byproductItem = "jaopca:dust.carbon";
        public int byproductMeta;
        public double smallByproductChance = 0.15;
        public double mediumByproductChance = 0.25;
        public double largeByproductChance = 0.35;
        public double hugeByproductChance = 0.45;
        public double meByproductChance = 0.50;
        public String[] passableBlocks = {};
        private String[] indexedBlocks;
        private final Set<ResourceLocation> passable = new HashSet<>();

        public boolean isPassable(ResourceLocation name) {
            if (indexedBlocks != passableBlocks) {
                passable.clear();
                for (String text : passableBlocks) {
                    if (text == null || text.isEmpty()) continue;
                    var id = new ResourceLocation(text);
                    if (id.toString().equals(text)) passable.add(id);
                }
                indexedBlocks = passableBlocks;
            }
            return passable.contains(name);
        }
    }

    private Configuration file;

    public static final class GeneralConfig {
        public boolean enableFluxNetworksIntegration = true;
    }

    public static final class ParallelConfig {
        public boolean machineParallelizeEnabledByDefault = true;
        public boolean recipeParallelizeEnabledByDefault = true;
        public int maxMachineParallelism = 2048;
    }

    public static final class FactoryConfig {
        public int defaultFactoryMaxThread = 1;
    }

    public static final class HatchConfig {
        public static final HatchTier[] ITEM_TIERS = {
            HatchTier.TINY,
            HatchTier.SMALL,
            HatchTier.NORMAL,
            HatchTier.REINFORCED,
            HatchTier.BIG,
            HatchTier.HUGE,
            HatchTier.LUDICROUS
        };
        public static final HatchTier[] FLUID_TIERS = {
            HatchTier.TINY,
            HatchTier.SMALL,
            HatchTier.NORMAL,
            HatchTier.REINFORCED,
            HatchTier.BIG,
            HatchTier.HUGE,
            HatchTier.LUDICROUS,
            HatchTier.VACUUM
        };
        public static final HatchTier[] ENERGY_TIERS = {
            HatchTier.TINY,
            HatchTier.SMALL,
            HatchTier.NORMAL,
            HatchTier.REINFORCED,
            HatchTier.BIG,
            HatchTier.HUGE,
            HatchTier.LUDICROUS,
            HatchTier.ULTIMATE
        };

        public final EnumMap<HatchTier, Integer> itemBusSlots = new EnumMap<>(HatchTier.class);
        public final EnumMap<HatchTier, Integer> fluidHatchSize = new EnumMap<>(HatchTier.class);
        public final EnumMap<HatchTier, Long> energyHatchSize = new EnumMap<>(HatchTier.class);
        public final EnumMap<HatchTier, Long> energyHatchLimit = new EnumMap<>(HatchTier.class);

        public int parallelNormal = 4;
        public int parallelReinforced = 16;
        public int parallelElite = 64;
        public int parallelSuper = 256;
        public int parallelUltimate = 1024;

        public int upgradeNormal = 3;
        public int upgradeReinforced = 6;
        public int upgradeElite = 9;
        public int upgradeSuper = 12;
        public int upgradeUltimate = 18;

        public int aspectCapacity = 250;
        public int aspectOutputMaxStorage = 10_000_000;
        public String aspectOutputFullAction = "spill_random";
        public int manaCapacity = 1_000_000;
        public int impetusCapacity = 1000;
        public int starlightCapacity = 10000;
        public int willCapacity = 10000;
        public int lifeEssenceOrbCacheDivisor = 10;
        public int lifeEssenceCapacityOverride = 0;

        public long laserCapacity = Long.MAX_VALUE;
        public int potentialEnergyCapacity = 1_000_000;
        public int dragonBreathCapacity = 20;
        public int multiChunkMinIntervalMs = 500;
        public int multiChunkMaxIntervalMs = 30_000;

        public int meFluidBusCapacity = Integer.MAX_VALUE;
        public int meFluidBusDefaultTarget = 8000;
        public int meGasBusCapacity = Integer.MAX_VALUE;
        public int meGasBusDefaultTarget = 8000;
        public int meAspectBusCapacity = 10_000;
        public boolean meAspectOutputBlockOnFull = true;

        public HatchConfig() {
            itemBusSlots.put(HatchTier.TINY, 1);
            itemBusSlots.put(HatchTier.SMALL, 4);
            itemBusSlots.put(HatchTier.NORMAL, 6);
            itemBusSlots.put(HatchTier.REINFORCED, 9);
            itemBusSlots.put(HatchTier.BIG, 12);
            itemBusSlots.put(HatchTier.HUGE, 16);
            itemBusSlots.put(HatchTier.LUDICROUS, 32);

            fluidHatchSize.put(HatchTier.TINY, 100);
            fluidHatchSize.put(HatchTier.SMALL, 400);
            fluidHatchSize.put(HatchTier.NORMAL, 1000);
            fluidHatchSize.put(HatchTier.REINFORCED, 2000);
            fluidHatchSize.put(HatchTier.BIG, 4500);
            fluidHatchSize.put(HatchTier.HUGE, 8000);
            fluidHatchSize.put(HatchTier.LUDICROUS, 16000);
            fluidHatchSize.put(HatchTier.VACUUM, 32000);

            energyHatchSize.put(HatchTier.TINY, 2048L);
            energyHatchSize.put(HatchTier.SMALL, 4096L);
            energyHatchSize.put(HatchTier.NORMAL, 8192L);
            energyHatchSize.put(HatchTier.REINFORCED, 16384L);
            energyHatchSize.put(HatchTier.BIG, 32768L);
            energyHatchSize.put(HatchTier.HUGE, 131072L);
            energyHatchSize.put(HatchTier.LUDICROUS, 524288L);
            energyHatchSize.put(HatchTier.ULTIMATE, 2097152L);

            energyHatchLimit.put(HatchTier.TINY, 128L);
            energyHatchLimit.put(HatchTier.SMALL, 512L);
            energyHatchLimit.put(HatchTier.NORMAL, 512L);
            energyHatchLimit.put(HatchTier.REINFORCED, 2048L);
            energyHatchLimit.put(HatchTier.BIG, 8192L);
            energyHatchLimit.put(HatchTier.HUGE, 32768L);
            energyHatchLimit.put(HatchTier.LUDICROUS, 131072L);
            energyHatchLimit.put(HatchTier.ULTIMATE, 131072L);
        }

        public int itemBusSlots(HatchTier tier) {
            return Math.max(1, Math.min(32, itemBusSlots.getOrDefault(tier, 1)));
        }

        public int fluidHatchSize(HatchTier tier) {
            return Math.max(1, fluidHatchSize.getOrDefault(tier, 1000));
        }

        public long energyHatchSize(HatchTier tier) {
            return Math.max(1L, energyHatchSize.getOrDefault(tier, 8192L));
        }

        public long energyHatchLimit(HatchTier tier) {
            return Math.max(1L, Math.min(Long.MAX_VALUE - 1L, energyHatchLimit.getOrDefault(tier, 512L)));
        }
    }

    public static final class ServerConfig {
        public boolean needAllBlocks = true;
        public boolean enableSecuritySystem = false;
        public boolean enableDurationMultiplier = false;
        public int perfTopN = 10;
        public int commandPermission = 2;
        public boolean resetCasingColorOnUnform = true;
        public boolean outputHatchAutoPush = true;
        public int itemOutputPushInterval = 10;
        public int energyOutputPushInterval = 1;
        public boolean controllerComparatorOutput = true;
    }

    public static final class RuntimeConfig {
        public int workers = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
        public int commitBudgetNanos = 1500000, assemblyBlocksPerTick = 128;
        public int structureCellsPerTick = IncrementalStructureValidator.DEFAULT_MAX_CELLS_PER_TICK;
        public ReloadPolicy reloadPolicy = ReloadPolicy.MIGRATE_IF_COMPATIBLE;
    }

    public enum EnergyUnit {
        FE,
        RF,
        IC2_EU,
        GT_EU;

        public java.math.BigInteger display(java.math.BigInteger energy) {
            return this == FE || this == RF ? energy : energy.shiftRight(2);
        }

        public long display(long energy) {
            return this == FE || this == RF ? energy : energy / 4;
        }

        public String label() {
            return name().replace('_', ' ');
        }
    }

    public static final class ClientConfig {
        public EnergyUnit energyUnit = EnergyUnit.FE;
        public boolean feTooltip = true, ic2Tooltip = true, gtTooltip = true;

        public boolean showEnergy(EnergyUnit unit) {
            return unit == EnergyUnit.IC2_EU ? ic2Tooltip : unit == EnergyUnit.GT_EU ? gtTooltip : feTooltip;
        }

        public int lod0Distance = 48, lod1Distance = 112, lod1Hz = 20;
        public boolean asyncControllerModelRender;
        public int generalCasingColor = 0xFFFFFF;
    }

    public static final class PreviewConfig {
        public int snapshotsPerFrame = 12, uploadMiB = 6;
        public float worldPreviewGhostAlpha = .6f;
        public boolean previewDisableFbo = false;
        public boolean worldPreviewFakeLighting = true;
        public boolean worldPreviewShowErrorOverlays = true;
        public boolean worldPreviewShowBoundingBox = true;
        public boolean worldPreviewAutoFollowLayer = false;
        public boolean worldPreviewRequireToolForScroll = false;
        public int previewMaxTesrPerFrame = 256;
        public int previewVramBudgetMB = 256;
        public int worldPreviewMaxTesrPerFrame = 128;
    }

    private MMCEUConfig() {}

    public MMCEUConfig(File path) {
        this(independent(path));
    }

    private static Configuration independent(File path) {
        Configuration config = new Configuration();
        try {
            java.lang.reflect.Field target = Configuration.class.getDeclaredField("file");
            target.setAccessible(true);
            target.set(config, path.getAbsoluteFile());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot bind Forge configuration to " + path, failure);
        }
        config.load();
        return config;
    }

    public MMCEUConfig(Configuration config) {
        file = config;
        sync(true);
    }

    public void save() {
        sync(false);
        file.save();
    }

    private int number(boolean load, String group, String key, int value, int low, int high) {
        Property property = file.get(group, key, value, "Range " + low + ".." + high);
        long result = value;
        if (load) {
            try {
                result = Long.parseLong(property.getString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        int bounded = (int) Math.max(low, Math.min(high, result));
        if (!Integer.toString(bounded).equals(property.getString())) {
            property.set(bounded);
        }
        return bounded;
    }

    private long longNumber(boolean load, String group, String key, long value, long low, long high) {
        Property property = file.get(group, key, Long.toString(value), "Range " + low + ".." + high);
        long result = value;
        if (load) {
            try {
                result = Long.parseLong(property.getString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        long bounded = Math.max(low, Math.min(high, result));
        String encoded = Long.toString(bounded);
        if (!encoded.equals(property.getString())) {
            property.set(encoded);
        }
        return bounded;
    }

    private boolean flag(boolean load, String group, String key, boolean value) {
        Property p = file.get(group, key, value);
        boolean next = load ? p.getBoolean(value) : value;
        if (!Boolean.toString(next).equals(p.getString())) {
            p.set(next);
        }
        return next;
    }

    public static final class TopConfig {
        private static final String CATEGORY = "display.theoneprobe";
        public int recipeProgressBarFilledColor = 0xCC54FF9F;
        public int recipeProgressBarAlternateFilledColor = 0xCC4EEE94;
        public int recipeProgressBarBorderColor = 0xCC43CD80;
        public int recipeProgressBarBackgroundColor = 0xFF000000;
        public int failureProgressBarFilledColor = 0xCCFF6347;
        public int failureProgressBarAlternateFilledColor = 0xCCFF4500;
        public int failureProgressBarBorderColor = 0xCCFF6347;
        public boolean showRecipeProgressBarDecimalPoints = true;
        public boolean showParallelControllerInfo = true;
    }

    private int topColor(boolean load, String key, int value) {
        Property property = file.get(TopConfig.CATEGORY, key, String.format(Locale.ROOT, "%08X", value));
        if (load) {
            String raw = property.getString().trim().replaceFirst("^(#|0[xX])", "");
            if (raw.matches("[0-9a-fA-F]{1,8}")) {
                value = Integer.parseUnsignedInt(raw, 16);
            }
        }
        String hex = String.format(Locale.ROOT, "%08X", value);
        if (!hex.equals(property.getString())) {
            property.set(hex);
        }
        return value;
    }

    private void syncTop(boolean load) {
        top.recipeProgressBarFilledColor =
                topColor(load, "RECIPE_PROGRESSBAR_FILLED_COLOR", top.recipeProgressBarFilledColor);
        top.recipeProgressBarAlternateFilledColor =
                topColor(load, "RECIPE_PROGRESSBAR_ALTERNATE_FILLED_COLOR", top.recipeProgressBarAlternateFilledColor);
        top.recipeProgressBarBorderColor =
                topColor(load, "RECIPE_PROGRESSBAR_BORDER_COLOR", top.recipeProgressBarBorderColor);
        top.recipeProgressBarBackgroundColor =
                topColor(load, "RECIPE_PROGRESSBAR_BACKGROUND_COLOR", top.recipeProgressBarBackgroundColor);
        top.failureProgressBarFilledColor =
                topColor(load, "FAILURE_PROGRESSBAR_FILLED_COLOR", top.failureProgressBarFilledColor);
        top.failureProgressBarAlternateFilledColor = topColor(
                load, "FAILURE_PROGRESSBAR_ALTERNATE_FILLED_COLOR", top.failureProgressBarAlternateFilledColor);
        top.failureProgressBarBorderColor =
                topColor(load, "FAILURE_PROGRESSBAR_BORDER_COLOR", top.failureProgressBarBorderColor);
        top.showRecipeProgressBarDecimalPoints = flag(
                load,
                TopConfig.CATEGORY,
                "SHOW_RECIPE_PROGRESSBAR_DECIMAL_POINTS",
                top.showRecipeProgressBarDecimalPoints);
        top.showParallelControllerInfo =
                flag(load, TopConfig.CATEGORY, "SHOW_PARALLEL_CONTROLLER_INFO", top.showParallelControllerInfo);
    }

    private void syncHatches(boolean load) {
        for (HatchTier tier : HatchConfig.ITEM_TIERS) {
            hatches.itemBusSlots.put(
                    tier, number(load, "itembus." + tier.name(), "slots", hatches.itemBusSlots(tier), 1, 32));
        }
        for (HatchTier tier : HatchConfig.FLUID_TIERS) {
            hatches.fluidHatchSize.put(
                    tier,
                    number(
                            load,
                            "fluidhatch." + tier.name(),
                            "size",
                            hatches.fluidHatchSize(tier),
                            1,
                            Integer.MAX_VALUE));
        }
        for (HatchTier tier : HatchConfig.ENERGY_TIERS) {
            hatches.energyHatchSize.put(
                    tier,
                    longNumber(
                            load, "energyhatch.size", tier.name(), hatches.energyHatchSize(tier), 1L, Long.MAX_VALUE));
            hatches.energyHatchLimit.put(
                    tier,
                    longNumber(
                            load,
                            "energyhatch.limit",
                            tier.name(),
                            hatches.energyHatchLimit(tier),
                            1L,
                            Long.MAX_VALUE - 1L));
        }
        adapters.transposerTime =
                number(load, "adapters", "transposerTime", adapters.transposerTime, 1, Integer.MAX_VALUE);
        adapters.transposerPower =
                number(load, "adapters", "transposerPower", adapters.transposerPower, 0, Integer.MAX_VALUE);
        adapters.crucibleTime = number(load, "adapters", "crucibleTime", adapters.crucibleTime, 1, Integer.MAX_VALUE);
        adapters.infusionMatrixTime =
                number(load, "adapters", "infusionMatrixTime", adapters.infusionMatrixTime, 1, Integer.MAX_VALUE);
        adapters.infusionMatrixTimeMul =
                number(load, "adapters", "infusionMatrixTimeMul", adapters.infusionMatrixTimeMul, 1, Integer.MAX_VALUE);

        hatches.parallelNormal = number(
                load, "parallel-controller.normal", "max-parallelism", hatches.parallelNormal, 1, Integer.MAX_VALUE);
        hatches.parallelReinforced = number(
                load,
                "parallel-controller.reinforced",
                "max-parallelism",
                hatches.parallelReinforced,
                1,
                Integer.MAX_VALUE);
        hatches.parallelElite = number(
                load, "parallel-controller.elite", "max-parallelism", hatches.parallelElite, 1, Integer.MAX_VALUE);
        hatches.parallelSuper = number(
                load, "parallel-controller.super", "max-parallelism", hatches.parallelSuper, 1, Integer.MAX_VALUE);
        hatches.parallelUltimate = number(
                load,
                "parallel-controller.ultimate",
                "max-parallelism",
                hatches.parallelUltimate,
                1,
                Integer.MAX_VALUE);

        hatches.upgradeNormal = number(load, "upgrade-bus.normal", "max-upgrade-slot", hatches.upgradeNormal, 1, 18);
        hatches.upgradeReinforced =
                number(load, "upgrade-bus.reinforced", "max-upgrade-slot", hatches.upgradeReinforced, 1, 18);
        hatches.upgradeElite = number(load, "upgrade-bus.elite", "max-upgrade-slot", hatches.upgradeElite, 1, 18);
        hatches.upgradeSuper = number(load, "upgrade-bus.super", "max-upgrade-slot", hatches.upgradeSuper, 1, 18);
        hatches.upgradeUltimate =
                number(load, "upgrade-bus.ultimate", "max-upgrade-slot", hatches.upgradeUltimate, 1, 18);

        hatches.aspectCapacity = number(load, "magic", "aspectCapacity", hatches.aspectCapacity, 1, Integer.MAX_VALUE);
        hatches.aspectOutputMaxStorage =
                number(load, "magic", "aspectOutputMaxStorage", hatches.aspectOutputMaxStorage, 1, Integer.MAX_VALUE);
        Property aspectAction = file.get(
                "magic",
                "aspectOutputFullAction",
                hatches.aspectOutputFullAction,
                "Actions when an aspect output hatch is full: spill_random, spill_all, or halt.");
        if (load) {
            String rawAction = aspectAction.getString().trim().toLowerCase(Locale.ROOT);
            hatches.aspectOutputFullAction =
                    "halt".equals(rawAction) || "spill_all".equals(rawAction) || "spill_random".equals(rawAction)
                            ? rawAction
                            : "spill_random";
        }
        if (!hatches.aspectOutputFullAction.equals(aspectAction.getString())) {
            aspectAction.set(hatches.aspectOutputFullAction);
        }
        hatches.manaCapacity = number(load, "magic", "manaCapacity", hatches.manaCapacity, 1, Integer.MAX_VALUE);
        hatches.impetusCapacity =
                number(load, "magic", "impetusCapacity", hatches.impetusCapacity, 1, Integer.MAX_VALUE);
        hatches.starlightCapacity =
                number(load, "magic", "starlightCapacity", hatches.starlightCapacity, 1, Integer.MAX_VALUE);
        hatches.willCapacity = number(load, "magic", "willCapacity", hatches.willCapacity, 1, Integer.MAX_VALUE);
        hatches.lifeEssenceOrbCacheDivisor =
                number(load, "magic", "lifeEssenceOrbCacheDivisor", hatches.lifeEssenceOrbCacheDivisor, 1, 1000);
        hatches.lifeEssenceCapacityOverride = number(
                load,
                "magic",
                "lifeEssenceCapacityOverride",
                hatches.lifeEssenceCapacityOverride,
                0,
                Integer.MAX_VALUE);
        hatches.laserCapacity = longNumber(load, "compat", "laserCapacity", hatches.laserCapacity, 1L, Long.MAX_VALUE);
        hatches.potentialEnergyCapacity = number(
                load, "compat", "potentialEnergyCapacity", hatches.potentialEnergyCapacity, 1, Integer.MAX_VALUE);
        hatches.dragonBreathCapacity =
                number(load, "compat", "dragonBreathCapacity", hatches.dragonBreathCapacity, 1, Integer.MAX_VALUE);
        hatches.multiChunkMinIntervalMs = number(
                load, "compat", "multiChunkMinIntervalMs", hatches.multiChunkMinIntervalMs, 50, Integer.MAX_VALUE);
        hatches.multiChunkMaxIntervalMs = number(
                load,
                "compat",
                "multiChunkMaxIntervalMs",
                hatches.multiChunkMaxIntervalMs,
                hatches.multiChunkMinIntervalMs,
                Integer.MAX_VALUE);

        hatches.meFluidBusCapacity =
                number(load, "ae2", "meFluidBusCapacity", hatches.meFluidBusCapacity, 1000, Integer.MAX_VALUE);
        hatches.meFluidBusDefaultTarget =
                number(load, "ae2", "meFluidBusDefaultTarget", hatches.meFluidBusDefaultTarget, 1, Integer.MAX_VALUE);
        hatches.meGasBusCapacity =
                number(load, "ae2", "meGasBusCapacity", hatches.meGasBusCapacity, 1000, Integer.MAX_VALUE);
        hatches.meGasBusDefaultTarget =
                number(load, "ae2", "meGasBusDefaultTarget", hatches.meGasBusDefaultTarget, 1, Integer.MAX_VALUE);
        hatches.meAspectBusCapacity =
                number(load, "ae2", "meAspectBusCapacity", hatches.meAspectBusCapacity, 1, Integer.MAX_VALUE);
        hatches.meAspectOutputBlockOnFull =
                flag(load, "ae2", "meAspectOutputBlockOnFull", hatches.meAspectOutputBlockOnFull);
    }

    private double fraction(boolean load, String group, String key, double value) {
        Property property = file.get(group, key, value);
        double next = load ? property.getDouble(value) : value;
        double bounded = Double.isFinite(next) ? Math.min(1, Math.max(0, next)) : value;
        if (!Double.toString(bounded).equals(property.getString())) {
            property.set(bounded);
        }
        return bounded;
    }

    private double multiplier(boolean load, String group, String key, double value) {
        Property property = file.get(group, key, value);
        double next = load ? property.getDouble(value) : value;
        double bounded = Double.isFinite(next) ? Math.max(0, Math.min(1000000, next)) : value;
        if (!Double.toString(bounded).equals(property.getString())) property.set(bounded);
        return bounded;
    }

    private void syncMachineHatches(boolean load) {
        String thread = "general.thread_hatch", clock = "general.overclock_hatch";
        String fuel = "general.liquid_energizer_hatch";
        ProcessingConfig p = processing;
        p.stackThreads = flag(load, thread, "allow_stacking", p.stackThreads);
        p.stackOverclocks = flag(load, clock, "allow_stacking", p.stackOverclocks);
        for (int i = 0; i < p.threads.length; i++) {
            String key = "mk" + (i + 1);
            p.threads[i] = multiplier(load, thread, key + "_multiplier", p.threads[i]);
            p.duration[i] = multiplier(load, clock, key + "_duration_multiplier", p.duration[i]);
            p.energy[i] = multiplier(load, clock, key + "_energy_multiplier", p.energy[i]);
        }
        p.cycleTankCapacity =
                number(load, "general.input_assembly", "huge_capacity", p.cycleTankCapacity, 1, Integer.MAX_VALUE);
        p.fluidCapacity = longNumber(load, fuel + ".vacuum", "fluid_capacity", p.fluidCapacity, 1, Long.MAX_VALUE);
        p.energyCapacity = longNumber(load, fuel + ".vacuum", "energy_capacity", p.energyCapacity, 1, Long.MAX_VALUE);
        Property ratios =
                file.get(fuel, "fluid_energy_ratios", p.fluidEnergyRatios, "Fluid registry name=energy per mB");
        if (load) p.fluidEnergyRatios = ratios.getStringList();
        else ratios.set(p.fluidEnergyRatios);

        maintenance.baseDamagePerRecipe =
                fraction(load, "maintenance", "baseDamagePerRecipe", maintenance.baseDamagePerRecipe);
        maintenance.autoRepairDelayTicks = number(
                load, "maintenance", "autoRepairDelayTicks", maintenance.autoRepairDelayTicks, 1, Integer.MAX_VALUE);
        Property tools = file.get(
                "maintenance",
                "maintenanceItems",
                maintenance.maintenanceItems,
                "modid:item[@meta][:cost] or ore:name[:cost]. Cost defaults to 1. Use 0 to keep the tool intact.");
        Property blocks = file.get("muffler", "passableBlocks", muffler.passableBlocks);
        Property item = file.get("muffler", "byproductItem", muffler.byproductItem);
        if (load) {
            maintenance.maintenanceItems = tools.getStringList();
            muffler.passableBlocks = blocks.getStringList();
            muffler.byproductItem = item.getString().trim();
        } else {
            tools.set(maintenance.maintenanceItems);
            blocks.set(muffler.passableBlocks);
            item.set(muffler.byproductItem);
        }
        muffler.blockWhenFull = flag(load, "muffler", "blockWhenFull", muffler.blockWhenFull);
        muffler.byproductMeta = number(load, "muffler", "byproductMeta", muffler.byproductMeta, 0, 32767);
        muffler.smallByproductChance = fraction(load, "muffler", "smallByproductChance", muffler.smallByproductChance);
        muffler.mediumByproductChance =
                fraction(load, "muffler", "mediumByproductChance", muffler.mediumByproductChance);
        muffler.largeByproductChance = fraction(load, "muffler", "largeByproductChance", muffler.largeByproductChance);
        muffler.hugeByproductChance = fraction(load, "muffler", "hugeByproductChance", muffler.hugeByproductChance);
        muffler.meByproductChance = fraction(load, "muffler", "meByproductChance", muffler.meByproductChance);
    }

    private void sync(boolean load) {
        syncMachineHatches(load);
        syncTop(load);
        syncHatches(load);
        general.enableFluxNetworksIntegration =
                flag(load, "general", "enableFluxNetworksIntegration", general.enableFluxNetworksIntegration);
        parallel.machineParallelizeEnabledByDefault = flag(
                load,
                "parallel-controller",
                "machineParallelizeEnabledByDefault",
                parallel.machineParallelizeEnabledByDefault);
        parallel.recipeParallelizeEnabledByDefault = flag(
                load,
                "parallel-controller",
                "recipeParallelizeEnabledByDefault",
                parallel.recipeParallelizeEnabledByDefault);
        parallel.maxMachineParallelism = number(
                load,
                "parallel-controller",
                "maxMachineParallelism",
                parallel.maxMachineParallelism,
                1,
                Integer.MAX_VALUE);
        factory.defaultFactoryMaxThread =
                number(load, "factory-system", "defaultFactoryMaxThread", factory.defaultFactoryMaxThread, 1, 100);
        server.enableDurationMultiplier =
                flag(load, "server", "enableDurationMultiplier", server.enableDurationMultiplier);
        server.perfTopN = number(load, "server", "perfTopN", server.perfTopN, 1, 100);
        server.commandPermission = number(load, "server", "commandPermission", server.commandPermission, 0, 4);
        server.resetCasingColorOnUnform =
                flag(load, "server", "resetCasingColorOnUnform", server.resetCasingColorOnUnform);
        server.outputHatchAutoPush = flag(load, "server", "outputHatchAutoPush", server.outputHatchAutoPush);
        server.itemOutputPushInterval =
                number(load, "server", "itemOutputPushInterval", server.itemOutputPushInterval, 1, 1200);
        server.needAllBlocks = flag(load, "server", "needAllBlocks", server.needAllBlocks);
        server.enableSecuritySystem = flag(load, "server", "enable-security-system", server.enableSecuritySystem);
        server.energyOutputPushInterval =
                number(load, "server", "energyOutputPushInterval", server.energyOutputPushInterval, 1, 1200);
        server.controllerComparatorOutput =
                flag(load, "server", "controllerComparatorOutput", server.controllerComparatorOutput);
        runtime.workers = number(load, "runtime", "workers", runtime.workers, 1, 64);
        runtime.commitBudgetNanos =
                number(load, "runtime", "commitBudgetNanos", runtime.commitBudgetNanos, 10000, 50000000);
        runtime.structureCellsPerTick =
                number(load, "runtime", "structureCellsPerTick", runtime.structureCellsPerTick, 1, 1048576);
        runtime.assemblyBlocksPerTick =
                number(load, "runtime", "assemblyBlocksPerTick", runtime.assemblyBlocksPerTick, 1, 4096);
        Property policy = file.get("runtime", "reloadPolicy", runtime.reloadPolicy.name());
        if (load) {
            try {
                runtime.reloadPolicy =
                        ReloadPolicy.valueOf(policy.getString().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                runtime.reloadPolicy = ReloadPolicy.MIGRATE_IF_COMPATIBLE;
            }
        }
        if (!policy.getString().equals(runtime.reloadPolicy.name())) {
            policy.set(runtime.reloadPolicy.name());
        }
        client.feTooltip = flag(load, "display.energy", "FE_RF_Tooltip", client.feTooltip);
        client.ic2Tooltip = flag(load, "display.energy", "IC2_EU_Tooltip", client.ic2Tooltip);
        client.gtTooltip = flag(load, "display.energy", "GT_EU_Tooltip", client.gtTooltip);
        Property unit = file.get("display.energy", "Display_Energy_Type", "FE", "FE, RF, IC2_EU, GT_EU");
        if (load) {
            try {
                client.energyUnit = EnergyUnit.valueOf(unit.getString().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException badUnit) {
                client.energyUnit = EnergyUnit.FE;
            }
        } else unit.set(client.energyUnit.name());
        client.lod0Distance = number(load, "client", "lod0Distance", client.lod0Distance, 1, 511);
        client.lod1Distance = number(load, "client", "lod1Distance", client.lod1Distance, client.lod0Distance + 1, 512);
        client.lod1Hz = number(load, "client", "lod1Hz", client.lod1Hz, 1, 60);
        preview.snapshotsPerFrame = number(load, "preview", "snapshotsPerFrame", preview.snapshotsPerFrame, 1, 256);
        preview.uploadMiB = number(load, "preview", "uploadMiB", preview.uploadMiB, 1, 128);
        client.asyncControllerModelRender =
                flag(load, "client", "async-controller-model-render", client.asyncControllerModelRender);
        preview.previewDisableFbo = flag(load, "client", "preview-disable-fbo", preview.previewDisableFbo);
        preview.worldPreviewFakeLighting =
                flag(load, "client", "world-preview-fake-lighting", preview.worldPreviewFakeLighting);
        preview.worldPreviewShowErrorOverlays =
                flag(load, "client", "world-preview-show-error-overlays", preview.worldPreviewShowErrorOverlays);
        preview.worldPreviewShowBoundingBox =
                flag(load, "client", "world-preview-show-bounding-box", preview.worldPreviewShowBoundingBox);
        preview.worldPreviewAutoFollowLayer =
                flag(load, "client", "world-preview-auto-follow-layer", preview.worldPreviewAutoFollowLayer);
        preview.worldPreviewRequireToolForScroll =
                flag(load, "client", "world-preview-require-tool-for-scroll", preview.worldPreviewRequireToolForScroll);
        preview.previewMaxTesrPerFrame =
                number(load, "client", "preview-max-tesr-per-frame", preview.previewMaxTesrPerFrame, 16, 4096);
        preview.previewVramBudgetMB =
                number(load, "client", "preview-vram-budget-mb", preview.previewVramBudgetMB, 32, 2048);
        preview.worldPreviewMaxTesrPerFrame = number(
                load, "client", "world-preview-max-tesr-per-frame", preview.worldPreviewMaxTesrPerFrame, 0, 4096);
        Property alpha = file.get("client", "world-preview-ghost-alpha", .6);
        double opacity = load ? alpha.getDouble(.6) : preview.worldPreviewGhostAlpha;
        preview.worldPreviewGhostAlpha = Double.isFinite(opacity) ? (float) Math.max(.15, Math.min(1, opacity)) : .6f;
        alpha.set(Float.toString(preview.worldPreviewGhostAlpha));
        Property casingColor = file.get(
                "general",
                "general-casing-color",
                "FFFFFF",
                "Defines the default color for machine casings as items or blocks. (Hex color without alpha)");
        if (load) {
            String raw = casingColor.getString().trim().replaceFirst("^(#|0[xX])", "");
            try {
                int parsed = Integer.parseInt(raw, 16);
                client.generalCasingColor = (parsed & 0xff000000) == 0 ? parsed : 0xFFFFFF;
            } catch (NumberFormatException ignored) {
                client.generalCasingColor = 0xFFFFFF;
            }
        }
        String colorHex = String.format(Locale.ROOT, "%06X", client.generalCasingColor & 0xFFFFFF);
        if (!colorHex.equalsIgnoreCase(casingColor.getString().trim())) {
            casingColor.set(colorHex);
        }
    }
}
