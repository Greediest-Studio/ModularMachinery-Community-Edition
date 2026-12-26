package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.BlockDescriptions;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.machine.component.ModifierLedger.Factor;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.spec.StructureModifierSpec;
import com.shiver.mmceu.structure.spec.StructureOffset;
import java.util.*;
import java.util.stream.IntStream;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;

final class MachineJsonParser {
    private final ResourceTypeRegistry types;
    private final Map<String, List<String>> variables;

    MachineJsonParser(ResourceTypeRegistry types) {
        this(types, Collections.emptyMap());
    }

    MachineJsonParser(ResourceTypeRegistry types, Map<String, List<String>> variables) {
        this.types = types;
        this.variables = variables == null ? Collections.emptyMap() : variables;
    }

    MachineDefinitionIR parse(String file, JsonField root) {
        ResourceLocation id = root.field(root.has("registryName") ? "registryName" : "registryname")
                .id();
        try {
            return parseMachine(file, root, id);
        } catch (JsonField.Invalid invalid) {
            throw new JsonField.Invalid(invalid.path, id + " - " + invalid.getMessage());
        }
    }

    private MachineDefinitionIR parseMachine(String file, JsonField root, ResourceLocation id) {
        String display = root.text("localizedname", root.text("localizedName", id.getPath()));
        int color = root.has("color")
                ? color(root.field("color"))
                : (MMCEUConfig.current.client.generalCasingColor & 0xffffff);
        boolean factoryOnly = root.flag("factory-only", false);
        boolean hasFactory = root.flag(
                "has-factory", root.has("max-threads") || MMCEUConfig.current.factory.enableFactoryControllerByDefault);
        boolean factory = factoryOnly || hasFactory;
        int slots = root.number(
                "max-threads", factory ? Math.max(1, MMCEUConfig.current.factory.defaultFactoryMaxThread) : 1);
        if (slots < 1) {
            throw root.field("max-threads").error("Expected positive slot count");
        }
        List<String> modes = new ArrayList<>();
        for (JsonField mode : root.entries("modes")) {
            String name = mode.text();
            if (modes.contains(name)) {
                throw mode.error("Duplicate mode");
            }
            modes.add(name);
        }
        if (modes.size() > 32 && modes.stream().anyMatch(name -> !name.contains("="))) {
            throw root.field("modes").error("More than 32 legacy modes");
        }
        List<String> coreThreads = new ArrayList<>();
        for (JsonField thread : root.entries("core-threads")) {
            String name = thread.text().trim();
            if (!name.isEmpty()) {
                coreThreads.add(name);
            }
        }
        int effectiveSlots = factory ? slots : 1;
        MachineMeta meta = new MachineMeta(
                id,
                "machine." + id.getNamespace() + "." + id.getPath(),
                display,
                color,
                modes,
                effectiveSlots,
                root.flag("requires-blueprint", false),
                Collections.emptyList(),
                coreThreads,
                Collections.emptyMap(),
                hasFactory,
                factoryOnly);
        StructureBlueprint.Builder blueprint = StructureBlueprint.builder();
        placements(root, blueprint);
        for (JsonField slice : root.entries("dynamic-patterns")) {
            String startKey = slice.has("structure-size-offset-start") ? "structure-size-offset-start" : "start";
            int[] start = slice.has(startKey) ? vector(slice.field(startKey)) : new int[3];
            DynamicPatternSpec.Builder pattern = DynamicPatternSpec.builder(
                            slice.field("name").text())
                    .start(start[0], start[1], start[2])
                    .repeats(slice.number("minSize", 0), slice.field("maxSize").integer());
            if (slice.has("faces")) {
                List<JsonField> faces = slice.field("faces").list();
                if (faces.isEmpty()) {
                    throw slice.field("faces").error("Empty faces list");
                }
                for (JsonField face : faces) {
                    pattern.face(face.choice(EnumFacing.class));
                }
            }
            String stepKey = slice.has("structure-size-offset") ? "structure-size-offset" : "step";
            if (slice.has(stepKey)) {
                int[] step = vector(slice.field(stepKey));
                pattern.step(step[0], step[1], step[2]);
            }
            placements(slice, pattern);
            if (slice.has("parts-end")) {
                List<JsonField> end = slice.field("parts-end").list();
                if (end.isEmpty()) {
                    throw slice.field("parts-end").error("Empty end slice");
                }
                for (JsonField part : end) {
                    place(part, pattern.end(), false);
                }
            }
            blueprint.dynamic(slice.decode(pattern::build));
        }
        int defaultMaxParallel = Math.max(1, MMCEUConfig.current.parallel.maxMachineParallelism);
        int parallel = root.number("maxParallel", root.number("max-parallelism", defaultMaxParallel));
        int internal = root.number("internalParallelism", root.number("internal-parallelism", 1));
        if (internal < 0) {
            throw root.field(root.has("internalParallelism") ? "internalParallelism" : "internal-parallelism")
                    .error("Expected nonnegative internal parallelism");
        }
        if (parallel < 1) {
            throw root.field(root.has("maxParallel") ? "maxParallel" : "max-parallelism")
                    .error("Expected positive parallel limit");
        }
        MachineBehaviorSpec behavior = new MachineBehaviorSpec(
                root.flag("parallelizable", MMCEUConfig.current.parallel.machineParallelizeEnabledByDefault),
                internal,
                Math.max(internal, parallel),
                root.has("failure-action")
                        ? root.field("failure-action").choice(MachineBehaviorSpec.FailurePolicy.class)
                        : MachineBehaviorSpec.FailurePolicy.STILL,
                Collections.emptyList(),
                root.flag("ignore-output-overflow", false),
                root.flag("evenParallelismDistribution", root.flag("even-parallelism-distribution", false)));
        ResourceLocation ctrlBg = optionalTexture(root, "controller-gui-background");
        ResourceLocation factoryBg = optionalTexture(root, "factory-gui-background");
        MachineVisualSpec visual = new MachineVisualSpec(
                root.has("model") ? root.field("model").id() : null,
                root.flag(
                        root.has("hide-components-when-formed") ? "hide-components-when-formed" : "hide-structure",
                        false),
                root.has("controller-bounding-box") ? bounds(root.field("controller-bounding-box")) : null,
                color,
                ctrlBg,
                factoryBg);
        return new MachineDefinitionIR(file, meta, root.field("parts").decode(blueprint::build), behavior, visual);
    }

