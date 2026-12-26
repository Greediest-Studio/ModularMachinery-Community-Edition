package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedBlockCheckerCT;
import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerModelAnimationEvent;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerModelGetEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineStructureFormedEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineStructureUpdateEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineTickEvent;
import com.shiver.mmceu.compat.crafttweaker.event.SmartInterfaceUpdateEvent;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeFailureActions;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.compat.crafttweaker.value.SmartInterfaceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.recipe.loader.MachineDefinitionIR;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import crafttweaker.api.util.IAxisAlignedBB;
import crafttweaker.util.IEventHandler;
import java.util.*;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.fml.common.Optional;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineBuilder")
public class MachineBuilder {
    final ResourceLocation id;
    private final String name;
    private final BlockArrayBuilder blocks = BlockArrayBuilder.newBuilder();
    private final List<MultiBlockModifierReplacement> modifiers = new ArrayList<>();
    final MachineEdits edits;
    private boolean requires, factory, onlyFactory, even;
    private boolean parallel = MMCEUConfig.current.parallel.machineParallelizeEnabledByDefault;
    private int color = MMCEUConfig.current.client.generalCasingColor & 0xffffff;
    private RecipeFailureActions failure = RecipeFailureActions.STILL;
    private AxisAlignedBB bounds;

    private MachineBuilder(ResourceLocation id, String name, MachineEdits edits) {
        this.id = id;
        this.name = name;
        this.edits = edits;
    }

    public MachineDefinitionIR definition() {
        MachineMeta meta = new MachineMeta(
                id,
                id.getPath(),
                name,
                color,
                Collections.emptyList(),
                1,
                requires,
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyMap(),
                factory,
                onlyFactory);
        MachineBehaviorSpec behavior = new MachineBehaviorSpec(
                parallel,
                1,
                Math.max(1, MMCEUConfig.current.parallel.maxMachineParallelism),
                MachineBehaviorSpec.FailurePolicy.valueOf(failure.name()),
                Collections.emptyList(),
                false,
                even);
        MachineDefinitionIR base = new MachineDefinitionIR(
                "CT " + id,
                meta,
                getBlockArray().blueprint(modifiers),
                behavior,
                new MachineVisualSpec(null, false, bounds, color));
        int defaultThreads =
                factory || onlyFactory ? Math.max(1, MMCEUConfig.current.factory.defaultFactoryMaxThread) : 1;
        return edits.freeze(id).apply(base, defaultThreads);
    }

    public Collection<SmartInterfaceType> interfaces() {
        return Collections.unmodifiableCollection(edits.interfaces.values());
    }

    public List<MultiBlockModifierReplacement> modifiers() {
        return Collections.unmodifiableList(modifiers);
    }

    public List<FactoryRecipeThread> threads() {
        return Collections.unmodifiableList(edits.threads);
    }

    public boolean evenDistribution() {
        return even;
    }

    public Collection<MachineJEICategory> categories() {
        return Collections.unmodifiableCollection(edits.categories.values());
    }

    public String localizedName() {
        return name;
    }

    public int machineColor() {
        return color;
    }

    public boolean hasFactory() {
        return factory;
    }

    public boolean factoryOnly() {
        return onlyFactory;
    }

    @ZenMethod
    public static void registerMachine(
            String registryName, String localizedName, boolean hasFactory, boolean factoryOnly) {
        registerMachine(
                registryName,
                localizedName,
                false,
                RecipeFailureActions.getDefaultAction(),
                MMCEUConfig.current.client.generalCasingColor & 0xffffff,
                hasFactory,
                factoryOnly);
    }

    @ZenMethod
    public static void registerMachine(String registryName, String localizedName) {
        registerMachine(
                registryName, localizedName, MMCEUConfig.current.factory.enableFactoryControllerByDefault, false);
    }

    @ZenMethod
    public static void registerMachine(
            String registryName,
            String localizedName,
            boolean requiresBlueprint,
            RecipeFailureActions failureAction,
            int color,
            boolean hasFactory,
            boolean factoryOnly) {
        ResourceLocation id = NamespaceAliases.parse(registryName);
        MachineBuilder builder =
                new MachineBuilder(id, localizedName, ScriptBuilders.current().takeEdits(id));
        builder.setRequiresBlueprint(requiresBlueprint)
                .setFailureAction(failureAction)
                .setColor(color)
                .setHasFactory(hasFactory)
                .setFactoryOnly(factoryOnly);
        if (ScriptBuilders.current().machines.putIfAbsent(id, builder) != null) {
            throw new IllegalArgumentException("Duplicate machine " + id);
        }
    }

    @ZenMethod
    public static void registerMachine(
            String registryName,
            String localizedName,
            boolean requiresBlueprint,
            RecipeFailureActions failureAction,
            int color) {
        registerMachine(registryName, localizedName, requiresBlueprint, failureAction, color, false, false);
    }

    @ZenMethod
    public static MachineBuilder getBuilder(String registryName) {
        return ScriptBuilders.current().machine(registryName);
    }

    @ZenMethod
    public TaggedPositionBlockArray getBlockArray() {
        return blocks.getBlockArray();
    }

    @ZenMethod
    public BlockArrayBuilder getBlockArrayBuilder() {
        return blocks;
    }

    @ZenMethod
    public MachineBuilder setParallelizable(boolean isParallelizable) {
        parallel = isParallelizable;
        return this;
    }

