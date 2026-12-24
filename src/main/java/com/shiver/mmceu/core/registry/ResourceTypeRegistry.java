package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.api.resource.ResourceType;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Build on one thread before publishing. Ordinals are local to this instance and registration order. */
public final class ResourceTypeRegistry {
    public static final ResourceTypeRegistry GLOBAL = new ResourceTypeRegistry();

    private final Object2IntOpenHashMap<ResourceLocation> ordinals = new Object2IntOpenHashMap<>();
    private final List<ResourceType<?, ?, ?>> types = new ArrayList<>();
    private final List<ResourceType<?, ?, ?>> view = Collections.unmodifiableList(types);
    private boolean frozen;

    public ResourceTypeRegistry() {
        ordinals.defaultReturnValue(-1);
    }

    public int register(ResourceType<?, ?, ?> type) {
        if (frozen) throw new IllegalStateException("Frozen resource registry");
        ResourceLocation id = NamespaceAliases.normalize(type.id());
        if (ordinals.containsKey(id)) throw new IllegalStateException("Duplicate resource type " + id);
        int ordinal = types.size();
        types.add(type);
        ordinals.put(id, ordinal);
        return ordinal;
    }

    public int ordinalOf(ResourceLocation id) {
        return ordinals.getInt(NamespaceAliases.normalize(id));
    }

    public int ordinalOf(ResourceType<?, ?, ?> type) { return ordinalOf(type.id()); }

    @Nullable
    public ResourceType<?, ?, ?> getById(ResourceLocation id) {
        int ordinal = ordinalOf(id);
        return ordinal < 0 ? null : getByOrdinal(ordinal);
    }

    public ResourceType<?, ?, ?> getByOrdinal(int ordinal) { return types.get(ordinal); }

    public List<ResourceType<?, ?, ?>> all() { return view; }

    public int size() { return types.size(); }

    /** Keep the ordinal table stable if an optional adapter registers a resource in a later generation. */
    public ResourceTypeRegistry frozenCopy() {
        if (frozen) return this;
        ResourceTypeRegistry copy = new ResourceTypeRegistry();
        for (ResourceType<?, ?, ?> type : types) copy.register(type);
        copy.frozen = true;
        return copy;
    }
}
