package com.shiver.mmceu.recipe.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTException;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

final class JsonField {
    static final class Invalid extends IllegalArgumentException {
        final String path;

        Invalid(String path, String message) {
            super(message);
            this.path = path;
        }
    }

    final String path;
    final JsonElement value;

    JsonField(String path, JsonElement value) {
        this.path = path;
        this.value = value;
    }

    Invalid error(String message) {
        return new Invalid(path, message);
    }

    <T> T decode(Supplier<T> parser) {
        try {
            return parser.get();
        } catch (Invalid e) {
            throw e;
        } catch (RuntimeException e) {
            throw error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    JsonObject object() {
        if (!value.isJsonObject()) {
            throw error("Expected object");
        }
        return value.getAsJsonObject();
    }

    boolean has(String name) {
        return object().has(name);
    }

    JsonField field(String name) {
        String child = path + "." + name;
        if (!has(name)) {
            throw new Invalid(child, "Missing required field " + name);
        }
        return new JsonField(child, object().get(name));
    }

    List<JsonField> list() {
        if (!value.isJsonArray()) {
            throw error("Expected array");
        }
        JsonArray array = value.getAsJsonArray();
        List<JsonField> result = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            result.add(new JsonField(path + "[" + i + "]", array.get(i)));
        }
        return result;
    }

    List<JsonField> entries(String name) {
        return has(name) ? field(name).list() : Collections.emptyList();
    }

    String text() {
        if (!value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isString()
                || value.getAsString().trim().isEmpty()) {
            throw error("Expected nonempty string");
        }
        return value.getAsString();
    }

    String text(String key, String fallback) {
        return has(key) ? field(key).text() : fallback;
    }

    ResourceLocation id() {
        String s = text();
        if (!s.matches("([a-z0-9_.-]*:)?[a-z0-9_./-]+")) {
            throw error("Invalid ID " + s);
        }
        return NamespaceAliases.parse(s);
    }

    int integer() {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw error("Expected integer");
        }
        return decode(() -> value.getAsBigDecimal().intValueExact());
    }

    int number(String name, int fallback) {
        return has(name) ? field(name).integer() : fallback;
    }

    double decimal() {
        if (!value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber()
                || !Double.isFinite(value.getAsDouble())) {
            throw error("Expected finite number");
        }
        return value.getAsDouble();
    }

    boolean flag(String name, boolean fallback) {
        if (!has(name)) {
            return fallback;
        }
        JsonField f = field(name);
        if (!f.value.isJsonPrimitive() || !f.value.getAsJsonPrimitive().isBoolean()) {
            throw f.error("Expected boolean");
        }
        return f.value.getAsBoolean();
    }

    <T extends Enum<T>> T choice(Class<T> type) {
        return decode(() -> Enum.valueOf(type, text().toUpperCase(Locale.ROOT).replace('-', '_')));
    }

    NBTTagCompound nbt() {
        try {
            return JsonToNBT.getTagFromJson(value.isJsonObject() ? value.toString() : text());
        } catch (NBTException e) {
            throw error(e.getMessage());
        }
    }
}
