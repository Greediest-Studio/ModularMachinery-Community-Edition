package com.shiver.mmceu.compat.crafttweaker.builder;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemCheckerCT;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemModifierCT;
import com.shiver.mmceu.compat.crafttweaker.callback.DynamicOutputAdder;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeFailureEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeFinishEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeStartEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeTickEvent;
import com.shiver.mmceu.compat.crafttweaker.event.Phase;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeCheckEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeFailureEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeFinishEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeStartEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeTickEvent;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.recipe.adapter.AdapterRuleSpec;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IIngredient;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.liquid.ILiquidStack;
import crafttweaker.api.oredict.IOreDictEntry;
import crafttweaker.util.IEventHandler;
import java.util.*;
import mekanism.common.integration.crafttweaker.gas.IGasStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Optional;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipePrimer")
public class RecipePrimer {
    protected final ResourceLocation id, machine;
    private final int duration, priority;
    private int multipleParallelism = 1, maxParallelismModifier, recipeMaxParallelism = Integer.MAX_VALUE;
    private int maxThreads = Integer.MAX_VALUE;
    private boolean parallelized = MMCEUConfig.current.parallel.recipeParallelizeEnabledByDefault;
    private boolean recipeTick, factoryTick;
    private boolean parallelSet, multipleSet, bonusSet, capSet, maxThreadsSet, visibilitySet;
    protected boolean loadJei = true;
    protected String category = "";
    private String thread = "";
    private final boolean cancelOnFailure;
    private final List<SmartInterfaceRequirement> smart = new ArrayList<>();
    private final Map<String, Integer> modes = new LinkedHashMap<>();
    private final List<RecipeCondition> conditions = new ArrayList<>();
    private final List<PreCheckHook> hooks = new ArrayList<>();
    protected final List<RecipeRequirement<?, ?, ?>> requirements = new ArrayList<>();
    private final List<RecipeOptions> options = new ArrayList<>();
    private final List<String> tooltips = new ArrayList<>();
    private final RecipeCommandContainer.Builder commands = new RecipeCommandContainer.Builder();
    private final RecipeCallbacks.Builder callbacks = new RecipeCallbacks.Builder();

    RecipePrimer(String id, String machine, int duration, int priority, boolean cancelOnFailure) {
        this.id = NamespaceAliases.parse(id);
        this.machine = NamespaceAliases.parse(machine);
        this.duration = duration;
        this.priority = priority;
        this.cancelOnFailure = cancelOnFailure;
    }

    private <T> void on(Class<T> type, IEventHandler<T> handler) {
        callbacks.add(type, handler::handle);
    }

    private RecipeOptions last() {
        return options.get(options.size() - 1);
    }

    private <K, S, H> RecipePrimer line(ResourceType<K, S, H> type, HatchRole io, S stack, boolean tick) {
        requirements.add(new RecipeRequirement<>(type, io, stack, tick, 1, "", true, false));
        options.add(new RecipeOptions());
        return this;
    }

    private static <K, S, H> RecipeRequirement<K, S, H> edit(
            RecipeRequirement<K, S, H> line, Float chance, String tag) {
        return new RecipeRequirement<>(
                line.type,
                line.io,
                line.stack,
                line.perTick,
                chance == null ? line.chance : chance,
                tag == null ? line.selectorTag : tag,
                line.indexable,
                line.zeroable);
    }

    public RecipePrimer item(ItemRequirementStack stack, HatchRole io) {
        return line(ITEM, io, io == OUTPUT ? Ingredients.concrete(stack) : stack, false);
    }

    public RecipePrimer fluid(FluidRequirementStack stack, HatchRole io, boolean tick) {
        return line(FLUID, io, stack, tick);
    }

    public RecipePrimer when(RecipeCondition condition) {
        conditions.add(condition);
        return this;
    }

    public RecipePrimer preCheck(PreCheckHook hook) {
        hooks.add(hook);
        return this;
    }

