package com.shiver.mmceu.recipe.adapter;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import net.minecraft.util.ResourceLocation;

public final class AdapterBinding {
    public final ResourceLocation machine, source;
    public final AdapterRuleSpec global;
    public final List<AdapterRuleSpec> rules;

    private AdapterBinding(Builder b) {
        machine = b.machine;
        source = b.source;
        global = b.global;
        rules = Collections.unmodifiableList(new ArrayList<>(b.rules));
    }

    public static Builder builder(String machine, String source) {
        return new Builder(NamespaceAliases.parse(machine), NamespaceAliases.parse(source));
    }

    public static final class Builder {
        private final ResourceLocation machine, source;
        private AdapterRuleSpec global = AdapterRuleSpec.builder().build();
        private final List<AdapterRuleSpec> rules = new ArrayList<>();

        public Builder(ResourceLocation machine, ResourceLocation source) {
            this.machine = NamespaceAliases.normalize(machine);
            this.source = NamespaceAliases.normalize(source);
        }

        public Builder global(AdapterRuleSpec spec) {
            if (!spec.unconditional()) {
                throw new IllegalArgumentException("Global modifiers cannot have filters");
            }
            global = spec;
            return this;
        }

        public Builder rule(AdapterRuleSpec spec) {
            rules.add(Objects.requireNonNull(spec));
            return this;
        }

        public AdapterBinding build() {
            return new AdapterBinding(this);
        }
    }
}
