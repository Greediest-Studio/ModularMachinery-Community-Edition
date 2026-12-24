package com.shiver.mmceu.hatch;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** One declaration per UTF-8 file. Directory loads publish only after all definitions validate. */
public final class HatchJsonLoader {
    public static final Path DEFAULT_DIRECTORY = Paths.get("config", MMCEUConstants.MODID, "hatches");
    private final JsonObject data;
    private final Set<String> fields = new HashSet<>(Arrays.asList("id", "role", "tier", "color", "colorable",
            "resource", "type", "selectorTag", "defaultGroupId", "autoIOInterval"));

    private HatchJsonLoader(JsonObject data) { this.data = data; }

    public static int loadDefault(HatchRegistry registry) throws IOException {
        if (Files.notExists(DEFAULT_DIRECTORY)) return 0;
        return load(DEFAULT_DIRECTORY, registry);
    }

    public static int load(Path path, HatchRegistry registry) throws IOException {
        HatchRegistry pending = new HatchRegistry();
        if (Files.isDirectory(path)) {
            try (Stream<Path> files = Files.list(path)) {
                List<Path> ordered = files.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".json"))
                        .sorted().collect(Collectors.toList());
                for (Path file : ordered) readFile(file, pending, registry);
            }
        } else {
            readFile(path, pending, registry);
        }
        for (HatchSpec spec : pending.all()) registry.register(spec);
        return pending.size();
    }

    private static void readFile(Path file, HatchRegistry target, HatchRegistry existing) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            HatchSpec spec = parse(reader);
            checkDuplicate(spec, existing);
            checkDuplicate(spec, target);
            target.register(spec);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(file + " " + ex.getMessage(), ex);
        }
    }

    public static HatchSpec load(Reader reader, HatchRegistry registry) {
        HatchSpec spec = parse(reader);
        checkDuplicate(spec, registry);
        return registry.register(spec);
    }

    private static void checkDuplicate(HatchSpec spec, HatchRegistry registry) {
        if (registry.getById(spec.id()) != null) throw error("id", "duplicate hatch " + spec.id());
    }

    public static HatchSpec parse(Reader reader) {
        try {
            JsonElement json = new JsonParser().parse(reader);
            if (!json.isJsonObject()) throw new IllegalArgumentException("$ expected a hatch object");
            return new HatchJsonLoader(json.getAsJsonObject()).build();
        } catch (JsonParseException ex) {
            throw new IllegalArgumentException("$ invalid JSON: " + ex.getMessage(), ex);
        }
    }

    private HatchSpec build() {
        String name = string("id");
        if (!name.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) throw error("id", "invalid identifier " + name);
        HatchRole role = enumValue("role", HatchRole.class);
        HatchTier tier = data.has("tier") ? enumValue("tier", HatchTier.class) : HatchTier.CUSTOM;
        HatchSpec.Builder spec = HatchSpec.builder(NamespaceAliases.parse(name).toString()).role(role).tier(tier)
                .colorable(bool("colorable", true));
        if (data.has("color")) spec.color(color());
        if (data.has("defaultGroupId")) spec.defaultGroupId((int) number("defaultGroupId", 0, Integer.MAX_VALUE));
        if (data.has("selectorTag")) spec.selectorTag(string("selectorTag"));

        String field = alternative("resource", "type");
        ResourceLocation resource = NamespaceAliases.parse(string(field));
        if (resource.equals(BuiltinResources.ITEM.id())) {
            fields.addAll(Arrays.asList("slots", "maxStack", "maxSlotStackSize"));
            int slots = positive("slots");
            String stackKey = alternative("maxStack", "maxSlotStackSize");
            int limit = data.has(stackKey) ? positive(stackKey) : 64;
            spec.resource(BuiltinResources.ITEM).behavior(StorageBehaviors.items(slots, limit))
                    .guiSchema(HatchGuiSchema.itemSlots(slots));
        } else if (resource.equals(BuiltinResources.FLUID.id())) {
            fields.addAll(Arrays.asList("tanks", "capacity", "oneFluidOneSlot"));
            int tanks = data.has("tanks") ? positive("tanks") : 1;
            spec.resource(BuiltinResources.FLUID)
                    .behavior(StorageBehaviors.fluids(tanks, positive("capacity"), bool("oneFluidOneSlot", false)))
                    .guiSchema(HatchGuiSchema.multiFluidTanks(tanks));
        } else if (resource.equals(BuiltinResources.ENERGY.id())) {
            fields.addAll(Arrays.asList("capacity", "transferRate", "maxReceive", "maxExtract"));
            long capacity = number("capacity", 1, Long.MAX_VALUE);
            long rate = data.has("transferRate") ? number("transferRate", 1, Long.MAX_VALUE) : capacity;
            long receive = data.has("maxReceive") ? number("maxReceive", 0, Long.MAX_VALUE) : rate;
            long extract = data.has("maxExtract") ? number("maxExtract", 0, Long.MAX_VALUE) : rate;
            spec.resource(BuiltinResources.ENERGY).behavior(StorageBehaviors.energy(capacity, receive, extract))
                    .guiSchema(HatchGuiSchema.energyBar());
        } else {
            throw error(field, "unknown resource " + resource);
        }
        if (data.has("autoIOInterval")) {
            if (role != HatchRole.INPUT && role != HatchRole.OUTPUT) {
                throw error("autoIOInterval", "automatic IO requires INPUT or OUTPUT");
            }
            spec.behavior(new AutoIOBehavior(positive("autoIOInterval")));
        }
        for (java.util.Map.Entry<String, JsonElement> entry : data.entrySet()) {
            if (!fields.contains(entry.getKey())) throw error(entry.getKey(), "unexpected field");
        }
        return spec.build();
    }

    private String alternative(String primary, String alias) {
        if (!data.has(alias)) return primary;
        if (data.has(primary)) throw error(alias, "already specified as " + primary);
        return alias;
    }

    private int color() {
        JsonPrimitive color = primitive("color");
        if (color.isNumber()) return (int) number("color", 0, 0xffffff);
        String text = string("color");
        if (!text.matches("(#|0[xX])?[0-9a-fA-F]{6}")) throw error("color", "expected RGB or #RRGGBB");
        return Integer.parseInt(text.substring(text.length() - 6), 16);
    }

    private <T extends Enum<T>> T enumValue(String key, Class<T> type) {
        String value = string(key);
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw error(key, "unknown value " + value);
        }
    }

    private int positive(String key) { return (int) number(key, 1, Integer.MAX_VALUE); }

    private long number(String key, long min, long max) {
        JsonPrimitive value = primitive(key);
        if (!value.isNumber()) throw error(key, "expected integer");
        try {
            long result = value.getAsBigDecimal().longValueExact();
            if (result >= min && result <= max) return result;
        } catch (ArithmeticException | NumberFormatException ex) {
            throw error(key, "expected a whole number within long range");
        }
        throw error(key, "expected " + min + ".." + max);
    }

    private boolean bool(String key, boolean fallback) {
        if (!data.has(key)) return fallback;
        JsonPrimitive value = primitive(key);
        if (!value.isBoolean()) throw error(key, "expected boolean");
        return value.getAsBoolean();
    }

    private String string(String key) {
        JsonPrimitive value = primitive(key);
        if (!value.isString() || value.getAsString().trim().isEmpty()) throw error(key, "expected non-empty string");
        return value.getAsString();
    }

    private JsonPrimitive primitive(String key) {
        if (!data.has(key)) throw error(key, "required field is missing");
        if (!data.get(key).isJsonPrimitive()) throw error(key, "expected a scalar value");
        return data.getAsJsonPrimitive(key);
    }

    private static IllegalArgumentException error(String key, String message) {
        return new IllegalArgumentException("$." + key + " " + message);
    }
}
