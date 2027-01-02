package com.shiver.mmceu.compat;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraftforge.fml.common.Loader;

public final class CompatPluginManager {
    private final Predicate<String> modLoaded;
    private final ClassLoader loader;
    private final Map<String, String> definitions = new LinkedHashMap<>();
    private final Map<String, ICompatPlugin> active = new LinkedHashMap<>();
    private final Map<String, Throwable> failures = new LinkedHashMap<>();

    public CompatPluginManager() {
        this(Loader::isModLoaded);
    }

    public CompatPluginManager(Predicate<String> modLoaded) {
        this(modLoaded, CompatPluginManager.class.getClassLoader());
    }

    public CompatPluginManager(Predicate<String> modLoaded, ClassLoader loader) {
        this.modLoaded = Objects.requireNonNull(modLoaded);
        this.loader = Objects.requireNonNull(loader);
    }

    public CompatPluginManager register(String modId, String className) {
        if (definitions.putIfAbsent(Objects.requireNonNull(modId), Objects.requireNonNull(className)) != null) {
            throw new IllegalStateException("Duplicate plugin " + modId);
        }
        return this;
    }

    public CompatPluginManager registerDefaults() {
        return register("mekanism", "com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin")
                .register("thaumcraft", "com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin")
                .register("appliedenergistics2", "com.shiver.mmceu.compat.ae2.AE2CompatPlugin")
                .register("astralsorcery", "com.shiver.mmceu.compat.magic.astralsorcery.AstralSorceryPlugin")
                .register("bloodmagic", "com.shiver.mmceu.compat.magic.bloodmagic.BloodMagicPlugin")
                .register("botania", "com.shiver.mmceu.compat.magic.botania.BotaniaPlugin")
                .register("naturesaura", "com.shiver.mmceu.compat.magic.naturesaura.NaturesAuraPlugin")
                .register(
                        "thaumicaugmentation",
                        "com.shiver.mmceu.compat.magic.thaumicaugmentation.ThaumicAugmentationPlugin")
                .register("theoneprobe", "com.shiver.mmceu.compat.top.TopCompatPlugin")
                .register("fluxnetworks", "com.shiver.mmceu.compat.fluxnetworks.FluxNetworksCompatPlugin")
                .register("redstoneflux", "com.shiver.mmceu.compat.rf.RFCompatPlugin")
                .register("sereneseasons", "com.shiver.mmceu.compat.sereneseasons.SereneSeasonsPlugin")
                .register("abyssalcraft", "com.shiver.mmceu.compat.abyssalcraft.AbyssalCraftPlugin")
                .register("embers", "com.shiver.mmceu.compat.embers.EmbersPlugin")
                .register("iceandfire", "com.shiver.mmceu.compat.iceandfire.IceAndFirePlugin")
                .register("nuclearcraft", "com.shiver.mmceu.compat.nuclearcraft.NuclearCraftPlugin");
    }

    public Map<String, Throwable> failures() {
        return Collections.unmodifiableMap(failures);
    }

    public Map<String, ICompatPlugin> active() {
        return Collections.unmodifiableMap(active);
    }

    public void registerTiles(HatchRegistry hatches) {
        for (Map.Entry<String, ICompatPlugin> entry : active.entrySet()) {
            try {
                entry.getValue().registerTiles(hatches);
            } catch (RuntimeException | LinkageError ex) {
                failures.putIfAbsent(entry.getKey(), ex);
                if (com.shiver.mmceu.MMCEUMod.LOG != null) {
                    com.shiver.mmceu.MMCEUMod.LOG.error(
                            "Compat plugin {} failed during registerTiles", entry.getKey(), ex);
                }
            }
        }
    }

    public void registerClient() {
        for (Map.Entry<String, ICompatPlugin> entry : active.entrySet()) {
            try {
                entry.getValue().registerClient();
            } catch (RuntimeException | LinkageError ex) {
                failures.putIfAbsent(entry.getKey(), ex);
                if (com.shiver.mmceu.MMCEUMod.LOG != null) {
                    com.shiver.mmceu.MMCEUMod.LOG.error(
                            "Compat plugin {} failed during registerClient", entry.getKey(), ex);
                }
            }
        }
    }

    public void load(ResourceTypeRegistry resources, HatchRegistry hatches) {
        for (Map.Entry<String, String> entry : definitions.entrySet()) {
            String id = entry.getKey();
            if (active.containsKey(id) || failures.containsKey(id)) {
                continue;
            }
            try {
                if (!modLoaded.test(id)) {
                    continue;
                }
                ICompatPlugin plugin = Class.forName(entry.getValue(), false, loader)
                        .asSubclass(ICompatPlugin.class)
                        .getDeclaredConstructor()
                        .newInstance();
                if (!id.equals(plugin.modId())) {
                    throw new IllegalStateException("Unexpected mod ID " + plugin.modId());
                }
                plugin.setModLoadedPredicate(modLoaded);

                ResourceTypeRegistry staged = new ResourceTypeRegistry();
                for (ResourceType<?, ?, ?> type : resources.all()) {
                    staged.register(type);
                }
                HatchRegistry specs = new HatchRegistry();
                for (HatchSpec spec : hatches.all()) {
                    specs.register(spec);
                }
                plugin.registerResources(staged);
                plugin.registerHatches(specs);
                plugin.init();
                for (int i = resources.size(); i < staged.size(); i++) {
                    resources.register(staged.getByOrdinal(i));
                }
                for (HatchSpec spec : specs.all()) {
                    HatchSpec existing = hatches.getById(spec.id());
                    if (existing == null) {
                        hatches.register(spec);
                    } else if (existing != spec) {
                        hatches.replace(spec);
                    }
                }
                active.put(id, plugin);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                failures.put(id, ex);
            }
        }
    }
}