    private static ResourceLocation optionalTexture(JsonField root, String key) {
        if (!root.has(key)) {
            return null;
        }
        String raw = root.text(key, "").trim();
        return raw.isEmpty() ? null : new ResourceLocation(raw);
    }

    private static int color(JsonField f) {
        int value = f.value.isJsonPrimitive() && f.value.getAsJsonPrimitive().isNumber()
                ? f.integer()
                : f.decode(() -> Integer.parseInt(f.text().replaceFirst("^(#|0[xX])", ""), 16));
        if ((value & 0xff000000) != 0) {
            throw f.error("Invalid RGB");
        }
        return value;
    }

    private static AxisAlignedBB bounds(JsonField f) {
        List<JsonField> values = f.list();
        if (values.size() != 6) {
            throw f.error("Expected six controller bounds");
        }
        return new AxisAlignedBB(
                values.get(0).decimal(),
                values.get(1).decimal(),
                values.get(2).decimal(),
                values.get(3).decimal(),
                values.get(4).decimal(),
                values.get(5).decimal());
    }

    private static int[] vector(JsonField f) {
        if (f.value.isJsonObject()) {
            return new int[] {axis(f, "x")[0], axis(f, "y")[0], axis(f, "z")[0]};
        }
        List<JsonField> fields = f.list();
        if (fields.size() != 3) {
            throw f.error("Expected [x,y,z]");
        }
        return fields.stream().mapToInt(JsonField::integer).toArray();
    }

    private static int[] axis(JsonField part, String name) {
        if (!part.has(name)) {
            return new int[] {0};
        }
        JsonField f = part.field(name);
        int limit = "y".equals(name) ? StructureOffset.MAX_VERTICAL : StructureOffset.MAX_HORIZONTAL;
        int[] result;
        if (f.value.isJsonArray()) {
            result = f.list().stream().mapToInt(JsonField::integer).toArray();
        } else if (f.value.isJsonObject()) {
            int min = f.field("min").integer(), max = f.field("max").integer();
            if (max < min || min < -limit || max > limit) {
                throw f.error("Invalid " + name + " range " + min + ".." + max + ", expected -" + limit + ".." + limit);
            }
            result = IntStream.rangeClosed(min, max).toArray();
        } else {
            result = new int[] {f.integer()};
        }
        if (result.length == 0) {
            throw f.error("Invalid axis size");
        }
        for (int n : result) {
            if (n < -limit || n > limit) {
                throw f.error("Invalid " + name + " offset " + n + ", expected -" + limit + ".." + limit);
            }
        }
        return result;
    }

    private void placements(JsonField root, StructureBlueprint.Placements<?> builder) {
        for (JsonField part : root.field("parts").list()) {
            place(part, builder, false);
        }
        for (JsonField modifier : root.entries("modifiers")) {
            place(modifier, builder, true);
        }
    }