    RecipePrimer magic(String kind, String variant, double value, int min, int max, HatchRole io, boolean tick) {
        MagicResourceType type = MagicResourceType.of(kind);
        line(type, io, type.cost(variant, value, min, max), tick);
        if ("starlight".equals(kind)) last().unaffected = true;
        return this;
    }

    private RecipePrimer catalyst(ItemRequirementStack item, String[] tips, RecipeModifier[] factors, boolean consume) {
        item(item, INPUT);
        last().catalyst = true;
        last().unaffected = !consume;
        if (tips != null) {
            Collections.addAll(last().tooltips, tips);
        }
        if (factors != null) {
            Collections.addAll(last().catalysts, factors);
        }
        return this;
    }

    protected int modeMask() {
        return ~0;
    }

    protected void category(String key, String name, IItemStack icon) {
        category = key;
        if (name != null || icon != null) {
            MachineModifier.addJEICategory(machine.toString(), key, name, icon);
        }
    }

    private static <K, S, H> RecipeRequirement<K, S, H> fixedAmount(RecipeRequirement<K, S, H> line) {
        return new RecipeRequirement<>(
                line.type,
                line.io,
                line.stack,
                line.perTick,
                line.chance,
                line.selectorTag,
                line.indexable,
                line.zeroable,
                true);
    }

    public RecipePrimer addStartCommand(String command) {
        commands.addStart(command);
        return this;
    }

    public RecipePrimer addProcessingCommand(String command) {
        commands.addProcessing(command);
        return this;
    }

    public RecipePrimer addProcessingCommand(String command, int triggerTick, boolean repeatable) {
        commands.addProcessing(command, triggerTick, repeatable);
        return this;
    }

    public RecipePrimer addFinishCommand(String command) {
        commands.addFinish(command);
        return this;
    }

    final void exportRule(AdapterRuleSpec.Builder rule) {
        RecipeDefinitionIR ir = definition();
        ir.requirements.forEach(rule::add);
        rule.behavior(ir.callbacks, ir.preChecks, ir.conditions, ir.recipeTick, ir.factoryTick)
                .tooltips(ir.tooltips)
                .commands(ir.commands);
        rule.controls(ir.modeSelections, ir.smartInterfaces);
        if (ir.requiredModeMask != ~0) {
            rule.modeMask(ir.requiredModeMask);
        }
        if (!ir.jeiCategory.isEmpty()) {
            rule.jeiCategory(ir.jeiCategory);
        }
        if (visibilitySet) {
            rule.visibleInJei(ir.visibleInJei);
        }
        if (parallelSet) {
            rule.parallelized(ir.parallelized);
        }
        if (multipleSet) {
            rule.multipleParallelism(ir.multipleParallelism);
        }
        if (bonusSet) {
            rule.maxParallelismModifier(ir.maxParallelismModifier);
        }
        if (capSet) {
            rule.recipeMaxParallelism(ir.recipeMaxParallelism);
        }
        if (!ir.threadName.isEmpty()) {
            rule.threadName(ir.threadName);
        }
        if (maxThreadsSet) {
            rule.maxThreads(ir.maxThreads);
        }
    }

