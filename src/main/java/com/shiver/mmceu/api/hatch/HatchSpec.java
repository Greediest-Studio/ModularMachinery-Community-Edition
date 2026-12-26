package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class HatchSpec {
    private final ResourceLocation id;
    private final HatchRole role;
    private final HatchTier tier;
    private final int color, defaultGroupId;
    private final boolean colorable, requiresTick, translucent;
    private final int lightLevel;
    private final String selectorTag;
    private final HatchGuiSchema guiSchema;
    private final List<Tooltip> tooltips;

    public static final class Tooltip {
        public final String key;
        public final List<Long> values;

        private Tooltip(String key, long[] values) {
            this.key = Objects.requireNonNull(key);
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
        lightLevel = b.lightLevel;
        defaultGroupId = b.group;
        selectorTag = b.selectorTag;
        guiSchema = b.gui;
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
        private int lightLevel;
        private int group;
        private String selectorTag = "";
        private HatchGuiSchema gui = HatchGuiSchema.none();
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

        public Builder tooltip(String key, long... values) {
            tooltips.add(new Tooltip(key, values));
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