    private void place(JsonField part, StructureBlueprint.Placements<?> builder, boolean modifier) {
        JsonField elements = part.field("elements");
        BlockMatcher matcher = elements.decode(() -> matcher(elements));
        if (part.has("nbt")) {
            matcher = matcher.withNbt(part.field("nbt").nbt());
        }
        if (part.has("preview-nbt")) {
            matcher = matcher.withPreviewNbt(part.field("preview-nbt").nbt());
        }
        String tag = part.text("tag", part.text("selector-tag", null));
        Integer group = part.has("group") ? part.field("group").integer() : null;
        FunctionalSlotKind kind = modifier
                ? FunctionalSlotKind.MODIFIER
                : part.has("kind")
                        ? part.field("kind").choice(FunctionalSlotKind.class)
                        : tag != null || group != null || LegacyBlockAliases.containsHatch(matcher)
                                ? FunctionalSlotKind.HATCH
                                : null;
        List<Factor> factors = kind == FunctionalSlotKind.MODIFIER ? modifierData(part) : Collections.emptyList();
        String name = kind == FunctionalSlotKind.MODIFIER ? part.text("description", part.text("name", tag)) : null;
        int[] xs = axis(part, "x"), ys = axis(part, "y"), zs = axis(part, "z");
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int y : ys) {
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        if (maxY - minY >= StructureOffset.MAX_HEIGHT) {
            throw part.field("y")
                    .error("Structure height " + (maxY - minY + 1) + " exceeds " + StructureOffset.MAX_HEIGHT);
        }
        for (int x : xs) {
            for (int y : ys) {
                for (int z : zs) {
                    if (builder instanceof StructureBlueprint.Builder && (x | y | z) == 0) {
                        continue;
                    }
                    if (!modifier) {
                        builder.replace(x, y, z, matcher, kind, tag, group, null);
                    }
                    if (kind == FunctionalSlotKind.MODIFIER) {
                        builder.modifier(new StructureModifierSpec(
                                name, Collections.singletonMap(new BlockPos(x, y, z), matcher), factors));
                    }
                }
            }
        }
    }

    private List<Factor> modifierData(JsonField part) {
        JsonField f =
                part.has("modifier") ? part.field("modifier") : part.has("modifiers") ? part.field("modifiers") : part;
        List<JsonField> factors = f.value.isJsonArray() ? f.list() : Collections.singletonList(f);
        List<Factor> result = new ArrayList<>();
        for (JsonField factor : factors) {
            int operation = factor.number("operation", 1);
            if (operation != 0 && operation != 1) {
                throw factor.error("Expected operation 0 or 1");
            }
            boolean add = operation == 0, chance = factor.flag("affectChance", false);
            ResourceLocation id = factor.has("target")
                    ? factor.field("target").id()
                    : factor.has("type") ? factor.field("type").id() : NamespaceAliases.parse("item");
            int index = types.ordinalOf(id);
            boolean time = id.equals(NamespaceAliases.parse("duration"));
            if (!time && index < 0) {
                throw factor.error("Unknown modifier resource " + id);
            }
            double neutral = add ? 0 : 1;
            double in = factor.has("input") ? factor.field("input").decimal() : neutral;
            double out = factor.has("output") ? factor.field("output").decimal() : neutral;
            double ticks = factor.has("duration") ? factor.field("duration").decimal() : neutral;
            if (factor.has("multiplier") || factor.has("value")) {
                double amount = factor.field(factor.has("multiplier") ? "multiplier" : "value")
                        .decimal();
                if (time) {
                    ticks = add ? ticks + amount : ticks * amount;
                } else if ("output".equalsIgnoreCase(factor.text("io-type", factor.text("io", "input")))) {
                    out = add ? out + amount : out * amount;
                } else {
                    in = add ? in + amount : in * amount;
                }
            }
            boolean multiply = !chance && !add;
            boolean adjust = !chance && add;
            result.add(new Factor(
                    time ? 0 : index,
                    multiply ? in : 1,
                    multiply ? out : 1,
                    multiply ? ticks : 1,
                    adjust ? ticks : 0,
                    adjust ? in : 0,
                    adjust ? out : 0,
                    chance && add ? in : 0,
                    chance && add ? out : 0,
                    chance && !add ? in : 1,
                    chance && !add ? out : 1));
        }
        return result;
    }

    private BlockMatcher matcher(JsonField field) {
        List<JsonField> values = field.value.isJsonArray() ? field.list() : Collections.singletonList(field);
        List<String> expanded = new ArrayList<>();
        for (JsonField value : values) {
            expandVariable(value.text(), expanded, new HashSet<>(), value);
        }
        return BlockDescriptions.parse(expanded);
    }

    private void expandVariable(String entry, List<String> out, Set<String> visiting, JsonField field) {
        List<String> replacement = variables.get(entry);
        if (replacement == null) {
            out.add(entry);
            return;
        }
        if (!visiting.add(entry)) {
            throw field.error("Cyclic variable reference: " + entry);
        }
        try {
            for (String child : replacement) {
                expandVariable(child, out, visiting, field);
            }
        } finally {
            visiting.remove(entry);
        }
    }
}
