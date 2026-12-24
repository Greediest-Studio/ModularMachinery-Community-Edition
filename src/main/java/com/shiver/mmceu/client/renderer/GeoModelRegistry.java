package com.shiver.mmceu.client.renderer;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Loader;
import software.bernie.geckolib3.core.*;
import software.bernie.geckolib3.core.builder.*;
import software.bernie.geckolib3.core.controller.AnimationController;
import software.bernie.geckolib3.core.manager.*;
import software.bernie.geckolib3.file.*;
import software.bernie.geckolib3.geo.render.built.*;
import software.bernie.geckolib3.model.AnimatedGeoModel;
import software.bernie.shadowed.eliotlash.molang.MolangParser;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Descriptors survive resource reload. Gecko types are loaded only by the client model path. */
public final class GeoModelRegistry {
    private static final Map<ResourceLocation, Descriptor> MODELS = new ConcurrentHashMap<>();
    private GeoModelRegistry() {}
    public static boolean available() { return Loader.isModLoaded("geckolib3"); }
    public static void register(String name, ResourceLocation model, ResourceLocation texture, ResourceLocation animation) {
        MODELS.put(NamespaceAliases.parse(name), new Descriptor(model, texture, animation));
    }
    public static Model model(MachineDefinition machine) {
        if (machine == null || machine.visual.modelId == null || !available()) return null;
        Descriptor entry = MODELS.get(machine.visual.modelId);
        return entry == null ? null : entry.load();
    }
    public static void reload() {
        if (!available()) return;
        GeckoControllerPipeline.INSTANCE.clear();
        MODELS.replaceAll((id, d) -> new Descriptor(d.model, d.texture, d.animation));
    }
    private static final class Descriptor {
        final ResourceLocation model, texture, animation;
        private Model loaded;
        private boolean attempted;
        Descriptor(ResourceLocation model, ResourceLocation texture, ResourceLocation animation) {
            this.model = model;
            this.texture = texture;
            this.animation = animation;
        }
        Model load() {
            if (!attempted) {
                attempted = true;
                try { loaded = new Model(this); }
                catch (Exception | LinkageError e) { MMCEUMod.LOG.warn("Cannot load controller model " + model, e); }
            }
            return loaded;
        }
    }

    static final class Actor implements IAnimatable {
        private final AnimationFactory factory = new AnimationFactory(this);
        private final TileController tile;
        private final Model model;
        Actor(TileController tile, Model model) { this.tile = tile; this.model = model; }
        @Override public AnimationFactory getFactory() { return factory; }
        @Override public void registerControllers(AnimationData data) {
            data.addAnimationController(new AnimationController<>(this, "controller", 0, event -> {
                String state = tile.animationRunning() ? "working" : "idle";
                if (model.animations.getAnimation(state) == null) return PlayState.STOP;
                event.getController().setAnimation(new AnimationBuilder().addAnimation(state, true));
                return PlayState.CONTINUE;
            }));
        }
    }

    public static final class Model extends AnimatedGeoModel<Actor> {
        private final Descriptor descriptor;
        private final GeoModel live;
        final AnimationFile animations;
        Model(Descriptor descriptor) throws Exception {
            this.descriptor = descriptor;
            live = rest();
            if (live == null) throw new IllegalStateException("Empty geometry");
            for (GeoBone bone : live.topLevelBones) registerBone(bone);
            animations = descriptor.animation == null ? null : new AnimationFileLoader().loadAllAnimations(
                    new MolangParser(), descriptor.animation, Minecraft.getMinecraft().getResourceManager());
        }
        GeoModel rest() {
            return new GeoModelLoader().loadModel(Minecraft.getMinecraft().getResourceManager(), descriptor.model);
        }
        @Override public GeoModel getModel(ResourceLocation id) { return live; }
        @Override public Animation getAnimation(String name, IAnimatable actor) {
            return animations == null ? null : animations.getAnimation(name);
        }
        public ResourceLocation getModelLocation() { return descriptor.model; }
        public ResourceLocation getTextureLocation() { return descriptor.texture; }
        public ResourceLocation getAnimationFileLocation() { return descriptor.animation; }
        @Override public ResourceLocation getModelLocation(Actor actor) { return descriptor.model; }
        @Override public ResourceLocation getTextureLocation(Actor actor) { return descriptor.texture; }
        @Override public ResourceLocation getAnimationFileLocation(Actor actor) { return descriptor.animation; }
    }
}