    public RecipeDefinitionIR definition() {
        List<RecipeRequirement<?, ?, ?>> fixed = new ArrayList<>();
        List<PreCheckHook> checks = new ArrayList<>(hooks);
        for (int i = 0; i < requirements.size(); i++) {
            RecipeRequirement<?, ?, ?> line = requirements.get(i);
            RecipeOptions option = options.get(i);
            if (line.stack instanceof ItemRequirementStack stack) {
                ItemRequirementStack cost = option.freeze(stack, line.io == INPUT, false);
                if (cost != stack) {
                    line = new RecipeRequirement<>(
                            ITEM, line.io, cost, line.perTick, line.chance, line.selectorTag, line.indexable, false);
                }
            }
            fixed.add(
                    option.unaffected || option.trigger > 0 || option.ignoreOutput
                            ? line.withExecutionOptions(
                                    option.unaffected, option.trigger, option.repeatable, option.ignoreOutput)
                            : line);
        }
        return new RecipeDefinitionIR(
                "CT " + id,
                id.toString(),
                machine.toString(),
                duration,
                priority,
                parallelized,
                multipleParallelism,
                maxParallelismModifier,
                recipeMaxParallelism,
                maxThreads,
                modeMask(),
                fixed,
                conditions,
                checks,
                recipeTick,
                factoryTick,
                category,
                callbacks.build(),
                loadJei,
                thread,
                tooltips,
                commands.build(),
                modes,
                smart);
    }

    @ZenMethod
    public RecipePrimer setParallelizeUnaffected(boolean unaffected) {
        last().unaffected = unaffected;
        return this;
    }

    @ZenMethod
    public RecipePrimer setChance(float chance) {
        requirements.set(requirements.size() - 1, edit(requirements.get(requirements.size() - 1), chance, null));
        return this;
    }

    @ZenMethod
    public RecipePrimer setTag(String selectorTag) {
        requirements.set(requirements.size() - 1, edit(requirements.get(requirements.size() - 1), null, selectorTag));
        return this;
    }

    @ZenMethod
    public RecipePrimer setPreViewNBT(IData nbt) {
        last().preview = ScriptData.write(nbt);
        return this;
    }

    @ZenMethod
    public RecipePrimer setNBTChecker(AdvancedItemCheckerCT checker) {
        last().checker = checker;
        return this;
    }

    @ZenMethod
    public RecipePrimer addItemModifier(AdvancedItemModifierCT modifier) {
        last().modifiers.add(modifier);
        return this;
    }

    @ZenMethod
    public RecipePrimer addDynamicOutput(DynamicOutputAdder outputAdder) {
        callbacks.dynamicOutput(machine -> {
            IItemStack[] outputs = outputAdder.getAdditionalOutputs(RecipeOptions.controller(machine));
            List<ItemStack> result = new ArrayList<>();
            if (outputs != null) {
                for (IItemStack output : outputs) {
                    if (output == null) {
                        continue;
                    }
                    ItemStack stack = (ItemStack) output.getInternal();
                    if (!stack.isEmpty()) {
                        result.add(stack.copy());
                    }
                }
            }
            return result;
        });
        return this;
    }

    @ZenMethod
    public RecipePrimer setMinMaxAmount(int min, int max) {
        last().range(min, max);
        return this;
    }

    @ZenMethod
    public RecipePrimer consumeDurability(int durability) {
        last().durability = durability;
        return this;
    }

    @ZenMethod
    public RecipePrimer setTriggerTime(int tickTime) {
        last().trigger = tickTime;
        return this;
    }

    @ZenMethod
    public RecipePrimer setTriggerRepeatable(boolean repeatable) {
        last().repeatable = repeatable;
        return this;
    }

    @ZenMethod
    public RecipePrimer setIgnoreOutputCheck(boolean ignoreOutputCheck) {
        last().ignoreOutput = ignoreOutputCheck;
        return this;
    }

    @ZenMethod
    public RecipePrimer addRecipeTooltip(String... tooltips) {
        Collections.addAll(this.tooltips, tooltips);
        return this;
    }

    @ZenMethod
    public RecipePrimer addModeSelect(String name, int value) {
        modes.put(name, value);
        return this;
    }

    @ZenMethod
    public RecipePrimer addSmartInterfaceDataInput(String typeStr, float minValue, float maxValue) {
        smart.add(new SmartInterfaceRequirement(typeStr, minValue, maxValue));
        return this;
    }

    @ZenMethod
    public RecipePrimer addSmartInterfaceDataInput(String typeStr, float value) {
        return addSmartInterfaceDataInput(typeStr, value, value);
    }

