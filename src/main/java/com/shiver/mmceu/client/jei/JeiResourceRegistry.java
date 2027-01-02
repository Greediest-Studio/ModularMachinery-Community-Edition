package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.util.ResourceLocation;

public final class JeiResourceRegistry {
    public interface Module {
        void register(JeiResourceRegistry registry);

        default void registerModPlugin(IModRegistry registry) {}
    }

    private static final String[][] COMPAT_MODULES = {
        {"mekanism", "com.shiver.mmceu.client.jei.compat.MekanismJeiModule"},
        {"bloodmagic", "com.shiver.mmceu.client.jei.compat.BloodMagicJeiModule"},
        {"thaumcraft", "com.shiver.mmceu.client.jei.compat.ThaumcraftJeiModule"},
        {"astralsorcery", "com.shiver.mmceu.client.jei.compat.AstralJeiModule"},
        {"naturesaura", "com.shiver.mmceu.client.jei.compat.NaturesAuraJeiModule"},
        {"botania", "com.shiver.mmceu.client.jei.compat.BotaniaJeiModule"},
        {"thaumicaugmentation", "com.shiver.mmceu.client.jei.compat.ThaumicAugJeiModule"},
        {"sereneseasons", "com.shiver.mmceu.client.jei.compat.SereneSeasonsJeiModule"},
        {"abyssalcraft", "com.shiver.mmceu.client.jei.compat.AbyssalCraftJeiModule"},
        {"embers", "com.shiver.mmceu.client.jei.compat.EmbersJeiModule"},
        {"iceandfire", "com.shiver.mmceu.client.jei.compat.IceAndFireJeiModule"},
        {"nuclearcraft", "com.shiver.mmceu.client.jei.compat.NuclearCraftJeiModule"},
    };

    private static final JeiResourceRegistry GLOBAL = new JeiResourceRegistry();

    private final Map<ResourceLocation, JeiResourceAdapter<?>> adapters = new LinkedHashMap<>();
    private final List<Module> modules = new ArrayList<>();
    private boolean initialized;

    private JeiResourceRegistry() {}

    public static JeiResourceRegistry global() {
        GLOBAL.ensureInitialized();
        return GLOBAL;
    }

    private synchronized void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        BuiltinJeiAdapters.register(this);
        for (String[] entry : COMPAT_MODULES) {
            if (!JeiNumberFormat.isModLoaded(entry[0])) {
                continue;
            }
            try {
                Module module = (Module)
                        Class.forName(entry[1]).getDeclaredConstructor().newInstance();
                module.register(this);
                modules.add(module);
            } catch (Throwable t) {
                MMCEUMod.LOG.warn("Failed to load JEI compat module {} for mod {}", entry[1], entry[0], t);
            }
        }
    }

    public void register(JeiResourceAdapter<?> adapter) {
        adapters.put(NamespaceAliases.normalize(adapter.resourceId()), adapter);
    }

    @Nullable
    public JeiResourceAdapter<?> unregister(ResourceLocation resourceId) {
        return adapters.remove(NamespaceAliases.normalize(resourceId));
    }

    @Nullable
    public JeiResourceAdapter<?> get(ResourceLocation resourceId) {
        return adapters.get(NamespaceAliases.normalize(resourceId));
    }

    @Nullable
    public static RecipeJeiEntry<?> createEntry(RecipeRequirement<?, ?, ?> req) {
        JeiResourceAdapter<?> adapter = global().get(req.type.id());
        return adapter == null ? null : adapter.createEntry(req);
    }

    public void registerIngredients(IModIngredientRegistration registry) {
        for (JeiResourceAdapter<?> adapter : adapters.values()) {
            adapter.registerIngredient(registry);
        }
    }

    public void registerModPlugins(IModRegistry registry) {
        for (Module module : modules) {
            module.registerModPlugin(registry);
        }
    }
}
