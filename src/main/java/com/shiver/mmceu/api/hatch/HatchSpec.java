package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextFormatting;

public final class HatchSpec {
    private static final IntSupplier DEFAULT_MAX_FILTER_TARGET = () -> Integer.MAX_VALUE;

    private final ResourceLocation id;
    private final HatchRole role;
    private final HatchTier tier;
    private final int color, defaultGroupId;
    private final boolean colorable, requiresTick, translucent, preservesNbtOnDrop, readOnlyGuiBuffer;
    private final boolean comparator, cutoutHollow, fixedRole, externalEnergy;
    private final float hardness, resistance;
    private final int lightLevel;
    private final String selectorTag;
    private final HatchGuiSchema guiSchema;
    private final Indicator indicator;

    public enum Indicator {
        NONE,
        NEEDS_MAINTENANCE,
        OBSTRUCTED
    }

    public Indicator indicator() {
        return indicator;
    }

    @Nullable
    private final ModelSpec modelSpec;

    @Nullable
    private final String guiFactoryKey;

    @Nullable
    private final String dropNbtTooltipKey;

    private final IntSupplier maxFilterTarget;
    private final List<Tooltip> tooltips;

    public static final class ModelSpec {
        public final String blockStatePath;
        public final String variant;
        public final String itemModelPath;

        public ModelSpec(String blockStatePath, String variant, String itemModelPath) {
            this.blockStatePath = Objects.requireNonNull(blockStatePath);
            this.variant = Objects.requireNonNull(variant);
            this.itemModelPath = Objects.requireNonNull(itemModelPath);
        }
    }

    public static final class Tooltip {
        public final String key;
        public final List<Long> values;

        public final TextFormatting color;
        private final Supplier<String> text;

        public Object[] arguments() {
            return text == null ? values.toArray() : new Object[] {text.get()};
        }

        private Tooltip(String key, TextFormatting color, Supplier<String> text, long... values) {
            this.key = Objects.requireNonNull(key);
            this.color = Objects.requireNonNull(color);
            this.text = text;
            List<Long> copy = new ArrayList<>(values.length);
            for (long value : values) {
                copy.add(value);
            }
            this.values = Collections.unmodifiableList(copy);
        }
    }

    private final List<ResourceType<?, ?, ?>> resources;
    private final List<Supplier<? extends HatchBehavior>> factories;