    @ZenMethod
    public RecipePrimer addPreCheckHandler(IEventHandler<RecipeCheckEvent> handler) {
        callbacks.addPhase(RecipeCheckEvent.class, true, event -> {
            if (event.phase == Phase.START) {
                handler.handle(event);
            }
        });
        return this;
    }

    @ZenMethod
    public RecipePrimer addPostCheckHandler(IEventHandler<RecipeCheckEvent> handler) {
        callbacks.addPhase(RecipeCheckEvent.class, false, event -> {
            if (event.phase == Phase.END) {
                handler.handle(event);
            }
        });
        return this;
    }

    @ZenMethod
    @Deprecated
    public RecipePrimer addCheckHandler(IEventHandler<RecipeCheckEvent> handler) {
        on(RecipeCheckEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addStartHandler(IEventHandler<RecipeStartEvent> handler) {
        on(RecipeStartEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addPreTickHandler(IEventHandler<RecipeTickEvent> handler) {
        recipeTick = true;
        on(RecipeTickEvent.class, event -> {
            if (event.phase == Phase.START) {
                handler.handle(event);
            }
        });
        return this;
    }

    @ZenMethod
    public RecipePrimer addPostTickHandler(IEventHandler<RecipeTickEvent> handler) {
        recipeTick = true;
        on(RecipeTickEvent.class, event -> {
            if (event.phase == Phase.END) {
                handler.handle(event);
            }
        });
        return this;
    }

    @ZenMethod
    public RecipePrimer addFailureHandler(IEventHandler<RecipeFailureEvent> handler) {
        on(RecipeFailureEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addFinishHandler(IEventHandler<RecipeFinishEvent> handler) {
        on(RecipeFinishEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addFactoryStartHandler(IEventHandler<FactoryRecipeStartEvent> handler) {
        on(FactoryRecipeStartEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addFactoryPreTickHandler(IEventHandler<FactoryRecipeTickEvent> handler) {
        factoryTick = true;
        on(FactoryRecipeTickEvent.class, event -> {
            if (event.phase == Phase.START) {
                handler.handle(event);
            }
        });
        return this;
    }

    @ZenMethod
    public RecipePrimer addFactoryPostTickHandler(IEventHandler<FactoryRecipeTickEvent> handler) {
        factoryTick = true;
        on(FactoryRecipeTickEvent.class, event -> {
            if (event.phase == Phase.END) {
                handler.handle(event);
            }
        });
        return this;
    }

    @ZenMethod
    public RecipePrimer addFactoryFailureHandler(IEventHandler<FactoryRecipeFailureEvent> handler) {
        on(FactoryRecipeFailureEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addFactoryFinishHandler(IEventHandler<FactoryRecipeFinishEvent> handler) {
        on(FactoryRecipeFinishEvent.class, handler);
        return this;
    }

    @ZenMethod
    public RecipePrimer addInput(IIngredient input) {
        return input instanceof ILiquidStack ? addFluidInput((ILiquidStack) input) : addItemInput(input);
    }

    @ZenMethod
    public RecipePrimer addInputs(IIngredient... inputs) {
        for (IIngredient value : inputs) {
            addInput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addOutput(IIngredient output) {
        return output instanceof ILiquidStack ? addFluidOutput((ILiquidStack) output) : addItemOutput(output);
    }

    @ZenMethod
    public RecipePrimer addOutputs(IIngredient... outputs) {
        for (IIngredient value : outputs) {
            addOutput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addEnergyPerTickInput(long perTick) {
        return line(ENERGY, INPUT, new EnergyRequirementStack(perTick, true), true);
    }

    @ZenMethod
    public RecipePrimer addEnergyPerTickOutput(long perTick) {
        return line(ENERGY, OUTPUT, new EnergyRequirementStack(perTick, true), true);
    }

    @ZenMethod
    public RecipePrimer addFluidInput(ILiquidStack fluid) {
        return fluid(Ingredients.fluid(fluid), INPUT, false);
    }

    @ZenMethod
    public RecipePrimer addFluidInputs(ILiquidStack... fluids) {
        for (ILiquidStack value : fluids) {
            addFluidInput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addFluidPerTickInput(ILiquidStack fluid) {
        return fluid(Ingredients.fluid(fluid), INPUT, true);
    }

    @ZenMethod
    public RecipePrimer addFluidPerTickInputs(ILiquidStack... fluids) {
        for (ILiquidStack value : fluids) {
            addFluidPerTickInput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addFluidOutput(ILiquidStack fluid) {
        return fluid(Ingredients.fluid(fluid), OUTPUT, false);
    }

    @ZenMethod
    public RecipePrimer addFluidOutputs(ILiquidStack... fluids) {
        for (ILiquidStack value : fluids) {
            addFluidOutput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addFluidPerTickOutput(ILiquidStack fluid) {
        return fluid(Ingredients.fluid(fluid), OUTPUT, true);
    }

    @ZenMethod
    public RecipePrimer addFluidPerTickOutputs(ILiquidStack... fluids) {
        for (ILiquidStack value : fluids) {
            addFluidPerTickOutput(value);
        }
        return this;
    }

    @ZenMethod
    @Deprecated
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasInput(String gasName, int amount) {
        GasSupport.append(requirements, INPUT, gasName, amount, false);
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    @Deprecated
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasOutput(String gasName, int amount) {
        GasSupport.append(requirements, OUTPUT, gasName, amount, false);
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasInput(IGasStack gasStack) {
        GasSupport.append(requirements, INPUT, gasStack.getInternal(), false);
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasOutput(IGasStack gasStack) {
        GasSupport.append(requirements, OUTPUT, gasStack.getInternal(), false);
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasInputs(IGasStack... gasStacks) {
        for (IGasStack value : gasStacks) {
            addGasInput(value);
        }
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasOutputs(IGasStack... gasStacks) {
        for (IGasStack value : gasStacks) {
            addGasOutput(value);
        }
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasPerTickInput(IGasStack gasStack) {
        GasSupport.append(requirements, INPUT, gasStack.getInternal(), true);
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasPerTickOutput(IGasStack gasStack) {
        GasSupport.append(requirements, OUTPUT, gasStack.getInternal(), true);
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasPerTickInputs(IGasStack... gasStacks) {
        for (IGasStack value : gasStacks) {
            addGasPerTickInput(value);
        }
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "mekanism")
    public RecipePrimer addGasPerTickOutputs(IGasStack... gasStacks) {
        for (IGasStack value : gasStacks) {
            addGasPerTickOutput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addItemInput(IIngredient input) {
        return item(Ingredients.item(input), INPUT);
    }

    @ZenMethod
    public RecipePrimer addItemInput(IOreDictEntry oreDict, int amount) {
        return item(new ItemRequirementStack(oreDict.getName(), amount), INPUT);
    }

    @ZenMethod
    public RecipePrimer addItemInputs(IIngredient... inputs) {
        for (IIngredient value : inputs) {
            addItemInput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addFuelItemInput(int requiredTotalBurnTime) {
        if (requiredTotalBurnTime < 0) {
            throw new IllegalArgumentException("Negative fuel burn time");
        }
        requirements.add(new RecipeRequirement<>(
                ITEM,
                INPUT,
                ItemRequirementStack.fuel(requiredTotalBurnTime),
                false,
                1,
                "",
                false,
                requiredTotalBurnTime == 0));
        options.add(new RecipeOptions());
        return this;
    }

    @ZenMethod
    public RecipePrimer addIngredientArrayInput(IngredientArrayPrimer ingredientArrayPrimer) {
        return item(ingredientArrayPrimer.input(), INPUT);
    }

    @ZenMethod
    public RecipePrimer addRandomItemOutput(IngredientArrayPrimer ingredientArrayPrimer) {
        return line(ITEM, OUTPUT, ingredientArrayPrimer.freeze(true), false);
    }

    @ZenMethod
    public RecipePrimer addItemOutput(IIngredient output) {
        return item(Ingredients.item(output), OUTPUT);
    }

    @ZenMethod
    public RecipePrimer addItemOutput(IOreDictEntry oreDict, int amount) {
        return item(new ItemRequirementStack(oreDict.getName(), amount), OUTPUT);
    }

    @ZenMethod
    public RecipePrimer addItemOutputs(IIngredient... inputs) {
        for (IIngredient value : inputs) {
            addItemOutput(value);
        }
        return this;
    }

    @ZenMethod
    public RecipePrimer addCatalystInput(IIngredient input, String[] tooltips, RecipeModifier[] modifiers) {
        return catalyst(Ingredients.item(input), tooltips, modifiers, true);
    }

    @ZenMethod
    public RecipePrimer addCatalystInput(
            IIngredient input, String[] tooltips, RecipeModifier[] modifiers, boolean consumePerParallel) {
        return catalyst(Ingredients.item(input), tooltips, modifiers, consumePerParallel);
    }

    @ZenMethod
    public RecipePrimer addCatalystInput(IngredientArrayPrimer input, String[] tooltips, RecipeModifier[] modifiers) {
        return catalyst(input.input(), tooltips, modifiers, true);
    }

    @ZenMethod
    public RecipePrimer addCatalystInput(
            IngredientArrayPrimer input, String[] tooltips, RecipeModifier[] modifiers, boolean consumePerParallel) {
        return catalyst(input.input(), tooltips, modifiers, consumePerParallel);
    }

    @ZenMethod
    public void build() {
        if (cancelOnFailure) {
            addFailureHandler(event -> event.setDestructRecipe(true));
        }
        CraftTweakerIRBridge.GLOBAL.stage(definition());
    }

    @ZenMethod
    public RecipePrimer setParallelized(boolean isParallelized) {
        parallelSet = true;
        parallelized = isParallelized;
        return this;
    }

    @ZenMethod
    public RecipePrimer setMultipleParallelism(int multiplier) {
        multipleSet = true;
        multipleParallelism = Math.max(1, multiplier);
        return this;
    }

    @ZenMethod
    public RecipePrimer addMaxParallelism(int amount) {
        bonusSet = true;
        maxParallelismModifier += amount;
        return this;
    }

    @ZenMethod
    public RecipePrimer setMaxParallelism(int maxParallelism) {
        capSet = true;
        recipeMaxParallelism = maxParallelism > 0 ? maxParallelism : Integer.MAX_VALUE;
        return this;
    }

    @ZenMethod
    public RecipePrimer setMaxThreads(int maxThreads) {
        maxThreadsSet = true;
        this.maxThreads = maxThreads == -1 ? Integer.MAX_VALUE : maxThreads;
        return this;
    }

    @ZenMethod
    public RecipePrimer setThreadName(String name) {
        thread = name;
        return this;
    }

    @ZenMethod
    public RecipePrimer setLoadJEI(boolean load) {
        visibilitySet = true;
        loadJei = load;
        return this;
    }

    @ZenMethod
    public RecipePrimer setJEICategory(String key) {
        category(key, null, null);
        return this;
    }

    @ZenMethod
    public RecipePrimer setJEICategory(String key, String displayName) {
        category(key, displayName, null);
        return this;
    }

    @ZenMethod
    public RecipePrimer setJEICategory(String key, IItemStack icon) {
        category(key, null, icon);
        return this;
    }

    @ZenMethod
    public RecipePrimer setJEICategory(String key, String displayName, IItemStack icon) {
        category(key, displayName, icon);
        return this;
    }
}
