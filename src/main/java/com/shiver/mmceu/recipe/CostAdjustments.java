package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;

final class CostAdjustments {
    private static final class Change {
        double add, chanceAdd, chanceScale = 1;
    }

    private final Map<String, Change> entries = new LinkedHashMap<>();

    private static String key(ResourceType<?, ?, ?> type, boolean input) {
        return (input ? "in/" : "out/") + type.id();
    }

    void adjust(ResourceType<?, ?, ?> type, boolean input, double add, double chanceAdd, double chanceScale) {
        Change change = entries.computeIfAbsent(key(type, input), ignored -> new Change());
        change.add += add;
        change.chanceAdd += chanceAdd;
        change.chanceScale *= chanceScale;
    }

    private final List<RecipeRequirement<?, ?, ?>> additional = new ArrayList<>();
    private ResourceTypeRegistry registry;

    void add(RecipeRequirement<?, ?, ?> line, ResourceTypeRegistry types) {
        if (types.getById(line.type.id()) != line.type) {
            throw new IllegalArgumentException("Unknown type " + line.type.id());
        }
        registry = types;
        additional.add(line);
    }

    static CostAdjustments combine(
            CostAdjustments local,
            com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers modifiers,
            ResourceTypeRegistry types) {
        if (modifiers.adjustments.isEmpty()) {
            return local;
        }
        CostAdjustments result = local == null ? new CostAdjustments() : local.copy();
        for (var f : modifiers.adjustments) {
            ResourceType<?, ?, ?> type = types.getByOrdinal(f.ordinal);
            result.adjust(type, true, f.inputAdd, f.inputChanceAdd, f.inputChanceScale);
            result.adjust(type, false, f.outputAdd, f.outputChanceAdd, f.outputChanceScale);
        }
        return result;
    }

    CostAdjustments copy() {
        CostAdjustments result = new CostAdjustments();
        result.registry = registry;
        result.additional.addAll(additional);
        entries.forEach((key, old) -> result.entries.put(key, copy(old)));
        return result;
    }

    private static Change copy(Change old) {
        Change c = new Change();
        c.add = old.add;
        c.chanceAdd = old.chanceAdd;
        c.chanceScale = old.chanceScale;
        return c;
    }

    CompiledRecipe apply(CompiledRecipe recipe) {
        if (!additional.isEmpty()) {
            recipe = recipe.withAdditional(additional, registry::ordinalOf);
        }
        return entries.isEmpty() ? recipe : new CompiledRecipe(recipe, this::applyLine);
    }

    private static <K, S, H> NBTTagCompound saveLine(RecipeRequirement<K, S, H> line) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Type", line.type.id().toString());
        tag.setString("Role", line.io.name());
        tag.setString("Tag", line.selectorTag);
        tag.setFloat("Chance", line.chance);
        tag.setBoolean("Fixed", line.fixedAmount);
        ByteBuf buffer = Unpooled.buffer();
        try {
            line.type.writeStack(buffer, line.stack);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            tag.setByteArray("Stack", bytes);
        } finally {
            buffer.release();
        }
        return tag;
    }

    private static <K, S, H> RecipeRequirement<K, S, H> readLine(NBTTagCompound data, ResourceType<K, S, H> type) {
        ByteBuf buffer = Unpooled.wrappedBuffer(data.getByteArray("Stack"));
        try {
            return new RecipeRequirement<>(
                    type,
                    HatchRole.valueOf(data.getString("Role")),
                    type.readStack(buffer),
                    false,
                    data.getFloat("Chance"),
                    data.getString("Tag"),
                    false,
                    false,
                    data.getBoolean("Fixed"));
        } finally {
            buffer.release();
        }
    }

    private RecipeRequirement<?, ?, ?> applyLine(RecipeRequirement<?, ?, ?> line) {
        Change change = entries.get(key(line.type, line.io == HatchRole.INPUT));
        return change == null ? line : line.adjusted(change.add, change.chanceAdd, change.chanceScale);
    }

    NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        entries.forEach((name, c) -> {
            NBTTagCompound data = new NBTTagCompound();
            data.setDouble("Add", c.add);
            data.setDouble("ChanceAdd", c.chanceAdd);
            data.setDouble("ChanceScale", c.chanceScale);
            tag.setTag(name, data);
        });
        if (!additional.isEmpty()) {
            NBTTagList lines = new NBTTagList();
            for (RecipeRequirement<?, ?, ?> line : additional) {
                lines.appendTag(saveLine(line));
            }
            tag.setTag("Additional", lines);
        }
        return tag;
    }

    static CostAdjustments read(NBTTagCompound tag, ResourceTypeRegistry types) {
        CostAdjustments result = new CostAdjustments();
        NBTTagList lines = tag.getTagList("Additional", 10);
        for (int i = 0; i < lines.tagCount(); i++) {
            NBTTagCompound line = lines.getCompoundTagAt(i);
            result.add(readLine(line, types.getById(new ResourceLocation(line.getString("Type")))), types);
        }
        for (String key : tag.getKeySet()) {
            if ("Additional".equals(key)) {
                continue;
            }
            NBTTagCompound data = tag.getCompoundTag(key);
            Change c = new Change();
            c.add = data.getDouble("Add");
            c.chanceAdd = data.getDouble("ChanceAdd");
            c.chanceScale = data.getDouble("ChanceScale");
            result.entries.put(key, c);
        }
        return result;
    }
}
