package com.shiver.mmceu.client.renderer.geo;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import software.bernie.geckolib3.core.*;
import software.bernie.geckolib3.core.builder.*;
import software.bernie.geckolib3.core.controller.AnimationController;
import software.bernie.geckolib3.core.event.predicate.AnimationEvent;
import software.bernie.geckolib3.core.manager.*;
import software.bernie.geckolib3.file.*;
import software.bernie.geckolib3.geo.render.built.*;
import software.bernie.geckolib3.model.AnimatedGeoModel;
import software.bernie.shadowed.eliotlash.molang.MolangParser;

public final class GeoModelRegistry {
    public interface ScriptEventBridge {
        @Nullable
        ResourceLocation resolveModelOverride(TileController tile);

        @Nullable
        AnimationDecision resolveAnimation(TileController tile, String currentModelName, AnimationEvent<?> event);
    }

    public static final class AnimationDecision {
        public final List<AnimationStep> steps;
        public final boolean stop;

        public AnimationDecision(List<AnimationStep> steps, boolean stop) {
            this.steps = steps;
            this.stop = stop;
        }
    }

    public static final class AnimationStep {
        public final String name;
        public final boolean loop;

        public AnimationStep(String name, boolean loop) {
            this.name = name;
            this.loop = loop;
        }
    }

    private static final Map<ResourceLocation, Descriptor> MODELS = new ConcurrentHashMap<>();
    private static volatile ScriptEventBridge eventBridge;

    private GeoModelRegistry() {}

    public static void setEventBridge(@Nullable ScriptEventBridge bridge) {
        eventBridge = bridge;
    }

    public static boolean available() {
        return GeckoSupport.available();
    }

    public static void register(
            String name, ResourceLocation model, ResourceLocation texture, ResourceLocation animation) {
        ResourceLocation key = NamespaceAliases.parse(name);
        MODELS.put(key, new Descriptor(key, model, texture, animation));
    }

    @Nullable
    public static ResourceLocation resolveModelId(TileController tile) {
        if (tile == null || tile.structure() == null || tile.structure().definition == null) {
            return null;
        }
        ScriptEventBridge bridge = eventBridge;
        if (bridge != null) {
            ResourceLocation override = bridge.resolveModelOverride(tile);
            if (override != null) {
                return override;
            }
        }
        return tile.structure().definition.visual.modelId;
    }

    public static Model model(TileController tile) {
        if (!available()) {
            return null;
        }
        ResourceLocation id = resolveModelId(tile);
        if (id == null) {
            return null;
        }
        Descriptor entry = MODELS.get(id);
        return entry == null ? null : entry.load();
    }

    public static Model model(MachineDefinition machine) {
        if (machine == null || machine.visual.modelId == null || !available()) {
            return null;
        }
        Descriptor entry = MODELS.get(machine.visual.modelId);
        return entry == null ? null : entry.load();
    }

    public static void reload() {
        if (!available()) {
            return;
        }
        GeckoControllerPipeline.INSTANCE.clear();
        MODELS.replaceAll((id, d) -> new Descriptor(d.id, d.model, d.texture, d.animation));
    }

    private static final class Descriptor {
        final ResourceLocation id, model, texture, animation;
        private Model loaded;
        private boolean attempted;

        Descriptor(ResourceLocation id, ResourceLocation model, ResourceLocation texture, ResourceLocation animation) {
            this.id = id;
            this.model = model;
            this.texture = texture;
            this.animation = animation;
        }

        Model load() {
            if (!attempted) {
                attempted = true;
                try {
                    loaded = new Model(this);
                } catch (Exception | LinkageError e) {
                    MMCEUMod.LOG.warn("Cannot load controller model " + model, e);
                }
            }
            return loaded;
        }
    }

    static PlayState evaluateAnimation(
            TileController tile, String modelName, AnimationFile animations, AnimationEvent<?> event) {
        ScriptEventBridge bridge = eventBridge;
        if (bridge != null) {
            AnimationDecision decision = bridge.resolveAnimation(tile, modelName, event);
            if (decision != null) {
                if (!decision.steps.isEmpty()) {
                    AnimationBuilder builder = new AnimationBuilder();
                    for (AnimationStep step : decision.steps) {
                        if (animations == null || animations.getAnimation(step.name) != null) {
                            builder.addAnimation(step.name, step.loop);
                        }
                    }
                    event.getController().setAnimation(builder);
                }
                return decision.stop ? PlayState.STOP : PlayState.CONTINUE;
            }
        }
        String state = tile.animationRunning() ? "working" : "idle";
        if (animations == null || animations.getAnimation(state) == null) {
            return PlayState.STOP;
        }
        event.getController().setAnimation(new AnimationBuilder().addAnimation(state, true));
        return PlayState.CONTINUE;
    }

    static final class Actor implements IAnimatable {
        private final AnimationFactory factory = new AnimationFactory(this);
        private final TileController tile;
        private final Model model;

        Actor(TileController tile, Model model) {
            this.tile = tile;
            this.model = model;
        }

        @Override
        public AnimationFactory getFactory() {
            return factory;
        }

        @Override
        public void registerControllers(AnimationData data) {
            data.addAnimationController(new AnimationController<>(
                    this,
                    "controller",
                    0,
                    event -> evaluateAnimation(tile, model.registeredName(), model.animations, event)));
        }
    }

    public static final class Model extends AnimatedGeoModel<Actor> {
        private final Descriptor descriptor;
        private final GeoModel live;
        final AnimationFile animations;

        Model(Descriptor descriptor) throws Exception {
            this.descriptor = descriptor;
            live = rest();
            if (live == null) {
                throw new IllegalStateException("Empty geometry");
            }
            for (GeoBone bone : live.topLevelBones) {
                registerBone(bone);
            }
            animations = descriptor.animation == null
                    ? null
                    : new AnimationFileLoader()
                            .loadAllAnimations(
                                    new MolangParser(),
                                    descriptor.animation,
                                    Minecraft.getMinecraft().getResourceManager());
        }

        String registeredName() {
            return descriptor.id.getPath();
        }

        GeoModel rest() {
            return new GeoModelLoader().loadModel(Minecraft.getMinecraft().getResourceManager(), descriptor.model);
        }

        @Override
        public GeoModel getModel(ResourceLocation id) {
            return live;
        }

        @Override
        public Animation getAnimation(String name, IAnimatable actor) {
            return animations == null ? null : animations.getAnimation(name);
        }

        public ResourceLocation getModelLocation() {
            return descriptor.model;
        }

        public ResourceLocation getTextureLocation() {
            return descriptor.texture;
        }

        public ResourceLocation getAnimationFileLocation() {
            return descriptor.animation;
        }

        @Override
        public ResourceLocation getModelLocation(Actor actor) {
            return descriptor.model;
        }

        @Override
        public ResourceLocation getTextureLocation(Actor actor) {
            return descriptor.texture;
        }

        @Override
        public ResourceLocation getAnimationFileLocation(Actor actor) {
            return descriptor.animation;
        }
    }
}
