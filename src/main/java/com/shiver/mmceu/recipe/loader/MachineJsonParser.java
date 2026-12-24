package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.structure.*;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

import java.util.*;
import java.util.stream.IntStream;

final class MachineJsonParser {
    private final ResourceTypeRegistry types;
    MachineJsonParser(ResourceTypeRegistry types) { this.types = types; }

    MachineDefinitionIR parse(String file, JsonField root) {
        ResourceLocation id = root.field(root.has("registryName") ? "registryName" : "registryname").id();
        String display = root.text("localizedname", root.text("localizedName", id.getPath()));
        int color = root.has("color") ? color(root.field("color")) : 0xffffff;
        boolean factory = root.flag("has-factory", root.has("max-threads"));
        int slots = root.number("max-threads", factory ? 2 : 1);
        if (slots < 1) throw root.field("max-threads").error("Expected positive slot count");
        List<String> modes = new ArrayList<>();
        for (JsonField mode : root.entries("modes")) {
            String name = mode.text();
            if (modes.size() == 32 || modes.contains(name)) throw mode.error("Duplicate mode or more than 32 modes");
            modes.add(name);
        }
        MachineMeta meta = new MachineMeta(id, "machine." + id.getNamespace() + "." + id.getPath(),
                display, color, modes, factory ? slots : 1, root.flag("requires-blueprint", false));
        StructureBlueprint.Builder blueprint = StructureBlueprint.builder();
        placements(root, blueprint);
        for (JsonField slice : root.entries("dynamic-patterns")) {
            int[] start = vector(slice.field("start")), step = vector(slice.field("step"));
            DynamicPatternSpec.Builder pattern = DynamicPatternSpec.builder(slice.field("name").text())
                    .start(start[0], start[1], start[2]).step(step[0], step[1], step[2])
                    .repeats(slice.number("minSize", 0), slice.field("maxSize").integer());
            placements(slice, pattern);
            blueprint.dynamic(slice.decode(pattern::build));
        }
        int parallel = root.number("maxParallel", 1);
        if (parallel < 1) throw root.field("maxParallel").error("Expected positive parallel limit");
        MachineBehaviorSpec behavior = new MachineBehaviorSpec(parallel, root.has("failure-action")
                ? root.field("failure-action").choice(MachineBehaviorSpec.FailurePolicy.class)
                : MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), root.flag("ignore-output-overflow", false));
        MachineVisualSpec visual = new MachineVisualSpec(root.has("model") ? root.field("model").id() : null,
                root.flag("hide-structure", false), null, color);
        return new MachineDefinitionIR(file, meta, root.field("parts").decode(blueprint::build), behavior, visual);
    }

    private static int color(JsonField f) {
        int value = f.value.isJsonPrimitive() && f.value.getAsJsonPrimitive().isNumber() ? f.integer()
                : f.decode(() -> Integer.parseInt(f.text().replaceFirst("^(#|0[xX])", ""), 16));
        if ((value & 0xff000000) != 0) throw f.error("Invalid RGB");
        return value;
    }

    private static int[] vector(JsonField f) {
        List<JsonField> fields = f.list();
        if (fields.size() != 3) throw f.error("Expected [x,y,z]");
        return fields.stream().mapToInt(JsonField::integer).toArray();
    }

    private static int[] axis(JsonField part, String name) {
        if (!part.has(name)) return new int[]{0};
        JsonField f = part.field(name);
        int[] result;
        if (f.value.isJsonArray()) result = f.list().stream().mapToInt(JsonField::integer).toArray();
        else if (f.value.isJsonObject()) {
            int min = f.field("min").integer(), max = f.field("max").integer();
            if (max < min || (long) max - min >= StructureBlueprint.MAX_EDGE) throw f.error("Invalid coordinate range");
            result = IntStream.rangeClosed(min, max).toArray();
        } else result = new int[]{f.integer()};
        if (result.length == 0 || result.length > StructureBlueprint.MAX_EDGE) throw f.error("Invalid axis size");
        for (int n : result) if (n <= -160 || n >= 160) throw f.error("Coordinate outside structure bounds");
        return result;
    }

    private void placements(JsonField root, StructureBlueprint.Placements<?> builder) {
        for (JsonField part : root.field("parts").list()) place(part, builder, false);
        for (JsonField modifier : root.entries("modifiers")) place(modifier, builder, true);
    }

    private void place(JsonField part, StructureBlueprint.Placements<?> builder, boolean modifier) {
        JsonField elements = part.field("elements");
        BlockMatcher matcher = elements.decode(() -> matcher(elements));
        if (part.has("nbt")) matcher = matcher.withNbt(part.field("nbt").nbt());
        String tag = part.text("tag", part.text("selector-tag", null));
        Integer group = part.has("group") ? part.field("group").integer() : null;
        FunctionalSlotKind kind = modifier ? FunctionalSlotKind.MODIFIER : part.has("kind")
                ? part.field("kind").choice(FunctionalSlotKind.class)
                : tag != null || group != null ? FunctionalSlotKind.HATCH : null;
        NBTTagCompound data = kind == FunctionalSlotKind.MODIFIER ? modifierData(part) : null;
        int[] xs = axis(part, "x"), ys = axis(part, "y"), zs = axis(part, "z");
        for (int x : xs) for (int y : ys) for (int z : zs) {
            if (kind == null) builder.place(x, y, z, matcher);
            else builder.slot(x, y, z, matcher, kind, tag, group, data);
        }
    }

    private NBTTagCompound modifierData(JsonField part) {
        JsonField f = part.has("modifier") ? part.field("modifier") : part.has("modifiers") ? part.field("modifiers") : part;
        List<JsonField> factors = f.value.isJsonArray() ? f.list() : Collections.singletonList(f);
        int ordinal = -1;
        double input = 1, output = 1, duration = 1;
        for (JsonField factor : factors) {
            if (factor.number("operation", 1) != 1 || factor.flag("affectChance", false))
                throw factor.error("Structure factors support multiplicative amount or duration modifiers only");
            ResourceLocation id = factor.has("target") ? factor.field("target").id()
                    : factor.has("type") ? factor.field("type").id() : NamespaceAliases.parse("item");
            int index = types.ordinalOf(id);
            boolean time = id.equals(NamespaceAliases.parse("duration"));
            if (!time) {
                if (index < 0 || ordinal >= 0 && ordinal != index)
                    throw factor.error("Expected a single registered resource per modifier slot");
                ordinal = index;
            }
            if (factor.has("input")) input *= factor.field("input").decimal();
            if (factor.has("output")) output *= factor.field("output").decimal();
            if (factor.has("duration")) duration *= factor.field("duration").decimal();
            if (factor.has("multiplier")) {
                double amount = factor.field("multiplier").decimal();
                if (time) duration *= amount;
                else if ("output".equalsIgnoreCase(factor.text("io-type", factor.text("io", "input")))) output *= amount;
                else input *= amount;
            }
        }
        if (input < 0 || output < 0 || duration <= 0 || !Double.isFinite(input + output + duration))
            throw f.error("Invalid modifier factors");
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("Type", Math.max(0, ordinal));
        data.setDouble("Input", input);
        data.setDouble("Output", output);
        data.setDouble("Duration", duration);
        return data;
    }

    private static BlockMatcher matcher(JsonField field) {
        List<JsonField> values = field.value.isJsonArray() ? field.list() : Collections.singletonList(field);
        List<IBlockState> states = new ArrayList<>();
        for (JsonField value : values) {
            String desc = value.text();
            int at = desc.indexOf('@'), bracket = desc.indexOf('[');
            int sep = at >= 0 ? at : bracket;
            String name = sep < 0 ? desc : desc.substring(0, sep);
            ResourceLocation id = NamespaceAliases.parse(name);
            if (!Block.REGISTRY.containsKey(id)) throw value.error("Unknown block " + id);
            Block block = Block.REGISTRY.getObject(id);
            if (sep < 0 || desc.endsWith("@*") || desc.endsWith("@-1") || desc.endsWith("[*]")) {
                if (values.size() == 1) return BlockMatcher.wildcard(block);
                states.addAll(block.getBlockState().getValidStates());
            } else if (at >= 0) {
                int meta = value.decode(() -> Integer.parseInt(desc.substring(at + 1)));
                if (meta < 0 || meta > 15) throw value.error("Metadata outside [0,15]");
                states.add(value.decode(() -> block.getStateFromMeta(meta)));
            } else {
                if (!desc.endsWith("]")) throw value.error("Unclosed block properties");
                IBlockState state = block.getDefaultState();
                for (String pair : desc.substring(bracket + 1, desc.length() - 1).split(",")) {
                    String[] property = pair.trim().split("=", 2);
                    IProperty<?> key = block.getBlockState().getProperty(property[0]);
                    if (key == null || property.length != 2) throw value.error("Unknown property " + pair);
                    state = apply(state, key, property[1], value);
                }
                states.add(state);
            }
        }
        return BlockMatcher.of(states.toArray(new IBlockState[0]));
    }

    private static <T extends Comparable<T>> IBlockState apply(IBlockState state, IProperty<T> key, String name, JsonField field) {
        T parsed = key.parseValue(name).orNull();
        if (parsed == null) throw field.error("Invalid value " + name + " for " + key.getName());
        return state.withProperty(key, parsed);
    }
}
