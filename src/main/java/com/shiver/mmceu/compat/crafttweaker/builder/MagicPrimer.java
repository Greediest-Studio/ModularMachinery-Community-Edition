package com.shiver.mmceu.compat.crafttweaker.builder;

import static com.shiver.mmceu.api.hatch.HatchRole.*;

import com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType;
import com.shiver.mmceu.compat.magic.bloodmagic.MeteorResourceType;
import com.shiver.mmceu.compat.magic.naturesaura.AuraResourceType;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.nuclearcraft.ScrubberResourceType;
import com.shiver.mmceu.compat.sereneseasons.SeasonName;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnvironmentRequirementStack;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.world.IBiome;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenExpansion;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenExpansion("mods.modularmachinery.RecipePrimer")
public class MagicPrimer {
    // --- Nature's Aura (Gugu) ---

    @ZenMethod
    public static RecipePrimer addAuraInput(RecipePrimer primer, int amount) {
        return addAuraInput(primer, amount, false);
    }

    @ZenMethod
    public static RecipePrimer addAuraInput(RecipePrimer primer, int amount, boolean force) {
        return primer.appendRequirement(
                AuraResourceType.INSTANCE, INPUT, AuraResourceType.INSTANCE.cost(amount, force), true, false);
    }

    @ZenMethod
    public static RecipePrimer addAuraOutput(RecipePrimer primer, int amount) {
        return addAuraOutput(primer, amount, false);
    }

    @ZenMethod
    public static RecipePrimer addAuraOutput(RecipePrimer primer, int amount, boolean force) {
        return primer.appendRequirement(
                AuraResourceType.INSTANCE, OUTPUT, AuraResourceType.INSTANCE.cost(amount, force), true, false);
    }

    // --- Astral Sorcery Starlight (Gugu) ---

    @ZenMethod
    public static RecipePrimer addStarlightInput(RecipePrimer primer, int amount) {
        return addStarlightInput(primer, amount, null);
    }

    @ZenMethod
    public static RecipePrimer addStarlightInput(RecipePrimer primer, int amount, String constellation) {
        return primer.appendRequirement(
                StarlightResourceType.INSTANCE,
                INPUT,
                StarlightResourceType.INSTANCE.cost(amount, constellation),
                true,
                true);
    }

    // --- Thaumcraft Aspect / Essentia (Gugu + clean alias) ---

    @ZenMethod
    public static RecipePrimer addAspcetInput(RecipePrimer primer, int amount, String aspect) {
        CompatPrimerSupport.Thaumcraft.appendAspect(primer, amount, aspect, INPUT);
        return primer;
    }

    @ZenMethod
    public static RecipePrimer addThaumcraftAspcetInput(RecipePrimer primer, int amount, String aspect) {
        return addAspcetInput(primer, amount, aspect);
    }

    @ZenMethod
    public static RecipePrimer addAspectInput(RecipePrimer primer, int amount, String aspect) {
        return addAspcetInput(primer, amount, aspect);
    }

    @ZenMethod
    public static RecipePrimer addAspcetOutput(RecipePrimer primer, int amount, String aspect) {
        CompatPrimerSupport.Thaumcraft.appendAspect(primer, amount, aspect, OUTPUT);
        return primer;
    }

    @ZenMethod
    public static RecipePrimer addThaumcraftAspcetOutput(RecipePrimer primer, int amount, String aspect) {
        return addAspcetOutput(primer, amount, aspect);
    }

    @ZenMethod
    public static RecipePrimer addAspectOutput(RecipePrimer primer, int amount, String aspect) {
        return addAspcetOutput(primer, amount, aspect);
    }

    @ZenMethod
    public static RecipePrimer addEssentiaInput(RecipePrimer primer, String aspect, int amount) {
        CompatPrimerSupport.Thaumcraft.appendAspect(primer, amount, aspect, INPUT);
        return primer;
    }

    @ZenMethod
    public static RecipePrimer addEssentiaOutput(RecipePrimer primer, String aspect, int amount) {
        CompatPrimerSupport.Thaumcraft.appendAspect(primer, amount, aspect, OUTPUT);
        return primer;
    }

    // --- Blood Magic Life Essence, Multi-Chunk Demon Will, Meteor ---

