package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.event.*;
import crafttweaker.CraftTweakerAPI;
import java.util.function.Function;

// The signature snapshot reads declared methods, so the registered classes keep their typed entry points.
abstract class UpgradeBuilder<U extends MachineUpgrade, B> {
    final U machineUpgrade;

    UpgradeBuilder(U machineUpgrade) {
        this.machineUpgrade = machineUpgrade;
    }

    abstract B self();

    final B compatible(String[] names) {
        for (String id : names) machineUpgrade.getType().addCompatibleMachine(id);
        return self();
    }

    final B incompatible(String[] names) {
        for (String id : names) machineUpgrade.getType().addIncompatibleMachine(id);
        return self();
    }

    final B on(Class<? extends MachineEvent> type, UpgradeEventHandlerCT handler) {
        machineUpgrade.addEventHandler(type, handler);
        return self();
    }

    private <E extends MachineEvent> B onPhase(
            Class<E> type, Function<E, Phase> phase, Phase expected, UpgradeEventHandlerCT handler) {
        return on(type, (event, upgrade) -> {
            if (phase.apply(type.cast(event)) == expected) handler.handle(event, upgrade);
        });
    }

    final B recipeCheck(Phase phase, UpgradeEventHandlerCT handler) {
        return onPhase(RecipeCheckEvent.class, event -> event.phase, phase, handler);
    }

    final B recipeTick(Phase phase, UpgradeEventHandlerCT handler) {
        return onPhase(RecipeTickEvent.class, event -> event.phase, phase, handler);
    }

    final B factoryTick(Phase phase, UpgradeEventHandlerCT handler) {
        return onPhase(FactoryRecipeTickEvent.class, event -> event.phase, phase, handler);
    }

    final B machineTick(Phase phase, UpgradeEventHandlerCT handler) {
        return onPhase(MachineTickEvent.class, event -> event.phase, phase, handler);
    }

    final B legacyCheck(UpgradeEventHandlerCT handler) {
        CraftTweakerAPI.logWarning(
                "[ModularMachinery] Deprecated method addRecipeCheckHandler()! Consider using addPostRecipeCheckHandler()");
        return on(RecipeCheckEvent.class, handler);
    }

    final B legacyTick(UpgradeEventHandlerCT handler) {
        CraftTweakerAPI.logWarning(
                "[ModularMachinery] Deprecated method addTickHandler()! Consider using addPostTickHandler()");
        return recipeTick(Phase.END, handler);
    }

    final void register() {
        RegistryUpgrade.registerUpgrade(machineUpgrade.getType().getName(), machineUpgrade);
    }
}
