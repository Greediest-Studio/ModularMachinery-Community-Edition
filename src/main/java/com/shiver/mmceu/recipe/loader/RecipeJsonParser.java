package com.shiver.mmceu.recipe.loader;

import com.google.gson.JsonObject;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.AdapterBinding;
import com.shiver.mmceu.recipe.condition.*;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class RecipeJsonParser {
    private final ResourceTypeRegistry types;
    private final Map<ResourceLocation, List<String>> modes;

    RecipeJsonParser(ResourceTypeRegistry types, Map<ResourceLocation, List<String>> modes) {
        this.types = types;
        this.modes = modes;
    }

    void parse(JsonField file, DefinitionIRBundle.Builder result) {
        JsonField root = new JsonField("$", file.value);
        ResourceLocation machine = root.field("machine").id();
        if (root.has("adapter")) {
            ResourceLocation source = root.field("adapter").id();
            if (root.has("rules") || root.has("modifiers") || root.has("requirements"))
                throw root.error("Supply adapter rules through AdapterBindingIR");
            result.add(new AdapterBindingIR(file.path, new AdapterBinding.Builder(machine, source).build()));
            return;
        }
        ResourceLocation id = root.field(root.has("registryname") ? "registryname" : "registryName").id();
        int ticks = root.field("recipeTime").integer();
        List<RecipeRequirement<?, ?, ?>> lines = new ArrayList<>();
        for (JsonField r : root.field("requirements").list()) lines.add(requirement(r));
        List<RecipeCondition> conditions = new ArrayList<>();
        for (JsonField c : root.entries("conditions")) conditions.add(c.decode(() -> condition(c)));
        result.add(new RecipeDefinitionIR(file.path, id.toString(), machine.toString(), ticks,
                root.number("priority", 0), root.number("maxParallel", Integer.MAX_VALUE), mask(root, machine),
                lines, conditions, Collections.emptyList(), false, false, root.text("jeiCategory", "")));
    }

    private int mask(JsonField root, ResourceLocation machine) {
        if (!root.has("modes")) return ~0;
        JsonField field = root.field("modes");
        List<String> names = modes.get(machine);
        int mask = 0;
        for (JsonField mode : field.list()) {
            int index;
            if (mode.value.isJsonPrimitive() && mode.value.getAsJsonPrimitive().isString()) {
                if (names == null) continue; // Unknown machine is diagnosed in the unified validation pass.
                index = names.isEmpty() && "default".equals(mode.text()) ? 0 : names.indexOf(mode.text());
            } else index = mode.integer();
            if (index < 0 || index >= 32 || names != null && index >= Math.max(1, names.size()))
                throw mode.error("Unknown machine mode " + mode.value);
            mask |= 1 << index;
        }
        if (names == null) return ~0;
        if (mask == 0) throw field.error("Empty mode selection");
        return mask;
    }

    private RecipeRequirement<?, ?, ?> requirement(JsonField r) {
        JsonField id = r.field("type");
        ResourceType<?, ?, ?> type = types.getById(id.id());
        if (type == null) throw id.error("Unknown resource " + id.text());
        HatchRole role = r.field("io-type").choice(HatchRole.class);
        if (role != HatchRole.INPUT && role != HatchRole.OUTPUT) throw r.field("io-type").error("Expected input or output");
        double chance = r.has("chance") ? r.field("chance").decimal() : 1;
        if (chance < 0 || chance > 1) throw r.field("chance").error("Chance outside [0,1]");
        boolean tick = r.has("per-tick") ? r.flag("per-tick", false) : r.flag("perTick", false);
        JsonObject json = r.object();
        json.addProperty("perTick", tick);
        if (type == BuiltinResources.ITEM || type == BuiltinResources.FLUID || type == BuiltinResources.ENERGY) {
            r.field("amount");
            if (type == BuiltinResources.FLUID) r.field("fluid").text();
            if (type == BuiltinResources.ITEM && !r.has("ore") && !r.has("alternatives")) r.field("item").text();
        }
        if (r.has("amount")) {
            JsonField amount = r.field("amount");
            long n = amount.decode(() -> amount.value.getAsBigDecimal().longValueExact());
            if (n < 0) throw amount.error("Negative amount");
        }
        return r.decode(() -> decode(type, json, role, tick, (float) chance, r.text("selector-tag", "")));
    }

    private static <K, S, H> RecipeRequirement<K, S, H> decode(ResourceType<K, S, H> type, JsonObject json,
            HatchRole role, boolean tick, float chance, String tag) {
        S stack = type.deserializeFromJson(json);
        if (role == HatchRole.OUTPUT && stack instanceof ItemRequirementStack && !((ItemRequirementStack) stack).isExact())
            throw new IllegalArgumentException("Output requires a concrete item");
        return new RecipeRequirement<>(type, role, stack, tick, chance, tag, true, false);
    }

    private static RecipeCondition condition(JsonField c) {
        JsonField type = c.field("type");
        switch (type.text().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "dimension": return new DimensionCondition(c.field("value").integer());
            case "biome": return new BiomeCondition(new ResourceLocation(c.field("value").text()));
            case "time":
            case "time_of_day": return new TimeOfDayCondition(c.field("start").integer(), c.field("end").integer());
            case "height":
            case "altitude": return new AltitudeCondition(c.field("min").integer(), c.field("max").integer());
            case "weather": return new WeatherCondition(c.field("value").choice(WeatherCondition.Weather.class));
            case "custom_data": return new CustomDataCondition(c.field("key").text(), c.field("value").text());
            default: throw type.error("Unknown condition " + type.text());
        }
    }
}
