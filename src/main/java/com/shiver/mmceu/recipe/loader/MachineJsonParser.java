package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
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
    private final Map<String, List<String>> variables;
    MachineJsonParser(ResourceTypeRegistry types) { this(types, Collections.emptyMap()); }
    MachineJsonParser(ResourceTypeRegistry types, Map<String, List<String>> variables) {
        this.types = types;
        this.variables = variables == null ? Collections.emptyMap() : variables;
    }

    MachineDefinitionIR parse(String file, JsonField root) {
        ResourceLocation id = root.field(root.has("registryName") ? "registryName" : "registryname").id();
        String display = root.text("localizedname", root.text("localizedName", id.getPath()));
        int color = root.has("color") ? color(root.field("color")) : 0xffffff;
        boolean factoryOnly = root.flag("factory-only", false);
        boolean factory = factoryOnly || root.flag("has-factory", root.has("max-threads"));
        int slots = root.number("max-threads", factory ? 2 : 1);
        if (slots < 1) throw root.field("max-threads").error("Expected positive slot count");
        List<String> modes = new ArrayList<>();
        for (JsonField mode : root.entries("modes")) {
            String name = mode.text();
            if (modes.contains(name)) throw mode.error("Duplicate mode");
            modes.add(name);
        }
        if (modes.size() > 32 && modes.stream().anyMatch(name -> !name.contains("=")))
            throw root.field("modes").error("More than 32 legacy modes");
        List<String> coreThreads = new ArrayList<>();
        for (JsonField thread : root.entries("core-threads")) {
            String name = thread.text().trim();
            if (!name.isEmpty()) coreThreads.add(name);
        }
        int effectiveSlots = Math.max(factory ? slots : 1, coreThreads.size());
        MachineMeta meta = new MachineMeta(id, "machine." + id.getNamespace() + "." + id.getPath(),
                display, color, modes, effectiveSlots, root.flag("requires-blueprint", false),
                Collections.emptyList(), coreThreads);
        StructureBlueprint.Builder blueprint = StructureBlueprint.builder();
        placements(root, blueprint);
        for (JsonField slice : root.entries("dynamic-patterns")) {
            int[] start = slice.has("start") ? vector(slice.field("start")) : new int[]{0, 0, 0};
            int[] step = slice.has("step") ? vector(slice.field("step")) : stepFromFaces(slice);
            DynamicPatternSpec.Builder pattern = DynamicPatternSpec.builder(slice.field("name").text())
                    .start(start[0], start[1], start[2]).step(step[0], step[1], step[2])
                    .repeats(slice.number("minSize", 0), slice.field("maxSize").integer());
            placements(slice, pattern);
            blueprint.dynamic(slice.decode(pattern::build));
        }
        int parallel = root.number("maxParallel", root.number("max-parallelism", MachineBehaviorSpec.DEFAULT_MAX_PARALLELISM));
        int internal = root.number("internalParallelism", root.number("internal-parallelism", 1));
        if (internal < 1) throw root.field(root.has("internalParallelism") ? "internalParallelism" : "internal-parallelism").error("Expected positive internal parallelism");
        if (parallel < 1) throw root.field(root.has("maxParallel") ? "maxParallel" : "max-parallelism").error("Expected positive parallel limit");
        MachineBehaviorSpec behavior = new MachineBehaviorSpec(root.flag("parallelizable", true),
                internal, parallel, root.has("failure-action")
                ? root.field("failure-action").choice(MachineBehaviorSpec.FailurePolicy.class)
                : MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), root.flag("ignore-output-overflow", false),
                root.flag("evenParallelismDistribution", root.flag("even-parallelism-distribution", false)));
        ResourceLocation ctrlBg = optionalTexture(root, "controller-gui-background");
        ResourceLocation factoryBg = optionalTexture(root, "factory-gui-background");
        MachineVisualSpec visual = new MachineVisualSpec(root.has("model") ? root.field("model").id() : null,
                root.flag("hide-structure", false), null, color, ctrlBg, factoryBg);
        return new MachineDefinitionIR(file, meta, root.field("parts").decode(blueprint::build), behavior, visual);
    }

    private static ResourceLocation optionalTexture(JsonField root, String key) {
        if (!root.has(key)) return null;
        String raw = root.text(key, "").trim();
        return raw.isEmpty() ? null : new ResourceLocation(raw);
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
                : tag != null || group != null || LegacyBlockAliases.containsHatch(matcher)
                        ? FunctionalSlotKind.HATCH : null;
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
        double timeAdd = 0, inAdd = 0, outAdd = 0, inChance = 0, outChance = 0, inScale = 1, outScale = 1;
        for (JsonField factor : factors) {
            int operation = factor.number("operation", 1);
            if (operation != 0 && operation != 1) throw factor.error("Expected operation 0 or 1");
            boolean add = operation == 0, chance = factor.flag("affectChance", false);
            ResourceLocation id = factor.has("target") ? factor.field("target").id()
                    : factor.has("type") ? factor.field("type").id() : NamespaceAliases.parse("item");
            int index = types.ordinalOf(id);
            boolean time = id.equals(NamespaceAliases.parse("duration"));
            if (!time) {
                if (index < 0 || ordinal >= 0 && ordinal != index)
                    throw factor.error("Expected a single registered resource per modifier slot");
                ordinal = index;
            }
            double neutral = add ? 0 : 1;
            double in = factor.has("input") ? factor.field("input").decimal() : neutral;
            double out = factor.has("output") ? factor.field("output").decimal() : neutral;
            double ticks = factor.has("duration") ? factor.field("duration").decimal() : neutral;
            if (factor.has("multiplier") || factor.has("value")) {
                double amount = factor.field(factor.has("multiplier") ? "multiplier" : "value").decimal();
                if (time) ticks = add ? ticks + amount : ticks * amount;
                else if ("output".equalsIgnoreCase(factor.text("io-type", factor.text("io", "input"))))
                    out = add ? out + amount : out * amount;
                else in = add ? in + amount : in * amount;
            }
            if (chance && add) { inChance += in; outChance += out; }
            else if (chance) { inScale *= in; outScale *= out; }
            else if (add) { inAdd += in; outAdd += out; timeAdd += ticks; }
            else { input *= in; output *= out; duration *= ticks; }
        }
        if (input < 0 || output < 0 || duration <= 0 || !Double.isFinite(input + output + duration))
            throw f.error("Invalid modifier factors");
        return new com.shiver.mmceu.machine.component.ModifierLedger.Factor(Math.max(0, ordinal),
                input, output, duration, timeAdd, inAdd, outAdd, inChance, outChance, inScale, outScale).write();
    }

    private static int[] stepFromFaces(JsonField slice) {
        if (!slice.has("faces")) throw slice.error("Expected step or faces");
        List<JsonField> faces = slice.field("faces").list();
        if (faces.isEmpty()) throw slice.field("faces").error("Empty faces list");
        String face = faces.get(0).text().toLowerCase(Locale.ROOT);
        return switch (face) {
            case "north" -> new int[]{0, 0, -1};
            case "south" -> new int[]{0, 0, 1};
            case "east" -> new int[]{1, 0, 0};
            case "west" -> new int[]{-1, 0, 0};
            case "up" -> new int[]{0, 1, 0};
            case "down" -> new int[]{0, -1, 0};
            default -> throw faces.get(0).error("Unknown face " + face);
        };
    }

    private BlockMatcher matcher(JsonField field) {
        List<JsonField> values = field.value.isJsonArray() ? field.list() : Collections.singletonList(field);
        List<String> expanded = new ArrayList<>();
        for (JsonField value : values) {
            expandVariable(value.text(), expanded, new HashSet<>(), value);
        }
        List<IBlockState> states = new ArrayList<>();
        for (String desc : expanded) {
            int at = desc.indexOf('@'), bracket = desc.indexOf('[');
            int sep = at >= 0 ? at : bracket;
            String name = sep < 0 ? desc : desc.substring(0, sep);
            ResourceLocation id = NamespaceAliases.parse(name);
            boolean wildcard = sep < 0 || desc.endsWith("@*") || desc.endsWith("@-1") || desc.endsWith("[*]");
            int meta = -1;
            if (!wildcard && at >= 0) {
                meta = field.decode(() -> Integer.parseInt(desc.substring(at + 1)));
                if (meta < 0 || meta > 15) throw field.error("Metadata outside [0,15]");
            }
            if (!Block.REGISTRY.containsKey(id)) {
                List<Block> resolved = LegacyBlockAliases.resolveBlocks(id, meta);
                if (resolved.isEmpty()) throw field.error("Unknown block " + id);
                if (expanded.size() == 1 && resolved.size() == 1) return BlockMatcher.wildcard(resolved.get(0));
                for (Block b : resolved) states.addAll(b.getBlockState().getValidStates());
                continue;
            }
            Block block = Block.REGISTRY.getObject(id);
            if (wildcard) {
                if (expanded.size() == 1) return BlockMatcher.wildcard(block);
                states.addAll(block.getBlockState().getValidStates());
            } else if (at >= 0) {
                int parsedMeta = meta;
                states.add(field.decode(() -> block.getStateFromMeta(parsedMeta)));
            } else {
                if (!desc.endsWith("]")) throw field.error("Unclosed block properties");
                IBlockState state = block.getDefaultState();
                for (String pair : desc.substring(bracket + 1, desc.length() - 1).split(",")) {
                    String[] property = pair.trim().split("=", 2);
                    IProperty<?> key = block.getBlockState().getProperty(property[0]);
                    if (key == null || property.length != 2) throw field.error("Unknown property " + pair);
                    state = apply(state, key, property[1], field);
                }
                states.add(state);
            }
        }
        return BlockMatcher.of(states.toArray(new IBlockState[0]));
    }

    private void expandVariable(String entry, List<String> out, Set<String> visiting, JsonField field) {
        List<String> replacement = variables.get(entry);
        if (replacement == null) {
            out.add(entry);
            return;
        }
        if (!visiting.add(entry)) throw field.error("Cyclic variable reference: " + entry);
        try {
            for (String child : replacement) {
                expandVariable(child, out, visiting, field);
            }
        } finally {
            visiting.remove(entry);
        }
    }

    private static <T extends Comparable<T>> IBlockState apply(IBlockState state, IProperty<T> key, String name, JsonField field) {
        T parsed = key.parseValue(name).orNull();
        if (parsed == null) throw field.error("Invalid value " + name + " for " + key.getName());
        return state.withProperty(key, parsed);
    }
}
