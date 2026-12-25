package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.client.renderer.GeoModelRegistry;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.controller.MachineController;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerModelAnimationEvent;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerModelGetEvent;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.TileController;
import net.minecraft.util.ResourceLocation;
import software.bernie.geckolib3.core.event.predicate.AnimationEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bridges CraftTweaker {@link ControllerModelGetEvent} and {@link ControllerModelAnimationEvent}
 * into {@link GeoModelRegistry}. Machines without registered handlers return {@code null} immediately
 * without allocating any event objects.
 */
public final class GeckoModelEventBridge implements GeoModelRegistry.ScriptEventBridge {
    private static final GeckoModelEventBridge INSTANCE = new GeckoModelEventBridge();

    private GeckoModelEventBridge() {}

    public static void install() {
        GeoModelRegistry.setEventBridge(INSTANCE);
    }

    @Nullable
    private static IMachineController controllerOf(TileController tile) {
        if (tile.driver() instanceof CraftTweakerDriver ct) {
            return ct.controller();
        }
        return null;
    }

    @Override
    @Nullable
    public ResourceLocation resolveModelOverride(TileController tile) {
        ResourceLocation id = tile.machineId();
        if (id == null) return null;
        IMachineController ctrl = controllerOf(tile);
        Iterable<com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade> upgrades =
                ctrl instanceof MachineController mc ? mc.installed() : Collections.emptyList();
        if (!CraftTweakerIRBridge.GLOBAL.handles(id, null, ControllerModelGetEvent.class, upgrades)) {
            return null;
        }
        if (ctrl == null) return null;
        ControllerModelGetEvent event = new ControllerModelGetEvent(ctrl);
        CraftTweakerIRBridge.GLOBAL.postModelEvent(id, ctrl, event);
        String name = event.getModelName();
        return name == null || name.trim().isEmpty() ? null : NamespaceAliases.parse(name.trim());
    }

    @Override
    @Nullable
    public GeoModelRegistry.AnimationDecision resolveAnimation(TileController tile, String currentModelName,
                                                               AnimationEvent<?> animationEvent) {
        ResourceLocation id = tile.machineId();
        if (id == null) return null;
        IMachineController ctrl = controllerOf(tile);
        Iterable<com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade> upgrades =
                ctrl instanceof MachineController mc ? mc.installed() : Collections.emptyList();
        if (!CraftTweakerIRBridge.GLOBAL.handles(id, null, ControllerModelAnimationEvent.class, upgrades)) {
            return null;
        }
        if (ctrl == null) return null;
        ControllerModelAnimationEvent event = new ControllerModelAnimationEvent(ctrl, currentModelName, animationEvent);
        CraftTweakerIRBridge.GLOBAL.postModelEvent(id, ctrl, event);
        List<ControllerModelAnimationEvent.AnimationCT> raw = event.getAnimations();
        List<GeoModelRegistry.AnimationStep> steps = raw.isEmpty() ? Collections.emptyList() : new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            ControllerModelAnimationEvent.AnimationCT ct = raw.get(i);
            steps.add(new GeoModelRegistry.AnimationStep(ct.animationName(), ct.loop()));
        }
        return new GeoModelRegistry.AnimationDecision(steps, event.getPlayState() != 0);
    }
}
