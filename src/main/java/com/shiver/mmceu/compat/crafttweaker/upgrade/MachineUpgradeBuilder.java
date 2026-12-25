package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.callback.IFunction;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeFailureEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeFinishEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeStartEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeTickEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineStructureFormedEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineStructureUpdateEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineTickEvent;
import com.shiver.mmceu.compat.crafttweaker.event.Phase;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeCheckEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeFailureEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeFinishEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeStartEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeTickEvent;
import com.shiver.mmceu.compat.crafttweaker.event.SmartInterfaceUpdateEvent;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import crafttweaker.CraftTweakerAPI;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineUpgradeBuilder")
public class MachineUpgradeBuilder {
    private final SimpleMachineUpgrade machineUpgrade;

    public MachineUpgradeBuilder(final SimpleMachineUpgrade machineUpgrade) {
        this.machineUpgrade = machineUpgrade;
    }

    @ZenMethod
    public static MachineUpgradeBuilder newBuilder(String name, String localizedName, float level, int maxStack) {
        if (RegistryUpgrade.getUpgrade(name) != null) {
            CraftTweakerAPI.logError("[ModularMachinery] Already registered SimpleMachineUpgrade " + name + '!');
            return null;
        }
        return new MachineUpgradeBuilder(
                new SimpleMachineUpgrade(new UpgradeType(name, localizedName, level, maxStack)));
    }

    @ZenMethod
    public MachineUpgradeBuilder addDescriptions(String... descriptions) {
        for (final String desc : descriptions) {
            machineUpgrade.addDescription(desc);
        }
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder setBusGUIDescriptionHandler(IFunction<SimpleMachineUpgrade, String[]> handler) {
        machineUpgrade.setBusGUIDescriptionHandler(handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addCompatibleMachines(String... machineNames) {
        for (String id : machineNames) {
            machineUpgrade.getType().addCompatibleMachine(id);
        }
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addIncompatibleMachines(String... machineNames) {
        for (String id : machineNames) {
            machineUpgrade.getType().addIncompatibleMachine(id);
        }
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addModifier(boolean stackAble, String modifierKey, RecipeModifier modifier) {
        machineUpgrade.addStaticModifier(stackAble, modifierKey, modifier);
        return this;
    }

    @Deprecated
    @ZenMethod
    public MachineUpgradeBuilder addRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        CraftTweakerAPI.logWarning(
                "[ModularMachinery] Deprecated method addRecipeCheckHandler()! Consider using addPostRecipeCheckHandler()");
        addEventHandler(RecipeCheckEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addPreRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeCheckEvent.class, (event, upgrade) -> {
            if (((RecipeCheckEvent) event).phase != Phase.START) {
                return;
            }
            handler.handle(event, upgrade);
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addPostRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeCheckEvent.class, (event, upgrade) -> {
            if (((RecipeCheckEvent) event).phase != Phase.END) {
                return;
            }
            handler.handle(event, upgrade);
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipeStartHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeStartEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipePreTickHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeTickEvent.class, (event, upgrade) -> {
            if (((RecipeTickEvent) event).phase == Phase.START) {
                handler.handle(event, upgrade);
            }
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipePostTickHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeTickEvent.class, (event, upgrade) -> {
            if (((RecipeTickEvent) event).phase == Phase.END) {
                handler.handle(event, upgrade);
            }
        });
        return this;
    }

    @ZenMethod
    @Deprecated
    public MachineUpgradeBuilder addRecipeTickHandler(UpgradeEventHandlerCT handler) {
        CraftTweakerAPI.logWarning(
                "[ModularMachinery] Deprecated method addTickHandler()! Consider using addPostTickHandler()");
        return addRecipePostTickHandler(handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipeFailureHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeFailureEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipeFinishHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(RecipeFinishEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipeStartHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(FactoryRecipeStartEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipePreTickHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(FactoryRecipeTickEvent.class, (event, upgrade) -> {
            if (((FactoryRecipeTickEvent) event).phase == Phase.START) {
                handler.handle(event, upgrade);
            }
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipePostTickHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(FactoryRecipeTickEvent.class, (event, upgrade) -> {
            if (((FactoryRecipeTickEvent) event).phase == Phase.END) {
                handler.handle(event, upgrade);
            }
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipeFailureHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(FactoryRecipeFailureEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipeFinishHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(FactoryRecipeFinishEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addMachinePreTickHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(MachineTickEvent.class, (event, upgrade) -> {
            if (((MachineTickEvent) event).phase == Phase.START) {
                handler.handle(event, upgrade);
            }
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addMachinePostTickHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(MachineTickEvent.class, (event, upgrade) -> {
            if (((MachineTickEvent) event).phase == Phase.END) {
                handler.handle(event, upgrade);
            }
        });
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addStructureFormedHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(MachineStructureFormedEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addStructureUpdateHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(MachineStructureUpdateEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addControllerGUIRenderHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(ControllerGUIRenderEvent.class, handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addSmartInterfaceUpdateHandler(UpgradeEventHandlerCT handler) {
        addEventHandler(SmartInterfaceUpdateEvent.class, handler);
        return this;
    }

    @ZenMethod
    public void buildAndRegister() {
        RegistryUpgrade.registerUpgrade(machineUpgrade.getType().getName(), machineUpgrade);
    }

    private <E extends MachineEvent> void addEventHandler(Class<E> eventClass, UpgradeEventHandlerCT handler) {
        machineUpgrade.addEventHandler(eventClass, handler);
    }
}