    @ZenMethod
    public static RecipePrimer addLifeEssenceInput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("life_essence", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addLifeEssenceOutput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("life_essence", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, OUTPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addWillInput(RecipePrimer primer, String willTypeString, int amount) {
        return addWillInput(primer, 0, amount, 0, Integer.MAX_VALUE, willTypeString);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(RecipePrimer primer, String willTypeString, int amount) {
        return addWillOutput(primer, 0, amount, 0, Integer.MAX_VALUE, willTypeString);
    }

    @ZenMethod
    public static RecipePrimer addWillInput(RecipePrimer primer, String willTypeString, int amount, int min, int max) {
        return addWillInput(primer, 0, amount, min, max, willTypeString);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(RecipePrimer primer, String willTypeString, int amount, int min, int max) {
        return addWillOutput(primer, 0, amount, min, max, willTypeString);
    }

    @ZenMethod
    public static RecipePrimer addWillInput(RecipePrimer primer, int amount, String willType) {
        return addWillInput(primer, 0, amount, 0, Integer.MAX_VALUE, willType);
    }

    @ZenMethod
    public static RecipePrimer addWillInput(RecipePrimer primer, int amount, int min, int max, String willType) {
        return addWillInput(primer, 0, amount, min, max, willType);
    }

    private static String validateWillType(String willType) {
        String normalized = CompatResourceTypes.WILL.normalize(willType);
        switch (normalized) {
            case "default":
            case "corrosive":
            case "destructive":
            case "vengeful":
            case "steadfast":
                return normalized;
            default:
                throw new IllegalArgumentException("Unknown Blood Magic Demon Will type: " + willType);
        }
    }

    @ZenMethod
    public static RecipePrimer addWillInput(
            RecipePrimer primer, int chunkRange, int amount, int min, int max, String willType) {
        String normalized = validateWillType(willType);
        return primer.appendRequirement(
                CompatResourceTypes.WILL,
                INPUT,
                CompatResourceTypes.WILL.cost(normalized, (double) amount, chunkRange, (double) min, (double) max),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(RecipePrimer primer, int amount, String willType) {
        return addWillOutput(primer, 0, amount, 0, Integer.MAX_VALUE, willType);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(RecipePrimer primer, int amount, int min, int max, String willType) {
        return addWillOutput(primer, 0, amount, min, max, willType);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(
            RecipePrimer primer, int chunkRange, int amount, int min, int max, String willType) {
        String normalized = validateWillType(willType);
        return primer.appendRequirement(
                CompatResourceTypes.WILL,
                OUTPUT,
                CompatResourceTypes.WILL.cost(normalized, (double) amount, chunkRange, (double) min, (double) max),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addMeteorOutput(RecipePrimer primer, String catalystItemName) {
        return primer.appendRequirement(
                MeteorResourceType.INSTANCE, OUTPUT, MeteorResourceType.INSTANCE.cost(catalystItemName), false, true);
    }

    @ZenMethod
    public static RecipePrimer addMeteorOutput(RecipePrimer primer, IItemStack catalyst) {
        if (catalyst == null || !(catalyst.getInternal() instanceof ItemStack stack) || stack.isEmpty()) {
            throw new IllegalArgumentException("Meteor catalyst stack must not be empty");
        }
        ResourceLocation reg = stack.getItem().getRegistryName();
        if (reg == null) {
            throw new IllegalArgumentException("Meteor catalyst item has no registry name");
        }
        int meta = stack.getMetadata();
        return addMeteorOutput(primer, meta == 0 ? reg.toString() : reg.toString() + "@" + meta);
    }

    // --- Botania Mana (MMCEU + Gugu per-tick / once overloads) ---

    @ZenMethod
    public static RecipePrimer addManaInput(RecipePrimer primer, int amount) {
        return addManaInput(primer, amount, false);
    }

    @ZenMethod
    public static RecipePrimer addManaOutput(RecipePrimer primer, int amount) {
        return addManaOutput(primer, amount, false);
    }

    @ZenMethod
    public static RecipePrimer addManaInput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("mana", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addManaOutput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("mana", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, OUTPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addManaPerTickInput(RecipePrimer primer, int amount) {
        return addManaInput(primer, amount, true);
    }

    @ZenMethod
    public static RecipePrimer addManaPerTickOutput(RecipePrimer primer, int amount) {
        return addManaOutput(primer, amount, true);
    }

    // --- Thaumic Augmentation Impetus ---

    @ZenMethod
    public static RecipePrimer addImpetusInput(RecipePrimer primer, int amount) {
        return primer.magic("impetus", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addImpetusOutput(RecipePrimer primer, int amount) {
        return primer.magic("impetus", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, OUTPUT, false);
    }

    // --- Unified Environment Detection ---

    @ZenMethod
    public static RecipePrimer addBiomeInput(RecipePrimer primer, String biomeRegistryName) {
        return primer.appendRequirement(
                BuiltinResources.BIOME, INPUT, BuiltinResources.BIOME.cost(biomeRegistryName), false, true);
    }

    @ZenMethod
    public static RecipePrimer addDimensionInput(RecipePrimer primer, int dimensionId) {
        return primer.appendRequirement(
                BuiltinResources.DIMENSION, INPUT, BuiltinResources.DIMENSION.cost(dimensionId), false, true);
    }

    @ZenMethod
    public static RecipePrimer addSeasonInput(RecipePrimer primer, String season) {
        SeasonName parsed = SeasonName.parse(season);
        return primer.magic(
                CompatResourceTypes.SEASON, parsed.key(), 1, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer setBiome(RecipePrimer primer, IBiome[] biomes) {
        List<String> names = new ArrayList<>();
        if (biomes != null) {
            for (IBiome biome : biomes) {
                String id = biome == null ? null : biome.getId();
                if (id != null && !id.trim().isEmpty()) {
                    names.add(id);
                }
            }
        }
        if (names.isEmpty()) {
            throw new IllegalArgumentException("setBiome requires at least one valid biome");
        }
        return primer.appendRequirement(
                BuiltinResources.ENVIRONMENT, INPUT, EnvironmentRequirementStack.biomes(names, null), true, true);
    }

    @ZenMethod
    public static RecipePrimer setAltitude(RecipePrimer primer, int begin, int end) {
        if (begin > end) {
            throw new IllegalArgumentException("Altitude begin must be <= end: " + begin + " > " + end);
        }
        return primer.appendRequirement(
                BuiltinResources.ENVIRONMENT, INPUT, EnvironmentRequirementStack.altitude(begin, end), true, true);
    }

    @ZenMethod
    public static RecipePrimer setTime(RecipePrimer primer, int begin, int end) {
        return primer.appendRequirement(
                BuiltinResources.ENVIRONMENT, INPUT, EnvironmentRequirementStack.time(begin, end), true, true);
    }

    @ZenMethod
    public static RecipePrimer setDimension(RecipePrimer primer, int[] dimensions) {
        if (dimensions == null || dimensions.length == 0) {
            throw new IllegalArgumentException("setDimension requires at least one dimension ID");
        }
        return primer.appendRequirement(
                BuiltinResources.ENVIRONMENT, INPUT, EnvironmentRequirementStack.dimensions(dimensions), true, true);
    }

    @ZenMethod
    public static RecipePrimer setMoonPhase(RecipePrimer primer, int[] phases) {
        if (phases == null || phases.length == 0) {
            throw new IllegalArgumentException("setMoonPhase requires at least one moon phase (0..7)");
        }
        for (int phase : phases) {
            if (phase < 0 || phase > 7) {
                throw new IllegalArgumentException("Moon phase must be in 0..7, got: " + phase);
            }
        }
        return primer.appendRequirement(
                BuiltinResources.ENVIRONMENT, INPUT, EnvironmentRequirementStack.moonPhases(phases), true, true);
    }

    @ZenMethod
    public static RecipePrimer setWeather(RecipePrimer primer, String weather) {
        EnvironmentRequirementStack.Weather parsed = EnvironmentRequirementStack.Weather.parse(weather);
        return primer.appendRequirement(
                BuiltinResources.ENVIRONMENT, INPUT, EnvironmentRequirementStack.weather(parsed), true, true);
    }

    // --- Single-Block Mod Hatches ---

    @ZenMethod
    public static RecipePrimer addLaserInput(RecipePrimer primer, double power) {
        CompatPrimerSupport.Mekanism.appendLaserInput(primer, power);
        return primer;
    }

    @ZenMethod
    public static RecipePrimer addPotentialEnergyInput(RecipePrimer primer, float amount) {
        return primer.magic(
                CompatResourceTypes.POTENTIAL_ENERGY, "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addPotentialEnergyOutput(RecipePrimer primer, float amount) {
        return primer.magic(
                CompatResourceTypes.POTENTIAL_ENERGY, "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addEmberInput(RecipePrimer primer, int amount) {
        CompatPrimerSupport.Embers.appendEmberInput(primer, amount);
        return primer;
    }

    @ZenMethod
    public static RecipePrimer addFireDragonBreathInput(RecipePrimer primer, int amount) {
        return primer.magic(
                CompatResourceTypes.DRAGON_BREATH, "fire", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addIceDragonBreathInput(RecipePrimer primer, int amount) {
        return primer.magic(
                CompatResourceTypes.DRAGON_BREATH, "ice", amount, Integer.MIN_VALUE, Integer.MAX_VALUE, INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addLightningDragonBreathInput(RecipePrimer primer, int amount) {
        return primer.magic(
                CompatResourceTypes.DRAGON_BREATH,
                "lightning",
                amount,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                INPUT,
                false);
    }

    // --- Multi-Chunk World Resources ---

    @ZenMethod
    public static RecipePrimer addRadiationInput(RecipePrimer primer, int chunkRange, int amount) {
        return addRadiationInput(primer, chunkRange, (double) amount);
    }

    @ZenMethod
    public static RecipePrimer addRadiationInput(RecipePrimer primer, int chunkRange, double amount) {
        return primer.appendRequirement(
                CompatResourceTypes.RADIATION,
                INPUT,
                CompatResourceTypes.RADIATION.cost("", amount, chunkRange, 0.0D, Double.MAX_VALUE),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addRadiationOutput(RecipePrimer primer, int chunkRange, int amount) {
        return addRadiationOutput(primer, chunkRange, (double) amount);
    }

    @ZenMethod
    public static RecipePrimer addRadiationOutput(RecipePrimer primer, int chunkRange, double amount) {
        return primer.appendRequirement(
                CompatResourceTypes.RADIATION,
                OUTPUT,
                CompatResourceTypes.RADIATION.cost("", amount, chunkRange, 0.0D, Double.MAX_VALUE),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addScrubber(RecipePrimer primer, int chunkRange) {
        return primer.appendRequirement(
                ScrubberResourceType.INSTANCE, INPUT, ScrubberResourceType.INSTANCE.cost(chunkRange), true, true);
    }

    @ZenMethod
    public static RecipePrimer addVisInput(RecipePrimer primer, float amount) {
        return addVisInput(primer, amount, 0, 0);
    }

    @ZenMethod
    public static RecipePrimer addVisInput(RecipePrimer primer, float amount, int chunkRange) {
        return addVisInput(primer, amount, chunkRange, 0);
    }

    @ZenMethod
    public static RecipePrimer addVisInput(RecipePrimer primer, float amount, int chunkRange, int minPerChunk) {
        return primer.appendRequirement(
                CompatResourceTypes.VIS,
                INPUT,
                CompatResourceTypes.VIS.cost(
                        "",
                        (double) amount,
                        chunkRange,
                        (double) minPerChunk,
                        CompatResourceTypes.THAUMCRAFT_CHUNK_CAP),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addVisOutput(RecipePrimer primer, float amount) {
        return addVisOutput(primer, amount, 0, (int) CompatResourceTypes.THAUMCRAFT_CHUNK_CAP);
    }

    @ZenMethod
    public static RecipePrimer addVisOutput(RecipePrimer primer, float amount, int chunkRange) {
        return addVisOutput(primer, amount, chunkRange, (int) CompatResourceTypes.THAUMCRAFT_CHUNK_CAP);
    }

    @ZenMethod
    public static RecipePrimer addVisOutput(RecipePrimer primer, float amount, int chunkRange, int maxPerChunk) {
        return primer.appendRequirement(
                CompatResourceTypes.VIS,
                OUTPUT,
                CompatResourceTypes.VIS.cost("", (double) amount, chunkRange, 0.0D, (double) maxPerChunk),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addFluxInput(RecipePrimer primer, float amount) {
        return addFluxInput(primer, amount, 0, 0);
    }

    @ZenMethod
    public static RecipePrimer addFluxInput(RecipePrimer primer, float amount, int chunkRange) {
        return addFluxInput(primer, amount, chunkRange, 0);
    }

    @ZenMethod
    public static RecipePrimer addFluxInput(RecipePrimer primer, float amount, int chunkRange, int minPerChunk) {
        return primer.appendRequirement(
                CompatResourceTypes.FLUX,
                INPUT,
                CompatResourceTypes.FLUX.cost(
                        "",
                        (double) amount,
                        chunkRange,
                        (double) minPerChunk,
                        CompatResourceTypes.THAUMCRAFT_CHUNK_CAP),
                false,
                false);
    }

    @ZenMethod
    public static RecipePrimer addFluxOutput(RecipePrimer primer, float amount) {
        return addFluxOutput(primer, amount, 0, (int) CompatResourceTypes.THAUMCRAFT_CHUNK_CAP);
    }

    @ZenMethod
    public static RecipePrimer addFluxOutput(RecipePrimer primer, float amount, int chunkRange) {
        return addFluxOutput(primer, amount, chunkRange, (int) CompatResourceTypes.THAUMCRAFT_CHUNK_CAP);
    }

    @ZenMethod
    public static RecipePrimer addFluxOutput(RecipePrimer primer, float amount, int chunkRange, int maxPerChunk) {
        return primer.appendRequirement(
                CompatResourceTypes.FLUX,
                OUTPUT,
                CompatResourceTypes.FLUX.cost("", (double) amount, chunkRange, 0.0D, (double) maxPerChunk),
                false,
                false);
    }
}