    @ZenMethod
    public MachineBuilder setMaxParallelism(int maxParallelism) {
        edits.limit = maxParallelism;
        return this;
    }

    @ZenMethod
    public MachineBuilder setInternalParallelism(int parallelism) {
        edits.internal = parallelism;
        return this;
    }

    @ZenMethod
    public MachineBuilder setEvenParallelismDistribution(boolean evenParallelismDistribution) {
        even = evenParallelismDistribution;
        return this;
    }

    @ZenMethod
    public MachineBuilder addSingleBlockModifier(
            int x, int y, int z, IBlockState ctBlockState, String description, RecipeModifier... modifiers) {
        this.modifiers.add(MultiBlockModifierBuilder.newBuilder(description)
                .setBlockArray(BlockArrayBuilder.newBuilder()
                        .addBlock(x, y, z, ctBlockState)
                        .getBlockArray())
                .addModifier(modifiers)
                .build());
        return this;
    }

    @ZenMethod
    public MachineBuilder addSingleBlockModifier(
            int x, int y, int z, IItemStack ctItemStack, String description, RecipeModifier... modifiers) {
        this.modifiers.add(MultiBlockModifierBuilder.newBuilder(description)
                .setBlockArray(BlockArrayBuilder.newBuilder()
                        .addBlock(x, y, z, ctItemStack)
                        .getBlockArray())
                .addModifier(modifiers)
                .build());
        return this;
    }

    @ZenMethod
    public MachineBuilder addSingleBlockModifier(
            int x, int y, int z, String blockName, String description, RecipeModifier... modifiers) {
        this.modifiers.add(MultiBlockModifierBuilder.newBuilder(description)
                .setBlockArray(BlockArrayBuilder.newBuilder()
                        .addBlock(x, y, z, blockName)
                        .getBlockArray())
                .addModifier(modifiers)
                .build());
        return this;
    }

    @ZenMethod
    public MachineBuilder addMultiBlockModifier(MultiBlockModifierReplacement multiBlockModifier) {
        modifiers.add(multiBlockModifier);
        return this;
    }

    @ZenMethod
    public MachineBuilder addSmartInterfaceType(SmartInterfaceType type) {
        edits.interfaces.put(type.getType(), type);
        return this;
    }

    @ZenMethod
    public MachineBuilder addStructureFormedHandler(IEventHandler<MachineStructureFormedEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), MachineStructureFormedEvent.class, function);
        return this;
    }

    @ZenMethod
    public MachineBuilder addStructureUpdateHandler(IEventHandler<MachineStructureUpdateEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), MachineStructureUpdateEvent.class, function);
        return this;
    }

    @ZenMethod
    public MachineBuilder addTickHandler(IEventHandler<MachineTickEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), MachineTickEvent.class, function);
        return this;
    }

    @ZenMethod
    public MachineBuilder addGUIRenderHandler(IEventHandler<ControllerGUIRenderEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), ControllerGUIRenderEvent.class, function);
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "geckolib3")
    public MachineBuilder addControllerModelAnimationHandler(IEventHandler<ControllerModelAnimationEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), ControllerModelAnimationEvent.class, function);
        return this;
    }

    @ZenMethod
    @Optional.Method(modid = "geckolib3")
    public MachineBuilder addControllerModelGetHandler(IEventHandler<ControllerModelGetEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), ControllerModelGetEvent.class, function);
        return this;
    }

    @ZenMethod
    public MachineBuilder addSmartInterfaceUpdateHandler(IEventHandler<SmartInterfaceUpdateEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(id.toString(), SmartInterfaceUpdateEvent.class, function);
        return this;
    }

    @ZenMethod
    public MachineBuilder setNBT(IData data) {
        blocks.setNBT(data);
        return this;
    }

    @ZenMethod
    public MachineBuilder setPreviewNBT(IData data) {
        blocks.setPreviewNBT(data);
        return this;
    }

    @ZenMethod
    public MachineBuilder setBlockChecker(AdvancedBlockCheckerCT checker) {
        blocks.setBlockChecker(checker);
        return this;
    }

    @ZenMethod
    public MachineBuilder setRequiresBlueprint(boolean requiresBlueprint) {
        requires = requiresBlueprint;
        return this;
    }

    @ZenMethod
    public MachineBuilder setFailureAction(RecipeFailureActions failureAction) {
        failure = failureAction;
        return this;
    }

    @ZenMethod
    public MachineBuilder setColor(int color) {
        this.color = color & 0xffffff;
        return this;
    }

    @ZenMethod
    public MachineBuilder setHasFactory(boolean hasFactory) {
        factory = hasFactory;
        return this;
    }

    @ZenMethod
    public MachineBuilder setFactoryOnly(boolean factoryOnly) {
        onlyFactory = factoryOnly;
        return this;
    }

    @ZenMethod
    public MachineBuilder setMaxThreads(int maxThreads) {
        edits.maxSlots = maxThreads;
        return this;
    }

    @ZenMethod
    public MachineBuilder addCoreThread(FactoryRecipeThread thread) {
        edits.threads.add(thread);
        return this;
    }

    @ZenMethod
    public MachineBuilder setControllerBoundingBox(IAxisAlignedBB aabb) {
        bounds = CraftTweakerMC.getAxisAlignedBB(aabb);
        return this;
    }

    @ZenMethod
    public void build() {
        definition();
    }
}