    private HatchSpec(Builder b) {
        id = b.id;
        role = b.role;
        tier = b.tier;
        color = b.color == null ? tier.defaultColor() : b.color;
        colorable = b.colorable;
        translucent = b.translucent;
        preservesNbtOnDrop = b.preservesNbtOnDrop;
        readOnlyGuiBuffer = b.readOnlyGuiBuffer;
        fixedRole = b.fixedRole;
        externalEnergy = b.externalEnergy;
        hardness = b.hardness;
        resistance = b.resistance;
        comparator = b.comparator;
        cutoutHollow = b.cutoutHollow;
        lightLevel = b.lightLevel;
        defaultGroupId = b.group;
        selectorTag = b.selectorTag;
        guiSchema = b.gui;
        indicator = b.indicator;
        modelSpec = b.modelSpec;
        guiFactoryKey = b.guiFactoryKey;
        dropNbtTooltipKey = b.dropNbtTooltipKey;
        maxFilterTarget = b.maxFilterTarget;
        tooltips = Collections.unmodifiableList(new ArrayList<>(b.tooltips));
        resources = Collections.unmodifiableList(new ArrayList<>(b.resources));
        factories = Collections.unmodifiableList(new ArrayList<>(b.factories));
        boolean tick = false;
        for (Supplier<? extends HatchBehavior> factory : factories) {
            tick |= Objects.requireNonNull(factory.get(), "behavior").requiresTick();
        }
        requiresTick = tick;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public ResourceLocation id() {
        return id;
    }

    public HatchRole role() {
        return role;
    }

    public HatchTier tier() {
        return tier;
    }

    public int color() {
        return color;
    }

    public boolean colorable() {
        return colorable;
    }

    public boolean requiresTick() {
        return requiresTick;
    }

    public boolean translucent() {
        return translucent;
    }

    public boolean preservesNbtOnDrop() {
        return preservesNbtOnDrop;
    }

    public boolean readOnlyGuiBuffer() {
        return readOnlyGuiBuffer;
    }

    public boolean fixedRole() {
        return fixedRole;
    }

    public boolean externalEnergy() {
        return externalEnergy;
    }

    public float hardness() {
        return hardness;
    }

    public float resistance() {
        return resistance;
    }

    public boolean comparator() {
        return comparator;
    }

    public boolean cutoutHollow() {
        return cutoutHollow;
    }

    public int lightLevel() {
        return lightLevel;
    }

    public int defaultGroupId() {
        return defaultGroupId;
    }

    public String selectorTag() {
        return selectorTag;
    }

    public List<Tooltip> tooltips() {
        return tooltips;
    }

    public HatchGuiSchema guiSchema() {
        return guiSchema;
    }

    @Nullable
    public ModelSpec modelSpec() {
        return modelSpec;
    }

    @Nullable
    public String guiFactoryKey() {
        return guiFactoryKey;
    }

    @Nullable
    public String dropNbtTooltipKey() {
        return dropNbtTooltipKey;
    }

    public int maxFilterTarget() {
        return Math.max(0, maxFilterTarget.getAsInt());
    }

    public List<ResourceType<?, ?, ?>> resources() {
        return resources;
    }

    @Nullable
    public ResourceType<?, ?, ?> resource() {
        return resources.isEmpty() ? null : resources.get(0);
    }

    public HatchBehavior[] createBehaviors() {
        HatchBehavior[] result = new HatchBehavior[factories.size()];
        boolean tick = false;
        for (int i = 0; i < result.length; i++) {
            result[i] = Objects.requireNonNull(factories.get(i).get(), "behavior");
            tick |= result[i].requiresTick();
        }
        if (tick != requiresTick) {
            throw new IllegalStateException("Inconsistent tick requirement for " + id);
        }
        return result;
    }

    public static final class Builder {
        private final ResourceLocation id;
        private HatchRole role = HatchRole.INPUT;
        private HatchTier tier = HatchTier.CUSTOM;
        private Integer color;
        private boolean colorable = true;
        private boolean translucent;
        private boolean preservesNbtOnDrop;
        private boolean readOnlyGuiBuffer;
        private boolean comparator = true;
        private boolean cutoutHollow;
        private boolean fixedRole;
        private boolean externalEnergy = true;
        private float hardness = 3;
        private float resistance = 10.0F * 5 / 3;
        private int lightLevel;
        private int group;
        private String selectorTag = "";
        private HatchGuiSchema gui = HatchGuiSchema.none();
        private Indicator indicator = Indicator.NONE;

        @Nullable
        private ModelSpec modelSpec;

        @Nullable
        private String guiFactoryKey;

        @Nullable
        private String dropNbtTooltipKey;

        private IntSupplier maxFilterTarget = DEFAULT_MAX_FILTER_TARGET;
        private final List<Tooltip> tooltips = new ArrayList<>();
        private final List<ResourceType<?, ?, ?>> resources = new ArrayList<>();
        private final List<Supplier<? extends HatchBehavior>> factories = new ArrayList<>();

        private Builder(String name) {
            if (!name.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("Invalid hatch id " + name);
            }
            id = name.indexOf(':') < 0 ? new ResourceLocation("mmceu", name) : new ResourceLocation(name);
        }

        public Builder role(HatchRole value) {
            role = Objects.requireNonNull(value);
            return this;
        }

        public Builder tier(HatchTier value) {
            tier = Objects.requireNonNull(value);
            return this;
        }

        public Builder colorable(boolean value) {
            colorable = value;
            return this;
        }

        public Builder translucent(boolean value) {
            translucent = value;
            return this;
        }

        public Builder preservesNbtOnDrop(boolean value) {
            preservesNbtOnDrop = value;
            return this;
        }

        public Builder readOnlyGuiBuffer(boolean value) {
            readOnlyGuiBuffer = value;
            return this;
        }

        public Builder fixedRole() {
            fixedRole = true;
            return this;
        }

        public Builder internalEnergy() {
            externalEnergy = false;
            return this;
        }

        public Builder strength(float hardness, float resistance) {
            this.hardness = hardness;
            this.resistance = resistance;
            return this;
        }

        public Builder noComparator() {
            comparator = false;
            return this;
        }

        public Builder cutoutHollow() {
            cutoutHollow = true;
            return this;
        }

        public Builder indicator(Indicator value) {
            indicator = Objects.requireNonNull(value);
            return this;
        }

        public Builder lightLevel(int value) {
            if (value < 0 || value > 15) {
                throw new IllegalArgumentException("Light level must be between 0 and 15");
            }
            lightLevel = value;
            return this;
        }

        public Builder selectorTag(String value) {
            selectorTag = Objects.requireNonNull(value);
            return this;
        }

        public Builder guiSchema(HatchGuiSchema value) {
            gui = Objects.requireNonNull(value);
            return this;
        }

        public Builder model(String blockStatePath, String variant, String itemModelPath) {
            modelSpec = new ModelSpec(blockStatePath, variant, itemModelPath);
            return this;
        }

        public Builder model(String blockAndItemPath) {
            return model(blockAndItemPath, "normal", blockAndItemPath);
        }

        public Builder guiFactoryKey(String key) {
            guiFactoryKey = Objects.requireNonNull(key);
            return this;
        }

        public Builder dropNbtTooltip(String key) {
            dropNbtTooltipKey = Objects.requireNonNull(key);
            return this;
        }

        public Builder maxFilterTarget(IntSupplier supplier) {
            maxFilterTarget = Objects.requireNonNull(supplier);
            return this;
        }

        public Builder maxFilterTarget(int value) {
            if (value < 0) {
                throw new IllegalArgumentException("Max filter target must be >= 0");
            }
            maxFilterTarget = () -> value;
            return this;
        }

        public Builder tooltip(String key, long... values) {
            tooltips.add(new Tooltip(key, TextFormatting.GRAY, null, values));
            return this;
        }

        public Builder tooltip(String key, TextFormatting color, @Nullable Supplier<String> value) {
            tooltips.add(new Tooltip(key, color, value));
            return this;
        }

        public Builder defaultGroupId(int value) {
            group = value;
            return this;
        }

        public Builder color(int value) {
            if ((value & 0xff000000) != 0) {
                throw new IllegalArgumentException("Expected RGB color");
            }
            color = value;
            return this;
        }

        public Builder resource(ResourceType<?, ?, ?> type) {
            if (!resources.contains(type)) {
                resources.add(Objects.requireNonNull(type));
            }
            return this;
        }

        public Builder behavior(Supplier<? extends HatchBehavior> factory) {
            factories.add(Objects.requireNonNull(factory));
            return this;
        }

        public Builder behavior(HatchBehavior prototype) {
            return behavior(prototype::newInstance);
        }

        public HatchSpec build() {
            return new HatchSpec(this);
        }
    }
}
