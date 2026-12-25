package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.ParameterizedFusionSource;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Loader;

public final class BuiltinAdapterPlugin {
    public interface Factory {
        RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types);
    }

    private final Predicate<String> loaded;
    private final ClassLoader loader;
    private final Supplier<ParameterizedFusionSource<?>> dragonResearch;

    public BuiltinAdapterPlugin() {
        this(Loader::isModLoaded);
    }

    public BuiltinAdapterPlugin(Predicate<String> loaded) {
        this(loaded, BuiltinAdapterPlugin.class.getClassLoader(), null);
    }

    public BuiltinAdapterPlugin(
            Predicate<String> loaded, ClassLoader loader, Supplier<ParameterizedFusionSource<?>> dragonResearch) {
        this.loaded = loaded;
        this.loader = loader;
        this.dragonResearch = dragonResearch;
    }

    public void register(AdapterRegistry registry, ResourceTypeRegistry types) {
        registry.register(new VanillaFurnaceAdapter());
        optional(
                registry,
                types,
                "draconicevolution",
                "DraconicEvolutionAdapters",
                "fusion_crafting_basic",
                "fusion_crafting_wyvern",
                "fusion_crafting_awakened",
                "fusion_crafting_chaotic");
        if (loaded.test("dragonresearch")) {
            ResourceLocation id = new ResourceLocation("dragonresearch", "fusion_crafting");
            registry.register(id, () -> {
                if (dragonResearch != null) {
                    return dragonResearch.get();
                }
                if (loaded.test("draconicevolution")) {
                    return resolve("DraconicEvolutionAdapters", id, types);
                }
                throw new IllegalStateException("Dragon Research requires a fusion source or the DE fusion API");
            });
        }
        optional(registry, types, "enderio", "EnderIOAdapters", "alloy_smelter");
        optional(
                registry,
                types,
                "thermalexpansion",
                "ThermalExpansionAdapters",
                "pulverizer",
                "centrifuge",
                "compactor_plate",
                "compactor_gear",
                "crucible",
                "insolator",
                "insolator_tree");
        optional(
                registry,
                types,
                "nuclearcraft",
                "NuclearCraftAdapters",
                "alloy_furnace",
                "centrifuge",
                "chemical_reactor",
                "electrolyzer",
                "infuser",
                "ingot_former",
                "melter",
                "separator");
        optional(registry, types, "ic2", "IC2Adapters", "te_compressor", "te_macerator");
        optional(registry, types, "tconstruct", "TConstructAdapters", "smeltery_alloy", "smeltery_melting");
        optional(registry, types, "thaumcraft", "ThaumcraftAdapters", "infusion_matrix");
    }

    private void optional(
            AdapterRegistry registry, ResourceTypeRegistry types, String mod, String factory, String... paths) {
        if (!loaded.test(mod)) {
            return;
        }
        for (String path : paths) {
            ResourceLocation id = new ResourceLocation(mod, path);
            registry.register(id, () -> resolve(factory, id, types));
        }
    }

    private RecipeSource<?> resolve(String name, ResourceLocation id, ResourceTypeRegistry types) {
        try {
            return Class.forName("com.shiver.mmceu.compat.adapter." + name, false, loader)
                    .asSubclass(Factory.class)
                    .getDeclaredConstructor()
                    .newInstance()
                    .create(id, types);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("Cannot load recipe adapter " + id, e);
        }
    }
}
