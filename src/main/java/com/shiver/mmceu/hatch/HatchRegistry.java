package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class HatchRegistry {
    public static final HatchRegistry GLOBAL = new HatchRegistry();
    private final Map<ResourceLocation, HatchSpec> entries = new LinkedHashMap<>();

    public HatchSpec register(HatchSpec spec) {
        ResourceLocation id = NamespaceAliases.normalize(spec.id());
        if (entries.putIfAbsent(id, spec) != null) {
            throw new IllegalStateException("Duplicate hatch id " + id);
        }
        return spec;
    }

    public HatchSpec replace(HatchSpec spec) {
        ResourceLocation id = NamespaceAliases.normalize(spec.id());
        if (!entries.containsKey(id)) {
            throw new IllegalStateException("Unknown hatch id " + id);
        }
        entries.put(id, spec);
        return spec;
    }

    @Nullable
    public HatchSpec getById(ResourceLocation id) {
        return entries.get(NamespaceAliases.normalize(id));
    }

    @Nullable
    public HatchSpec getById(String id) {
        return getById(NamespaceAliases.parse(id));
    }

    public Collection<HatchSpec> all() {
        return Collections.unmodifiableCollection(entries.values());
    }

    public int size() {
        return entries.size();
    }

    public List<HatchSpec> byRole(HatchRole role) {
        List<HatchSpec> result = new ArrayList<>();
        for (HatchSpec spec : entries.values()) {
            if (spec.role() == role) {
                result.add(spec);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<HatchSpec> byTier(HatchTier tier) {
        List<HatchSpec> result = new ArrayList<>();
        for (HatchSpec spec : entries.values()) {
            if (spec.tier() == tier) {
                result.add(spec);
            }
        }
        return Collections.unmodifiableList(result);
    }
}
