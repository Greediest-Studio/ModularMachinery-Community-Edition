package hellfirepvp.modularmachinery.common.tiles.base;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.mojang.authlib.GameProfile;
import crafttweaker.api.block.IBlockDefinition;
import crafttweaker.api.block.IBlockStateMatcher;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import crafttweaker.api.player.IPlayer;
import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IFacing;
import crafttweaker.api.world.IWorld;
import github.kasuminova.mmce.client.model.DynamicMachineModelRegistry;
import github.kasuminova.mmce.client.model.MachineControllerModel;
import github.kasuminova.mmce.client.world.BlockModelHider;
import github.kasuminova.mmce.common.event.Phase;
import github.kasuminova.mmce.common.event.client.ControllerModelAnimationEvent;
import github.kasuminova.mmce.common.event.client.ControllerModelGetEvent;
import github.kasuminova.mmce.common.event.machine.MachineStructureFormedEvent;
import github.kasuminova.mmce.common.event.machine.MachineStructureUpdateEvent;
import github.kasuminova.mmce.common.event.machine.MachineTickEvent;
import github.kasuminova.mmce.common.event.recipe.RecipeCheckEvent;
import github.kasuminova.mmce.common.helper.IBlockStatePredicate;
import github.kasuminova.mmce.common.helper.IDynamicPatternInfo;
import github.kasuminova.mmce.common.helper.IMachineController;
import github.kasuminova.mmce.common.machine.component.MachineComponentProxyRegistry;
import github.kasuminova.mmce.common.tile.MEPatternProvider;
import github.kasuminova.mmce.common.tile.base.MachineCombinationComponent;
import github.kasuminova.mmce.common.upgrade.MachineUpgrade;
import github.kasuminova.mmce.common.upgrade.UpgradeType;
import github.kasuminova.mmce.common.util.DynamicPattern;
import github.kasuminova.mmce.common.util.InfItemFluidHandler;
import github.kasuminova.mmce.common.util.TimeRecorder;
import github.kasuminova.mmce.common.util.concurrent.ActionExecutor;
import github.kasuminova.mmce.common.world.MMWorldEventListener;
import github.kasuminova.mmce.common.world.MachineComponentManager;
import hellfirepvp.modularmachinery.ModularMachinery;
import hellfirepvp.modularmachinery.client.ClientProxy;
import hellfirepvp.modularmachinery.common.base.Mods;
import hellfirepvp.modularmachinery.common.block.BlockController;
import hellfirepvp.modularmachinery.common.block.BlockStatedMachineComponent;
import hellfirepvp.modularmachinery.common.block.prop.WorkingState;
import hellfirepvp.modularmachinery.common.crafting.ActiveMachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentSelectorTag;
import hellfirepvp.modularmachinery.common.crafting.helper.CraftCheck;
import hellfirepvp.modularmachinery.common.crafting.helper.CraftingStatus;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.lib.ComponentTypesMM;
import hellfirepvp.modularmachinery.common.item.ItemBlueprint;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.MachineComponent;
import hellfirepvp.modularmachinery.common.machine.MachineRegistry;
import hellfirepvp.modularmachinery.common.machine.RecipeThread;
import hellfirepvp.modularmachinery.common.machine.TaggedPositionBlockArray;
import hellfirepvp.modularmachinery.common.modifier.MultiBlockModifierReplacement;
import hellfirepvp.modularmachinery.common.modifier.RecipeModifier;
import hellfirepvp.modularmachinery.common.modifier.SingleBlockModifierReplacement;
import hellfirepvp.modularmachinery.common.tiles.TileParallelController;
import hellfirepvp.modularmachinery.common.tiles.TileSmartInterface;
import hellfirepvp.modularmachinery.common.tiles.TileUpgradeBus;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import hellfirepvp.modularmachinery.common.util.BlockArrayCache;
import hellfirepvp.modularmachinery.common.util.ControllerMode;
import hellfirepvp.modularmachinery.common.util.ControllerModeData;
import hellfirepvp.modularmachinery.common.util.IOInventory;
import hellfirepvp.modularmachinery.common.util.MiscUtils;
import hellfirepvp.modularmachinery.common.util.SmartInterfaceData;
import hellfirepvp.modularmachinery.common.util.SmartInterfaceType;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.translation.I18n;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fml.common.Optional.Method;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.oredict.OreDictionary;
import software.bernie.geckolib3.core.IAnimatable;
import software.bernie.geckolib3.core.PlayState;
import software.bernie.geckolib3.core.builder.AnimationBuilder;
import software.bernie.geckolib3.core.builder.ILoopType;
import software.bernie.geckolib3.core.controller.AnimationController;
import software.bernie.geckolib3.core.event.predicate.AnimationEvent;
import software.bernie.geckolib3.core.manager.AnimationData;
import software.bernie.geckolib3.core.manager.AnimationFactory;
import stanhebben.zenscript.annotations.ZenMethod;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.IntStream;

@SuppressWarnings("unused")
@net.minecraftforge.fml.common.Optional.Interface(iface = "software.bernie.geckolib3.core.IAnimatable", modid = "geckolib3")
public abstract class TileMultiblockMachineController extends TileEntityRestrictedTick implements SelectiveUpdateTileEntity, IMachineController, IAnimatable {
    public static final int BLUEPRINT_SLOT = 0, ACCELERATOR_SLOT = 1;
    public static int structureCheckDelay = 30, maxStructureCheckDelay = 200;
    public static boolean delayedStructureCheck                 = true;
    public static boolean cleanCustomDataOnStructureCheckFailed = false;
    public static boolean enableSecuritySystem                  = false;
    public static boolean enableFullDataSync                    = false;

    public static int      usedTimeCache       = 0;
    public static int      searchUsedTimeCache = 0;
    public static WorkMode workModeCache       = WorkMode.ASYNC;

    protected final Map<String, List<RecipeModifier>> foundModifiers   = new ConcurrentHashMap<>();
    protected final Map<String, RecipeModifier>       upgradeModifiers = new ConcurrentHashMap<>();
    protected final Map<String, RecipeModifier>       customModifiers  = new ConcurrentHashMap<>();

    private final ControllerModeData controllerModes = new ControllerModeData();
    private boolean forceStructureCheck;
    private volatile boolean geoModelEnabled = true;

    protected final Map<TileSmartInterface.SmartInterfaceProvider, String>  foundSmartInterfaces     = new ConcurrentHashMap<>();
    private final ThreadLocal<Long> smartInterfaceRecipeGroup = new ThreadLocal<>();
    protected final Map<String, List<MachineUpgrade>>                       foundUpgrades            = new ConcurrentHashMap<>();
    protected final Set<String>                                             syncedUpgradeNames       = ConcurrentHashMap.newKeySet();
    protected final List<TileUpgradeBus.UpgradeBusProvider>                 foundUpgradeBuses        = new ArrayList<>();
    protected final List<TileParallelController.ParallelControllerProvider> foundParallelControllers = new ArrayList<>();
    protected       boolean                                                   parallelEqualizerHatchFound;
    protected final Map<TileEntity, ProcessingComponent<?>>                 generalComponents        = new ConcurrentHashMap<>();
    protected final Map<Long, Map<TileEntity, ProcessingComponent<?>>>      foundComponents          = new ConcurrentHashMap<>();
    protected volatile List<List<MachineComponentTileNotifiable>>           foundEventListeners      = java.util.Collections.emptyList();

    protected final TimeRecorder                             timeRecorder               = new TimeRecorder();
    protected final Set<InfItemFluidHandler>                 generalComponentSet        = new ObjectOpenHashSet<>();
    protected final Long2ObjectMap<Set<InfItemFluidHandler>> componentSet               = new Long2ObjectOpenHashMap<>();
    protected       boolean                                  searchRecipeImmediately    = false;
    protected       EnumFacing                               controllerRotation         = null;
    protected       DynamicMachine.ModifierReplacementMap    foundReplacements          = null;
    protected       IOInventory                              inventory;
    protected       NBTTagCompound                           customData                 = new NBTTagCompound();
    protected       DynamicMachine                           prevMachine                = null;
    protected       DynamicMachine                           foundMachine               = null;
    protected       DynamicMachine                           parentMachine              = null;
    protected       TaggedPositionBlockArray                 foundPattern               = null;
    protected       Map<String, DynamicPattern.Status>       foundDynamicPatterns       = new HashMap<>();
    protected       ActionExecutor                           tickExecutor               = null;
    protected       WorkMode                                 workMode                   = WorkMode.ASYNC;
    protected       UUID                                     owner                      = null;
    protected       int                                      structureCheckCounter      = 0;
    protected       int                                      recipeResearchRetryCounter = 0;
    protected       int                                      lastStrongPower            = -1;
    protected       int                                      lastStructureCheckTick     = -1;
    protected       long                                     executeGroupId             = -1;
    protected       Object                                   animationFactory           = null;
    protected       boolean                                  loaded                     = false;

    public TileMultiblockMachineController() {
        this.inventory = buildInventory();
        this.inventory.setStackLimit(1, BLUEPRINT_SLOT);
    }

    public static void loadFromConfig(Configuration config) {
        //最短结构检查间隔
        structureCheckDelay = config.getInt("structure-check-delay", "general",
            30, 1, 1200,
            "The multiblock structure checks the structural integrity at how often? (TimeUnit: Tick)");
        //延迟结构检查
        delayedStructureCheck = config.getBoolean("delayed-structure-check", "general",
            true, "When enabled, the structure check interval in the idle state is incrementally increased to ease the performance footprint.");
        //最长结构检查间隔
        maxStructureCheckDelay = config.getInt("max-structure-check-delay", "general",
            100, 2, 1200,
            "When delayed-structure-check is enabled, what is the maximum check interval? (TimeUnit: Tick)");

        //检查最短结构检查间隔是否大于最长结构检查间隔
        if (structureCheckDelay >= maxStructureCheckDelay) {
            ModularMachinery.log.warn("structure-check-delay is bigger than or equal max-structure-check-delay!, use default value...");
            structureCheckDelay = 30;
            maxStructureCheckDelay = 100;
        }

        //当结构检查失败时，是否清空自定义数据
        cleanCustomDataOnStructureCheckFailed = config.getBoolean("clean-custom-data-on-structure-check-failed", "general",
            false, "When enabled, the customData will be cleared when multiblock structure check failed.");

        enableSecuritySystem = config.getBoolean("enable-security-system", "general", false,
            "When enabled, players using the controller will have their owner checked and non-owners will be denied access.");
        enableFullDataSync = config.getBoolean("enable-full-data-sync", "general", false,
            "When enabled, the controller sends the full NBT to the client at the start and completion of the recipe, which can be helpful for machinery where the client needs to perform special operations.");
    }

    public <T> void addComponent(MachineComponent<T> component, @Nullable ComponentSelectorTag tag, TileEntity te, Map<Long, Map<TileEntity, ProcessingComponent<?>>> components) {
        T handler = component.getContainerProvider();
        Long groupId = component.getGroupID();
        if (handler instanceof InfItemFluidHandler ifh) {
            Set<InfItemFluidHandler> s;
            if (groupId < 0) {
                if (generalComponentSet.contains(ifh)) {
                    return;
                }
                generalComponentSet.add(ifh);
            } else if ((s = componentSet.get(groupId)) != null && s.contains(ifh)) {
                return;
            } else if (s != null)
                s.add(ifh);
            else {
                Set<InfItemFluidHandler> set = new ObjectOpenHashSet<>();
                set.add(ifh);
                componentSet.put(groupId, set);
            }
        }
        MachineComponentManager.INSTANCE.checkComponentShared(te, this);
        if (groupId < 0) generalComponents.put(te, new ProcessingComponent<>(component, handler, tag));
        else components.computeIfAbsent(
            groupId,
            i -> new ConcurrentHashMap<>()
        ).put(te, new ProcessingComponent<>(component, handler, tag));
    }

    @Override
    public final void doRestrictedTick() {
        if (getWorld().isRemote) {
            return;
        }
        syncControllerRotationTick();
        timeRecorder.updateUsedTime(tickExecutor);

        final long tickStart = System.nanoTime();

        // Controller Tick
        doControllerTick();

        timeRecorder.incrementUsedTime((int) TimeUnit.MICROSECONDS.convert(System.nanoTime() - tickStart, TimeUnit.NANOSECONDS));
    }

    public abstract void doControllerTick();

    protected IOInventory buildInventory() {
        return (IOInventory) new IOInventory(this, new int[0], new int[0]).setMiscSlots(BLUEPRINT_SLOT);
    }

    protected int getStrongPower() {
        if (lastStrongPower == -1) {
            lastStrongPower = getWorld().getStrongPower(getPos());
        }
        return lastStrongPower;
    }

    public void onNeighborChange() {
        lastStrongPower = getWorld().getStrongPower(getPos());
    }

    public long getExecuteGroupId() {
        return executeGroupId;
    }

    public void setExecuteGroupId(final long executeGroupId) {
        this.executeGroupId = executeGroupId;
    }

    protected void addRecipeResearchUsedTime(int time) {
        timeRecorder.addRecipeResearchUsedTime(time);
    }

    public int usedTimeAvg() {
        return timeRecorder.usedTimeAvg();
    }

    public int recipeSearchUsedTimeAvg() {
        return timeRecorder.recipeSearchUsedTimeAvg();
    }

    public TimeRecorder getTimeRecorder() {
        return timeRecorder;
    }

    public boolean isSearchRecipeImmediately() {
        return searchRecipeImmediately;
    }

    public void setSearchRecipeImmediately(final boolean searchRecipeImmediately) {
        this.searchRecipeImmediately = searchRecipeImmediately;
    }

    public int getMaxParallelism() {
        int parallelism = foundMachine.getInternalParallelism();
        int maxParallelism = foundMachine.getMaxParallelism();
        for (TileParallelController.ParallelControllerProvider provider : foundParallelControllers) {
            parallelism += provider.getParallelism();

            if (parallelism >= maxParallelism) {
                return maxParallelism;
            }
        }
        return Math.max(1, parallelism);
    }

    @Nullable
    public DynamicMachine getFoundMachine() {
        return foundMachine;
    }

    /**
     * Only for preview, DO NOT USE THIS METHOD ON TRUE WORLD!
     */
    public void setFoundMachine(final DynamicMachine foundMachine) {
        this.foundMachine = foundMachine;
    }

    public TaggedPositionBlockArray getFoundPattern() {
        return foundPattern;
    }

    public boolean isParallelized() {
        if (foundMachine != null) {
            return foundMachine.isParallelizable() && getMaxParallelism() > 1;
        } else {
            return false;
        }
    }

    @Nullable
    public DynamicMachine getBlueprintMachine() {
        ItemStack blueprintSlotted = this.inventory.getStackInSlot(BLUEPRINT_SLOT);
        if (!blueprintSlotted.isEmpty()) {
            return ItemBlueprint.getAssociatedMachine(blueprintSlotted);
        }
        return null;
    }

    /**
     * Returns the machine whose completed structure is waiting for its blueprint.
     * Blueprint-required machines remain unformed until their blueprint is inserted;
     * this lookup lets status displays distinguish that state from an incomplete structure.
     */
    @Nullable
    public DynamicMachine getMachineRequiringBlueprint() {
        if (isStructureFormed() || !isHorizontalFacing(controllerRotation)) {
            return null;
        }

        DynamicMachine blueprint = getBlueprintMachine();
        if (parentMachine != null) {
            return parentMachine.isRequiresBlueprint() && !parentMachine.equals(blueprint) &&
                matchesRotationWithoutForming(
                    BlockArrayCache.getBlockArrayCache(parentMachine.getPattern(), controllerRotation),
                    parentMachine,
                    controllerRotation
                ) ? parentMachine : null;
        }

        BlockPos ctrlPos = getPos();
        for (DynamicMachine machine : MachineRegistry.getRegistry()) {
            if (!machine.isRequiresBlueprint() || !canDetectMachineWithoutBlueprint(machine)) {
                continue;
            }

            TaggedPositionBlockArray pattern = BlockArrayCache.getBlockArrayCache(machine.getPattern(), controllerRotation);
            if (!getWorld().isAreaLoaded(pattern.getPatternBoundingBox(ctrlPos))) {
                continue;
            }
            if (matchesRotationWithoutForming(pattern, machine, controllerRotation)) {
                return machine;
            }
        }
        return null;
    }

    protected boolean canDetectMachineWithoutBlueprint(DynamicMachine machine) {
        return true;
    }

    public abstract CraftingStatus getControllerStatus();

    public abstract void setControllerStatus(CraftingStatus status);

    public IOInventory getInventory() {
        return inventory;
    }

    public EnumFacing getControllerRotation() {
        return controllerRotation;
    }

    public void setControllerRotation(@Nullable final EnumFacing facing) {
        if (!isHorizontalFacing(facing)) {
            return;
        }
        this.controllerRotation = facing;
        syncControllerBlockState(isStructureFormed());
        markDirty();
    }

    protected static boolean isHorizontalFacing(@Nullable final EnumFacing facing) {
        return facing != null && facing.getAxis().isHorizontal();
    }

    protected boolean isMMCEAsyncThread() {
        String threadName = Thread.currentThread().getName();
        return threadName.startsWith("MMCE-TaskExecutor") || threadName.startsWith("MMCE-ForkJoinPool");
    }

    @Nullable
    private static Chunk getLoadedChunkSafe(@Nullable final World world, final int chunkX, final int chunkZ) {
        if (world == null) {
            return null;
        }
        return world.getChunkProvider().getLoadedChunk(chunkX, chunkZ);
    }

    protected boolean isPatternAreaLoaded(@Nullable final BlockArray pattern, @Nullable final BlockPos ctrlPos) {
        World world = getWorld();
        if (world == null || pattern == null || ctrlPos == null) {
            return false;
        }
        StructureBoundingBox box = pattern.getPatternBoundingBox(ctrlPos);
        if (box.maxY < 0 || box.minY >= 256) {
            return false;
        }
        int minChunkX = box.minX >> 4;
        int maxChunkX = box.maxX >> 4;
        int minChunkZ = box.minZ >> 4;
        int maxChunkZ = box.maxZ >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (world.getChunkProvider().getLoadedChunk(cx, cz) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    protected IBlockState setControllerBlockState(@Nonnull final IBlockState newState,
                                                  final int flags) {
        world.setBlockState(getPos(), newState, flags);
        IBlockState afterState = world.getBlockState(getPos());
        if (world.isRemote || !(newState.getBlock() instanceof BlockController)) {
            return afterState;
        }

        EnumFacing expectedFacing = newState.getValue(BlockController.FACING);
        boolean expectedFormed = newState.getValue(BlockController.FORMED);
        boolean needsForcedWrite = !(afterState.getBlock() instanceof BlockController)
            || afterState.getValue(BlockController.FACING) != expectedFacing
            || afterState.getValue(BlockController.FORMED) != expectedFormed;
        if (!needsForcedWrite) {
            return afterState;
        }

        IBlockState beforeForcedState = afterState;
        Chunk chunk = world.getChunk(getPos());
        IBlockState chunkOldState = chunk.setBlockState(getPos(), newState);
        if (chunkOldState != null) {
            world.markAndNotifyBlock(getPos(), chunk, beforeForcedState, newState, flags);
        } else {
            world.notifyBlockUpdate(getPos(), beforeForcedState, newState, flags);
            world.markBlockRangeForRenderUpdate(getPos(), getPos());
            chunk.markDirty();
        }

        return world.getBlockState(getPos());
    }

    protected void syncControllerRotationTick() {
        if (world == null || getPos() == null || world.isRemote) {
            return;
        }
        IBlockState state = world.getBlockState(getPos());
        if (!(state.getBlock() instanceof BlockController)) {
            return;
        }
        syncControllerRotation(state);
    }

    protected void syncControllerRotation(@Nonnull final IBlockState state) {
        if (!(state.getBlock() instanceof BlockController)) {
            return;
        }
        if (!isHorizontalFacing(controllerRotation)) {
            controllerRotation = state.getValue(BlockController.FACING);
            markDirty();
        }
        boolean formed = isStructureFormed();
        if (needsControllerBlockStateSync(state, formed)) {
            syncControllerBlockState(formed);
        }
    }

    protected boolean needsControllerBlockStateSync(@Nonnull final IBlockState state,
                                                    final boolean formed) {
        return state.getBlock() instanceof BlockController
            && (state.getValue(BlockController.FACING) != controllerRotation
                || state.getValue(BlockController.FORMED) != formed);
    }

    protected void syncControllerBlockState(final boolean formed) {
        if (world == null || getPos() == null) {
            return;
        }
        if (!world.isRemote && isMMCEAsyncThread()) {
            IBlockState state = world.getBlockState(getPos());
            if (!needsControllerBlockStateSync(state, formed)) {
                return;
            }
            final BlockPos syncPos = getPos();
            ModularMachinery.EXECUTE_MANAGER.addSyncTask(() -> {
                if (world == null || isInvalid() || !Objects.equals(getPos(), syncPos)) {
                    return;
                }
                syncControllerBlockState(isStructureFormed());
            });
            return;
        }

        IBlockState state = world.getBlockState(getPos());
        if (!(state.getBlock() instanceof BlockController)) {
            return;
        }
        if (!isHorizontalFacing(controllerRotation)) {
            controllerRotation = state.getValue(BlockController.FACING);
            markDirty();
        }
        IBlockState newState = state.withProperty(BlockController.FACING, controllerRotation)
                                    .withProperty(BlockController.FORMED, formed);
        if (state.getValue(BlockController.FACING) == controllerRotation
            && state.getValue(BlockController.FORMED) == formed) {
            return;
        }
        setControllerBlockState(newState, world.isRemote ? 8 : 3);
        markForUpdate();
    }

    protected boolean canCheckStructure() {
        if (forceStructureCheck) {
            return true;
        }
        if (lastStructureCheckTick == -1 || (isStructureFormed() && foundComponents.isEmpty())) {
            return true;
        }
        if (!delayedStructureCheck) {
            return ticksExisted % structureCheckDelay == 0;
        }
        if (isStructureFormed()) {
            if (ticksExisted % Math.min(structureCheckDelay + currentRecipeSearchDelay(), maxStructureCheckDelay) == 0) {
                return true;
            } else {
                BlockPos pos = getPos();
                Vec3i min = foundPattern.getMin();
                Vec3i max = foundPattern.getMax();
                return MMWorldEventListener.INSTANCE.isAreaChanged(getWorld(), pos.add(min), pos.add(max));
            }
        } else {
            return ticksExisted % Math.min(structureCheckDelay + this.structureCheckCounter * 5, maxStructureCheckDelay) == 0;
        }
    }

    public int currentRecipeSearchDelay() {
        return Math.min(20 + this.recipeResearchRetryCounter * 5, 100);
    }

    public boolean isStructureFormed() {
        return this.foundMachine != null && this.foundPattern != null;
    }

    /**
     * A controller block registered for a specific machine must not be able to
     * switch to another machine just because its pattern also matches.
     */
    protected boolean isMachineAllowedByController(@Nullable final DynamicMachine machine) {
        return machine != null && (parentMachine == null || parentMachine.equals(machine));
    }

    protected void resetMachine(boolean clearData) {
        if (clearData) {
            setControllerStatus(CraftingStatus.MISSING_STRUCTURE);
            incrementStructureCheckCounter();
            resetRecipeSearchRetryCount();

            if (cleanCustomDataOnStructureCheckFailed) {
                customData = new NBTTagCompound();
                customModifiers.clear();
            }

            if (workMode == WorkMode.SYNC) {
                notifyStructureFormedState(false);
            } else {
                ModularMachinery.EXECUTE_MANAGER.addSyncTask(() -> notifyStructureFormedState(false));
            }
        }
        updateStatedMachineComponentSync(false);

        prevMachine = foundMachine;
        foundMachine = null;
        foundPattern = null;
        foundReplacements = null;
        parallelEqualizerHatchFound = false;
        upgradeModifiers.clear();
        foundDynamicPatterns.clear();
    }

    protected void resetRecipe() {
    }

    public void resetRecipeSearchRetryCount() {
        this.recipeResearchRetryCounter = 0;
    }

    public int incrementStructureCheckCounter() {
        structureCheckCounter++;
        return structureCheckCounter;
    }

    protected boolean matchesRotation(TaggedPositionBlockArray pattern, DynamicMachine machine, EnumFacing ctrlRotation) {
        if (pattern == null || !isMachineAllowedByController(machine)) {
            return false;
        }
        if (!getWorld().isAreaLoaded(pattern.getPatternBoundingBox(getPos()))) {
            return false;
        }

        DynamicMachine.ModifierReplacementMap replacements = machine.getModifiersAsMatchingReplacements();

        EnumFacing rotation = EnumFacing.NORTH;
        while (rotation != ctrlRotation) {
            rotation = rotation.rotateYCCW();
            replacements = replacements.rotateYCCW();
        }

        if (pattern.matches(getWorld(), getPos(), false, replacements) && matchesDynamicPatternRotation(machine, rotation)) {
            this.foundPattern = pattern;
            this.foundMachine = machine;
            this.foundReplacements = replacements;
            return true;
        }
        resetMachine(false);
        return false;
    }

    private boolean matchesRotationWithoutForming(TaggedPositionBlockArray pattern, DynamicMachine machine, EnumFacing ctrlRotation) {
        if (pattern == null || !isMachineAllowedByController(machine) ||
            !getWorld().isAreaLoaded(pattern.getPatternBoundingBox(getPos()))) {
            return false;
        }

        DynamicMachine.ModifierReplacementMap replacements = machine.getModifiersAsMatchingReplacements();
        EnumFacing rotation = EnumFacing.NORTH;
        while (rotation != ctrlRotation) {
            rotation = rotation.rotateYCCW();
            replacements = replacements.rotateYCCW();
        }

        return pattern.matches(getWorld(), getPos(), false, replacements) &&
            matchesDynamicPatternWithoutForming(machine, rotation);
    }

    protected boolean matchesDynamicPattern(final DynamicMachine machine) {
        for (final DynamicPattern.Status status : foundDynamicPatterns.values()) {
            DynamicPattern pattern = status.pattern();
            DynamicPattern.MatchResult result = pattern.matches(this, true, controllerRotation);
            if (!result.isMatched()) {
                return false;
            }
        }

        return true;
    }

    protected boolean matchesDynamicPatternRotation(final DynamicMachine machine, final EnumFacing rotation) {
        this.foundDynamicPatterns.clear();

        Map<String, DynamicPattern> dynamicPatterns = machine.getDynamicPatterns();
        if (dynamicPatterns.isEmpty()) {
            return true;
        }

        List<DynamicPattern.Status> foundDynamicPatterns = new ArrayList<>();
        for (final DynamicPattern dynamicPattern : dynamicPatterns.values()) {
            DynamicPattern.MatchResult matchResult = dynamicPattern.matches(this, false, rotation);
            if (matchResult.isMatched()) {
                foundDynamicPatterns.add(new DynamicPattern.Status(
                    dynamicPattern, matchResult.matchFacing(), matchResult.size())
                );
            } else {
                return false;
            }
        }

        for (final DynamicPattern.Status pattern : foundDynamicPatterns) {
            this.foundDynamicPatterns.put(pattern.pattern().getName(), pattern);
        }
        return true;
    }

    private boolean matchesDynamicPatternWithoutForming(final DynamicMachine machine, final EnumFacing rotation) {
        for (final DynamicPattern dynamicPattern : machine.getDynamicPatterns().values()) {
            if (!dynamicPattern.matches(this, false, rotation).isMatched()) {
                return false;
            }
        }
        return true;
    }

    protected void distributeCasingColor() {
        if (this.foundMachine == null || this.foundPattern == null) {
            return;
        }
        int color = this.foundMachine.getMachineColor();
        // Colorize Controller.
        setMachineColor(color);
        // Colorize Components.
        this.foundPattern.getTileBlocksArray().keySet().forEach(pos -> tryColorize(this.getPos().add(pos), color));
    }

    /**
     * 尝试对方块上色。
     *
     * @param pos   位置
     * @param color 颜色
     */
    private void tryColorize(BlockPos pos, int color) {
        TileEntity te = this.getWorld().getTileEntity(pos);
        if (te instanceof final ColorableMachineTile colorable) {
            if (colorable.getMachineColor() != color) {
                colorable.setMachineColor(color);
            }
        }
        //在上色的同时，对ME机械样板供应器写入控制器名称
        if (Mods.AE2.isPresent()) {
            writeName(te);
        }
    }

    @Method(modid = "appliedenergistics2")
    private void writeName(TileEntity te) {
        if (te instanceof MEPatternProvider mep) {
            var machine = this.foundMachine;
            var registry = machine.getRegistryName();
            var localizationKey = registry.getNamespace() + "." + registry.getPath();
            if (I18n.canTranslate(localizationKey)) {
                mep.setMachineName(localizationKey);
            } else {
                mep.setMachineName(machine.getOriginalLocalizedName().replaceAll("§.", "").replaceAll("#([A-Fa-f0-9]{3,6}(?:-[A-Fa-f0-9]{3,6})*)", ""));
            }
        }
    }

    public void resetStructureCheckCounter() {
        this.structureCheckCounter = 0;
    }

    /** 在服务端主线程重新匹配完整结构和动态长度，再重建组件；整个过程均绕过检测间隔。 */
    public void refreshStructure() {
        forceStructureCheck = true;
        try {
            syncControllerRotationTick();
            if (!doStructureCheck()) {
                updateComponents();
            } else {
                flushContextModifier();
            }
            updateStatedMachineComponentSync(isStructureFormed() && isWorking());
            resetRecipeSearchRetryCount();
            setSearchRecipeImmediately(true);
            markForUpdateSync();
        } finally {
            forceStructureCheck = false;
        }
    }

    protected void checkRotation() {
    }

    protected boolean doStructureCheck() {
        if (!canCheckStructure()) {
            return true;
        }
        checkRotation();
        // 检查多方块结构中的某个方块的区块是否被卸载，以免一些重要的配方运行失败。
        // 可能会提高一些性能开销，但是玩家体验更加重要。
        // Check if a block of a chunk in a multiblock structure is unloaded, so that some important recipes do not fail to run.
        // It may raise some performance overhead, but the player experience is more important.
        if (!checkStructure()) {
            if (getControllerStatus() != CraftingStatus.CHUNK_UNLOADED) {
                setControllerStatus(CraftingStatus.CHUNK_UNLOADED);
                markNoUpdateSync();
            }
            return false;
        }
        if (!isStructureFormed()) {
            if (getControllerStatus() != CraftingStatus.MISSING_STRUCTURE) {
                setControllerStatus(CraftingStatus.MISSING_STRUCTURE);
                markNoUpdateSync();
            }
            return false;
        }
        if (!isPatternAreaLoaded(foundPattern, getPos())) {
            if (getControllerStatus() != CraftingStatus.CHUNK_UNLOADED) {
                setControllerStatus(CraftingStatus.CHUNK_UNLOADED);
                markNoUpdateSync();
            }
            return false;
        }
        updateComponents();
        new MachineStructureUpdateEvent(this).postEvent();
        return true;
    }

    protected void updateStatedMachineComponentSync(final boolean working) {
        if (foundPattern == null) {
            return;
        }

        if (workMode == WorkMode.SYNC) {
            updateStatedMachineComponent(working);
        } else {
            ModularMachinery.EXECUTE_MANAGER.addSyncTask(() -> updateStatedMachineComponent(working));
        }
        requireUpdateComparatorLevel = true;
        markForUpdateSync();
    }

    protected void updateStatedMachineComponent(final boolean working) {
        if (foundPattern == null) {
            return;
        }
        final long start = System.nanoTime() / 1000;

        foundPattern.getPattern().forEach((pos, blockInfo) -> {
            if (!blockInfo.hasStatedMachineComponent()) {
                return;
            }

            BlockPos realPos = getPos().add(pos);
            IBlockState blockState = getWorld().getBlockState(realPos);
            Block block = blockState.getBlock();
            if (!(block instanceof BlockStatedMachineComponent)) {
                return;
            }

            getWorld().setBlockState(realPos, blockState.withProperty(
                BlockStatedMachineComponent.WORKING_STATE,
                working ? WorkingState.WORKING : WorkingState.IDLE), 2);
        });

        timeRecorder.addUsedTime((int) (System.nanoTime() / 1000 - start));
    }

    public RecipeCraftingContext createContext(ActiveMachineRecipe activeRecipe) {
        return createContext(activeRecipe, java.util.Collections.emptyList(), java.util.Collections.emptyList());
    }

    public RecipeCraftingContext createContext(ActiveMachineRecipe activeRecipe,
                                               java.util.Collection<RecipeModifier> semiPermanentModifiers,
                                               java.util.Collection<RecipeModifier> permanentModifiers) {
        return createContext(activeRecipe, resolveUpgradeModifiers(java.util.Collections.emptySet()),
            semiPermanentModifiers, permanentModifiers);
    }

    public RecipeCraftingContext createContext(ActiveMachineRecipe activeRecipe,
                                               java.util.Collection<RecipeModifier> effectiveUpgradeModifiers,
                                               java.util.Collection<RecipeModifier> semiPermanentModifiers,
                                               java.util.Collection<RecipeModifier> permanentModifiers) {
        RecipeCraftingContext context = foundMachine.createContext(activeRecipe, this);
        context.addModifiers(
            this.foundModifiers.values(),
            effectiveUpgradeModifiers,
            customModifiers.values(),
            semiPermanentModifiers,
            permanentModifiers
        );
        return context;
    }

    protected void onStructureFormed() {
        new MachineStructureFormedEvent(this).postEvent();
        new MachineStructureUpdateEvent(this).postEvent();

        if (!foundDynamicPatterns.isEmpty()) {
            addDynamicPatternToBlockArray();
        }

        if (workMode == WorkMode.SYNC) {
            notifyStructureFormedState(true);
        } else {
            ModularMachinery.EXECUTE_MANAGER.addSyncTask(() -> notifyStructureFormedState(true));
        }

        requireUpdateComparatorLevel = true;
        resetStructureCheckCounter();
        if (prevMachine != null && !prevMachine.equals(foundMachine)) {
            resetRecipe();
        } else {
            prevMachine = null;
        }
        markNoUpdateSync();
    }

    public void notifyStructureFormedState(boolean formed) {
        syncControllerBlockState(formed);
    }

    private void addDynamicPatternToBlockArray() {
        this.foundPattern = new TaggedPositionBlockArray(foundPattern);
        for (final DynamicPattern.Status status : foundDynamicPatterns.values()) {
            DynamicPattern pattern = status.pattern();
            pattern.addPatternToBlockArray(foundPattern, status.size(), status.matchFacing(), controllerRotation);
        }
        this.foundPattern.flushTileBlocksCache();
    }

    /**
     * <p>检查机械结构。</p>
     * <p>Check machine structure.</p>
     *
     * @return Returns false when there is a square block in the structure that is not loaded, and true in all other cases.
     */
    protected boolean checkStructure() {
        if (!canCheckStructure()) {
            return true;
        }

        lastStructureCheckTick = ticksExisted;

        if (isStructureFormed() && !forceStructureCheck) {
            BlockPos ctrlPos = getPos();
            //Is chunk area loaded? Prevention of unanticipated consumption of something.
            if (!isMachineAllowedByController(foundMachine)) {
                resetMachine(true);
            } else if (!getWorld().isAreaLoaded(foundPattern.getPatternBoundingBox(ctrlPos))) {
                return false;
            }
            if (isStructureFormed()) {
                if (this.foundMachine.isRequiresBlueprint() && !this.foundMachine.equals(getBlueprintMachine())) {
                    resetMachine(true);
                } else if (!foundPattern.matches(getWorld(), ctrlPos, true, this.foundReplacements) ||
                    !matchesDynamicPattern(foundMachine)) {
                    resetMachine(true);
                }
            }
        }

        if (!forceStructureCheck && this.foundMachine != null && this.foundPattern != null && this.controllerRotation != null && this.foundReplacements != null) {
            return true;
        }

        resetMachine(false);

        // First, check blueprint machine.
        DynamicMachine blueprint = getBlueprintMachine();
        if (blueprint != null) {
            if (matchesRotation(
                BlockArrayCache.getBlockArrayCache(blueprint.getPattern(), controllerRotation),
                blueprint, controllerRotation)) {
                onStructureFormed();
                return true;
            }
        }

        // After, check parentMachine.
        if (parentMachine != null) {
            if (parentMachine.isRequiresBlueprint() && !parentMachine.equals(blueprint)) {
                // ParentMachine needs blueprint, but controller not has that, end check.
                return true;
            }
            if (matchesRotation(
                BlockArrayCache.getBlockArrayCache(parentMachine.getPattern(), controllerRotation),
                parentMachine, controllerRotation)) {
                onStructureFormed();
                return true;
            }
            // This controller is dedicated to parentMachine, it cannot become other, end check.
            return true;
        }

        // Finally, check all registered machinery.
        checkAllPatterns();

        if (!isStructureFormed()) {
            resetMachine(true);
        }
        return true;
    }

    protected void checkAllPatterns() {
        BlockPos ctrlPos = getPos();
        for (DynamicMachine machine : MachineRegistry.getRegistry()) {
            if (machine.isRequiresBlueprint()) {
                continue;
            }
            TaggedPositionBlockArray pattern = BlockArrayCache.getBlockArrayCache(
                machine.getPattern(), controllerRotation);

            if (!getWorld().isAreaLoaded(pattern.getPatternBoundingBox(ctrlPos))) {
                continue;
            }

            if (matchesRotation(pattern, machine, controllerRotation)) {
                onStructureFormed();
                break;
            }
        }
    }

    protected void updateComponents() {
        if (this.foundMachine == null || this.foundPattern == null || this.controllerRotation == null || this.foundReplacements == null) {
            this.foundComponents.forEach((i, map) -> map.forEach((te, c) -> MachineComponentManager.INSTANCE.removeOwner(te, this)));
            this.foundComponents.clear();
            this.foundEventListeners = java.util.Collections.emptyList();
            this.generalComponents.clear();
            this.foundModifiers.clear();
            this.foundUpgrades.clear();
            this.upgradeModifiers.clear();
            this.foundSmartInterfaces.clear();
            this.parallelEqualizerHatchFound = false;

            resetMachine(false);
            return;
        }
        if (!canCheckStructure()) {
            return;
        }

        boolean hadUpgradeModifiers = !this.upgradeModifiers.isEmpty();
        this.foundUpgrades.clear();
        this.upgradeModifiers.clear();
        this.foundUpgradeBuses.clear();
        this.foundComponents.forEach((i, map) -> map.forEach((te, c) -> MachineComponentManager.INSTANCE.removeOwner(te, this)));
        this.foundComponents.clear();
        this.generalComponents.clear();
        this.foundSmartInterfaces.clear();
        this.foundParallelControllers.clear();
        this.parallelEqualizerHatchFound = false;
        Map<Long, Map<TileEntity, ProcessingComponent<?>>> found = new Long2ObjectOpenHashMap<>();

        this.foundPattern.getTileBlocksArray().forEach((pos, info) -> checkAndAddComponents(pos, getPos(), found));
        if (found.isEmpty()) this.foundComponents.put(0L, generalComponents);
        else {
            this.foundComponents.putAll(found);
            this.foundComponents.values().forEach(c -> c.putAll(generalComponents));
        }
        updateFoundEventListeners();
        this.componentSet.clear();
        this.generalComponentSet.clear();
        this.foundModifiers.clear();
        updateModifiers();
        updateMultiBlockModifiers();
        refreshUpgradeModifiers();
        if (hadUpgradeModifiers || !this.upgradeModifiers.isEmpty()) {
            flushContextModifier();
        }
        if (workMode == WorkMode.SYNC) {
            distributeCasingColor();
        } else {
            ModularMachinery.EXECUTE_MANAGER.addSyncTask(this::distributeCasingColor);
        }
    }

    private void updateFoundEventListeners() {
        List<List<MachineComponentTileNotifiable>> listenersByGroup = new ObjectArrayList<>();
        for (Map<TileEntity, ProcessingComponent<?>> components : foundComponents.values()) {
            List<MachineComponentTileNotifiable> listeners = new ObjectArrayList<>();
            for (TileEntity tile : components.keySet()) {
                if (tile instanceof MachineComponentTileNotifiable listener) {
                    listeners.add(listener);
                }
            }
            if (!listeners.isEmpty()) {
                listenersByGroup.add(listeners);
            }
        }
        foundEventListeners = listenersByGroup;
    }

    private void checkAndAddComponents(final BlockPos pos, final BlockPos ctrlPos, final Map<Long,Map<TileEntity, ProcessingComponent<?>>> found) {
        BlockPos realPos = ctrlPos.add(pos);
        if (realPos.getY() < 0 || realPos.getY() >= 256) {
            return;
        }
        World world = getWorld();
        Chunk chunk = getLoadedChunkSafe(world, realPos.getX() >> 4, realPos.getZ() >> 4);
        if (chunk == null) {
            return;
        }
        TileEntity te = chunk.getTileEntity(realPos, Chunk.EnumCreateEntityType.CHECK);
        if (te == null && !isMMCEAsyncThread()) {
            te = world.getTileEntity(realPos);
        }
        List<MachineComponent<?>> components = new ObjectArrayList<>();
        if (te instanceof MachineComponentTile mte) {
            MachineComponent<?> pc;
            if ((pc = mte.provideComponent()) != null)
                components.add(pc);
        } else {
            if (te == null) {
                return;
            }
            MachineComponent<?> proxiedComponent = MachineComponentProxyRegistry.INSTANCE.proxy(te);
            if (proxiedComponent == null) {
                return;
            }
            components.add(proxiedComponent);
        }

        if (te instanceof MachineCombinationComponent mcc) {
            components.addAll(mcc.provideComponents());
        }

        if (components.isEmpty()) {
            return;
        }

        ComponentSelectorTag tag = this.foundPattern.getTag(pos);

        for (var component : components) {
            if (!component.isAsyncSupported()) {
                workMode = WorkMode.SEMI_SYNC;
            }

            addComponent(component, tag, te, found);
            if (component.getComponentType() == ComponentTypesMM.COMPONENT_PARALLEL_EQUALIZER) {
                parallelEqualizerHatchFound = true;
            }
            if (component instanceof TileParallelController.ParallelControllerProvider p) {
                this.foundParallelControllers.add(p);
                return;
            }
            checkAndAddUpgradeBus(component);
            checkAndAddSmartInterface(component, realPos);
        }
    }

    public void checkAndAddUpgradeBus(final MachineComponent<?> component) {
        if (!(component instanceof final TileUpgradeBus.UpgradeBusProvider upgradeBus)) {
            return;
        }
        upgradeBus.boundMachine(this);
        foundUpgradeBuses.add(upgradeBus);

        addMachineUpgrades(upgradeBus.getUpgrades(this));
    }

    public void refreshMachineUpgrades() {
        boolean hadUpgradeModifiers = !upgradeModifiers.isEmpty();
        foundUpgrades.clear();
        for (final TileUpgradeBus.UpgradeBusProvider upgradeBus : foundUpgradeBuses) {
            addMachineUpgrades(upgradeBus.getUpgrades(this));
        }
        syncMachineUpgradeNames();
        refreshUpgradeModifiers();
        if (hadUpgradeModifiers || !upgradeModifiers.isEmpty()) {
            flushContextModifier();
        }
    }

    protected void refreshUpgradeModifiers() {
        upgradeModifiers.clear();
        if (foundUpgrades.isEmpty()) {
            return;
        }
        for (final List<MachineUpgrade> upgrades : foundUpgrades.values()) {
            for (final MachineUpgrade upgrade : upgrades) {
                upgrade.collectStaticModifiers(upgradeModifiers);
            }
        }
    }

    public Map<String, RecipeModifier> getUpgradeModifiers() {
        return upgradeModifiers;
    }

    public java.util.Collection<RecipeModifier> resolveUpgradeModifiers(Set<String> overriddenKeys) {
        if (overriddenKeys.isEmpty() && customModifiers.isEmpty()) {
            return upgradeModifiers.values();
        }
        List<RecipeModifier> resolved = new ObjectArrayList<>(upgradeModifiers.size());
        upgradeModifiers.forEach((key, modifier) -> {
            if (!overriddenKeys.contains(key) && !customModifiers.containsKey(key)) {
                resolved.add(modifier);
            }
        });
        return resolved;
    }

    protected void addMachineUpgrades(final Map<UpgradeType, List<MachineUpgrade>> found) {
        found.forEach((type, newUpgrades) -> {
            List<MachineUpgrade> upgrades = foundUpgrades.computeIfAbsent(type.getName(), v -> new ArrayList<>());
            add:
            for (final MachineUpgrade newUpgrade : newUpgrades) {
                for (final MachineUpgrade u : upgrades) {
                    if (newUpgrade.equals(u)) {
                        if (u.getStackSize() >= u.getType().getMaxStackSize()) {
                            continue add;
                        }
                        newUpgrade.incrementStackSize(u.getStackSize());
                        continue add;
                    }
                }
                upgrades.add(newUpgrade);
            }
        });
        syncMachineUpgradeNames();
    }

    protected void syncMachineUpgradeNames() {
        Set<String> names = new ObjectOpenHashSet<>(foundUpgrades.keySet());
        if (syncedUpgradeNames.equals(names)) {
            return;
        }
        syncedUpgradeNames.clear();
        syncedUpgradeNames.addAll(names);
        if (world != null && !world.isRemote) {
            markForUpdateSync();
        }
    }


    protected void updateMultiBlockModifiers() {
        for (MultiBlockModifierReplacement mod : foundMachine.getMultiBlockModifiers()) {
            if (!mod.matches(this)) {
                continue;
            }
            this.foundModifiers.put(mod.getModifierName(), mod.getModifiers());
        }
    }

    protected void updateModifiers() {
        int rotations = 0;
        EnumFacing rot = EnumFacing.NORTH;
        while (rot != this.controllerRotation) {
            rot = rot.rotateYCCW();
            rotations++;
        }

        for (Map.Entry<BlockPos, List<SingleBlockModifierReplacement>> offsetModifiers : foundMachine.getModifiers().entrySet()) {
            BlockPos at = offsetModifiers.getKey();
            for (int i = 0; i < rotations; i++) {
                at = new BlockPos(at.getZ(), at.getY(), -at.getX());
            }
            BlockPos realAt = this.getPos().add(at);
            for (SingleBlockModifierReplacement mod : offsetModifiers.getValue()) {
                BlockArray.BlockInformation info = mod.getBlockInformation();
                for (int i = 0; i < rotations; i++) {
                    info = info.copyRotateYCCW();
                }
                if (info.matches(getWorld(), realAt, true)) {
                    foundModifiers.put(mod.getModifierName(), mod.getModifiers());
                }
            }
        }
    }

    public void checkAndAddSmartInterface(MachineComponent<?> component, BlockPos realPos) {
        if (!(component instanceof final TileSmartInterface.SmartInterfaceProvider smartInterface) || foundMachine.smartInterfaceTypesIsEmpty()) {
            return;
        }
        SmartInterfaceData data = smartInterface.getMachineData(getPos());
        Map<String, SmartInterfaceType> notFoundInterface = foundMachine.getFilteredType(foundSmartInterfaces.values());

        if (data != null) {
            String type = data.getType();

            if (foundMachine.hasSmartInterfaceType(type)) {
                foundSmartInterfaces.put(smartInterface, type);
            } else {
                smartInterface.removeMachineData(realPos);
            }
        } else {
            if (notFoundInterface.isEmpty()) {
                Optional<SmartInterfaceType> typeOpt = foundMachine.getFirstSmartInterfaceType();
                if (typeOpt.isPresent()) {
                    SmartInterfaceType type = typeOpt.get();
                    smartInterface.addMachineData(getPos(), foundMachine.getRegistryName(), type.getType(), type.getDefaultValue(), true);
                    foundSmartInterfaces.put(smartInterface, type.getType());
                }
            } else {
                SmartInterfaceType type = notFoundInterface.values().stream().sorted().findFirst().get();
                smartInterface.addMachineData(getPos(), foundMachine.getRegistryName(), type.getType(), type.getDefaultValue(), true);
                foundSmartInterfaces.put(smartInterface, type.getType());
            }
        }
    }

    public IWorld getIWorld() {
        return CraftTweakerMC.getIWorld(getWorld());
    }

    public crafttweaker.api.block.IBlockState getIBlockState() {
        BlockPos ctrlPos = getPos();
        if (ctrlPos.getY() < 0 || ctrlPos.getY() >= 256) {
            return CraftTweakerMC.getBlockState(Blocks.AIR.getDefaultState());
        }
        Chunk chunk = getLoadedChunkSafe(getWorld(), ctrlPos.getX() >> 4, ctrlPos.getZ() >> 4);
        if (chunk == null) {
            return CraftTweakerMC.getBlockState(Blocks.AIR.getDefaultState());
        }
        return CraftTweakerMC.getBlockState(chunk.getBlockState(ctrlPos));
    }

    @Override
    public IFacing getFacing() {
        return CraftTweakerMC.getIFacing(controllerRotation);
    }

    public IBlockPos getIPos() {
        return CraftTweakerMC.getIBlockPos(getPos());
    }

    @Override
    public IBlockPos rotateWithControllerFacing(final IBlockPos posCT) {
        BlockPos pos = CraftTweakerMC.getBlockPos(posCT);
        return CraftTweakerMC.getIBlockPos(MiscUtils.rotateYCCWNorthUntil(pos, controllerRotation == null ? EnumFacing.NORTH : controllerRotation));
    }

    public String getFormedMachineName() {
        return isStructureFormed() ? foundMachine.getRegistryName().toString() : null;
    }

    public IData getCustomData() {
        return CraftTweakerMC.getIDataModifyable(customData);
    }

    public void setCustomData(IData data) {
        customData = CraftTweakerMC.getNBTCompound(data);
        markNoUpdateSync();
    }

    public NBTTagCompound getCustomDataTag() {
        return customData;
    }

    public void setCustomDataTag(NBTTagCompound customData) {
        this.customData = customData;
    }

    public boolean hasModifier(String key) {
        return customModifiers.containsKey(key) || upgradeModifiers.containsKey(key);
    }

    /**
     * <p>机器开始检查配方能否工作。</p>
     *
     * @param context RecipeCraftingContext
     * @return CraftingCheckResult
     */
    public RecipeCraftingContext.CraftingCheckResult onCheck(RecipeCraftingContext context) {
        RecipeCraftingContext.CraftingCheckResult failure = checkPreStartResult(context);
        if (failure != null) {
            return failure;
        }

        RecipeCraftingContext.CraftingCheckResult result = context.getActiveRecipe().canStartCrafting(context);
        return checkStartResult(context, result);
    }

    /**
     * <p>机器开始检查配方能否工作，只在重新开始时调用。</p>
     *
     * @param context RecipeCraftingContext
     * @return CraftingCheckResult
     */
    public RecipeCraftingContext.CraftingCheckResult onRestartCheck(RecipeCraftingContext context) {
        RecipeCraftingContext.CraftingCheckResult failure = checkPreStartResult(context);
        if (failure != null) {
            return failure;
        }

        RecipeCraftingContext.CraftingCheckResult result = context.getActiveRecipe().canRestartCrafting(context);
        return checkStartResult(context, result);
    }

    @Nullable
    public RecipeCraftingContext.CraftingCheckResult checkPreStartResult(final RecipeCraftingContext context) {
        // 重启缓存配方时同样先检查模式，不能绕过搜索阶段的筛选。
        CraftCheck modeCheck = context.getParentRecipe().checkControllerModes(this);
        if (!modeCheck.isSuccess()) {
            RecipeCraftingContext.CraftingCheckResult failure = new RecipeCraftingContext.CraftingCheckResult();
            failure.addError(modeCheck.getUnlocalizedMessage());
            return failure;
        }

        RecipeCheckEvent event = new RecipeCheckEvent(this, context, Phase.START);
        event.postEvent();

        if (event.isFailure()) {
            RecipeCraftingContext.CraftingCheckResult failure = new RecipeCraftingContext.CraftingCheckResult();
            failure.addError(event.getFailureReason());
            return failure;
        }
        return null;
    }

    @Nonnull
    public RecipeCraftingContext.CraftingCheckResult checkStartResult(final RecipeCraftingContext context, final RecipeCraftingContext.CraftingCheckResult result) {
        if (result.isFailure()) {
            return result;
        }

        RecipeCheckEvent event = new RecipeCheckEvent(this, context, Phase.END);
        event.postEvent();

        if (event.isFailure()) {
            RecipeCraftingContext.CraftingCheckResult failure = new RecipeCraftingContext.CraftingCheckResult();
            failure.addError(event.getFailureReason());
            return failure;
        }

        return result;
    }

    /**
     * <p>机器开始执行逻辑。</p>
     */
    public void onMachineTick(Phase phase) {
        if (phase == Phase.START) {
            resetUpgradeModifierOverrides();
        }
        new MachineTickEvent(this, phase).postEvent();
    }

    protected void resetUpgradeModifierOverrides() {
        for (RecipeThread thread : getRecipeThreadList()) {
            thread.resetUpgradeModifierOverrides();
        }
    }

    @Override
    public void addPermanentModifier(String key, RecipeModifier newModifier) {
        if (newModifier != null) {
            customModifiers.put(key, newModifier);
            flushContextModifier();
        }
    }

    @Override
    public void removePermanentModifier(String key) {
        if (hasModifier(key)) {
            customModifiers.remove(key);
            flushContextModifier();
        }
    }

    public abstract void flushContextModifier();

    public Map<TileSmartInterface.SmartInterfaceProvider, String> getFoundSmartInterfaces() {
        return foundSmartInterfaces;
    }

    public Map<String, List<MachineUpgrade>> getFoundUpgrades() {
        return foundUpgrades;
    }

    public List<TileUpgradeBus.UpgradeBusProvider> getFoundUpgradeBuses() {
        return foundUpgradeBuses;
    }

    public List<TileParallelController.ParallelControllerProvider> getFoundParallelControllers() {
        return foundParallelControllers;
    }

    public Map<Long, Map<TileEntity, ProcessingComponent<?>>> getFoundComponents() {
        return foundComponents;
    }

    public List<List<MachineComponentTileNotifiable>> getFoundEventListeners() {
        return foundEventListeners;
    }

    protected boolean hasParallelEqualizerHatch() {
        return parallelEqualizerHatchFound;
    }

    public Map<TileEntity, ProcessingComponent<?>> getGeneralComponents() {
        return generalComponents;
    }

    public DynamicMachine.ModifierReplacementMap getFoundReplacements() {
        return foundReplacements;
    }

    public Map<String, RecipeModifier> getCustomModifiers() {
        return customModifiers;
    }

    public Map<String, List<RecipeModifier>> getFoundModifiers() {
        return foundModifiers;
    }

    @Nullable
    public SmartInterfaceData getSmartInterfaceData(String requiredType) {
        SmartInterfaceData result = null;
        BlockPos ctrlPos = getPos();
        Long recipeGroup = smartInterfaceRecipeGroup.get();
        for (Map.Entry<TileSmartInterface.SmartInterfaceProvider, String> entry : foundSmartInterfaces.entrySet()) {
            if (!entry.getValue().equals(requiredType)) {
                continue;
            }
            if (recipeGroup != null && !isSmartInterfaceInGroup(entry.getKey(), recipeGroup)) {
                continue;
            }
            SmartInterfaceData data = entry.getKey().getMachineData(ctrlPos);
            if (data == null) {
                continue;
            }
            if (result == null) {
                result = data;
            } else if (Float.compare(result.getValue(), data.getValue()) != 0) {
                SmartInterfaceType type = foundMachine.getSmartInterfaceType(requiredType);
                return type == null
                    ? null
                    : new SmartInterfaceData(ctrlPos, foundMachine.getRegistryName(), requiredType, type.getDefaultValue());
            }
        }
        return result;
    }

    /** 结构未成型时，专用控制器和蓝图仍可提供模式按钮的定义。 */
    @Nullable
    public DynamicMachine getControllerModeMachine() {
        if (foundMachine != null) {
            return foundMachine;
        }
        return parentMachine != null ? parentMachine : getBlueprintMachine();
    }

    @Override
    public int getControllerMode(String name) {
        DynamicMachine machine = foundMachine;
        ControllerMode mode = machine == null ? null : machine.getControllerMode(name);
        if (mode == null) {
            throw new IllegalArgumentException("No controller mode registered for this machine: " + name);
        }
        return controllerModes.getValue(machine.getRegistryName(), mode);
    }

    @Override
    public boolean setControllerMode(String name, int value) {
        DynamicMachine machine = foundMachine;
        if (world == null || world.isRemote || machine == null || !isStructureFormed()) {
            return false;
        }
        ControllerMode mode = machine.getControllerMode(name);
        if (mode == null || !controllerModes.setValue(machine.getRegistryName(), mode, value)) {
            return false;
        }
        resetRecipeSearchRetryCount();
        setSearchRecipeImmediately(true);
        // 复用控制器已有的存档和客户端同步，不修改智能接口或正在运行的配方。
        markForUpdateSync();
        return true;
    }

    public long getControllerModeVersion() {
        return controllerModes.getVersion();
    }

    public void beginSmartInterfaceRecipeCheck(long groupId) {
        smartInterfaceRecipeGroup.set(groupId);
    }

    public void endSmartInterfaceRecipeCheck() {
        smartInterfaceRecipeGroup.remove();
    }

    public SmartInterfaceData[] getSmartInterfaceDataList() {
        return getSmartInterfaceDataList(-1, false);
    }

    /**
     * 获取指定配方组中的所有智能数据接口数据。
     * 智能数据接口应与同一仓室的其他组件返回相同的组号。结构中存在分组接口时，
     * 未分组接口不会参与配方组检查；只有完全没有分组接口时才使用未分组接口。
     */
    public SmartInterfaceData[] getSmartInterfaceDataList(long groupId) {
        return getSmartInterfaceDataList(groupId, true);
    }

    public boolean isSmartInterfaceInGroup(TileSmartInterface.SmartInterfaceProvider provider, long groupId) {
        if (!foundSmartInterfaces.containsKey(provider)) {
            return false;
        }
        boolean hasGroupedInterface = foundSmartInterfaces.keySet().stream()
            .anyMatch(foundProvider -> foundProvider.getGroupID() >= 0);
        return hasGroupedInterface
            ? provider.getGroupID() == groupId
            : provider.getGroupID() < 0;
    }

    private SmartInterfaceData[] getSmartInterfaceDataList(long groupId, boolean filterGroup) {
        List<SmartInterfaceData> dataList = new ArrayList<>();
        BlockPos ctrlPos = getPos();
        boolean hasGroupedInterface = filterGroup && foundSmartInterfaces.keySet().stream()
            .anyMatch(provider -> provider.getGroupID() >= 0);
        foundSmartInterfaces.forEach((provider, type) -> {
            long interfaceGroupId = provider.getGroupID();
            if (filterGroup && (hasGroupedInterface
                ? interfaceGroupId != groupId
                : interfaceGroupId >= 0)) {
                return;
            }
            SmartInterfaceData data = provider.getMachineData(ctrlPos);
            if (data != null) {
                dataList.add(data);
            }
        });
        return dataList.toArray(new SmartInterfaceData[0]);
    }

    public String[] getFoundModifierReplacements() {
        return foundModifiers.keySet().toArray(new String[0]);
    }

    public boolean hasModifierReplacement(String modifierName) {
        return foundModifiers.containsKey(modifierName);
    }

    @Override
    public boolean hasMachineUpgrade(final String upgradeName) {
        List<MachineUpgrade> upgrades = foundUpgrades.get(upgradeName);
        return upgrades != null && !upgrades.isEmpty() || world != null && world.isRemote && syncedUpgradeNames.contains(upgradeName);
    }

    @Nullable
    @Override
    public MachineUpgrade[] getMachineUpgrade(final String upgradeName) {
        List<MachineUpgrade> upgrades = foundUpgrades.get(upgradeName);
        if (upgrades == null) {
            return new MachineUpgrade[0];
        }

        List<MachineUpgrade> filtered = new ArrayList<>();
        for (final MachineUpgrade upgrade : upgrades) {
            TileUpgradeBus parentBus = upgrade.getParentBus();
            if (parentBus == null) {
                continue;
            }
            upgrade.readNBT(parentBus.provideComponent().getUpgradeCustomData(upgrade));
            filtered.add(upgrade);
        }

        return filtered.toArray(new MachineUpgrade[0]);
    }

    @Nullable
    @Override
    public IDynamicPatternInfo getDynamicPattern(final String patternName) {
        return foundDynamicPatterns.get(patternName);
    }

    @Override
    public int getBlocksInPattern(final IItemStack blockStack) {
        if (foundPattern == null || blockStack == null) {
            return 0;
        }
        IBlockDefinition blockDef = blockStack.asBlock().getDefinition();
        if (blockStack.getMetadata() == OreDictionary.WILDCARD_VALUE) {
            return getBlocksInPattern(blockDef.getDefaultState().matchBlock());
        } else {
            return getBlocksInPattern(blockDef.getStateFromMeta(blockStack.getMetadata()));
        }
    }

    @Override
    public int getBlocksInPattern(final IBlockStateMatcher blockStateMatcher) {
        if (foundPattern == null) {
            return 0;
        }
        return getBlocksInPatternInternal(state -> blockStateMatcher.matches(CraftTweakerMC.getBlockState(state)));
    }

    @Override
    public int getBlocksInPattern(final String blockName) {
        if (foundPattern == null) {
            return 0;
        }
        List<IBlockState> applicable = BlockArray.BlockInformation.getDescriptor(blockName).getApplicable();
        return getBlocksInPatternInternal(applicable::contains);
    }

    @Override
    public int getBlocksInPattern(final IBlockStatePredicate predicate) {
        if (foundPattern == null) {
            return 0;
        }
        return getBlocksInPatternInternal(state -> predicate.test(CraftTweakerMC.getBlockState(state)));
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(IItemStack blockStack) {
        if (foundPattern == null || blockStack == null) {
            return new IBlockPos[0];
        }
        IBlockDefinition blockDef = blockStack.asBlock().getDefinition();
        if (blockStack.getMetadata() == OreDictionary.WILDCARD_VALUE) {
            return getBlockPosInPattern(blockDef.getDefaultState().matchBlock());
        } else {
            return getBlockPosInPattern(blockDef.getStateFromMeta(blockStack.getMetadata()));
        }
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(IBlockStateMatcher blockStateMatcher) {
        if (foundPattern == null) {
            return new IBlockPos[0];
        }
        return getBlockPossInPatternInternal(state -> blockStateMatcher.matches(CraftTweakerMC.getBlockState(state)));
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(String blockName) {
        if (foundPattern == null) {
            return new IBlockPos[0];
        }
        List<IBlockState> applicable = BlockArray.BlockInformation.getDescriptor(blockName).getApplicable();
        return getBlockPossInPatternInternal(applicable::contains);
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(IBlockStatePredicate predicate) {
        if (foundPattern == null) {
            return new IBlockPos[0];
        }
        return getBlockPossInPatternInternal(state -> predicate.test(CraftTweakerMC.getBlockState(state)));
    }

    public int getBlocksInPatternInternal(final Predicate<IBlockState> predicate) {
        TaggedPositionBlockArray pattern = this.foundPattern;
        World world = getWorld();
        if (pattern == null || world == null) {
            return 0;
        }
        BlockPos ctrlPos = getPos();
        int count = 0;
        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;
        Chunk lastChunk = null;
        for (final BlockPos pos : pattern.getPattern().keySet()) {
            int x = ctrlPos.getX() + pos.getX();
            int y = ctrlPos.getY() + pos.getY();
            int z = ctrlPos.getZ() + pos.getZ();
            if (y < 0 || y >= 256) {
                continue;
            }
            int chunkX = x >> 4;
            int chunkZ = z >> 4;
            if (chunkX != lastChunkX || chunkZ != lastChunkZ) {
                lastChunk = world.getChunkProvider().getLoadedChunk(chunkX, chunkZ);
                lastChunkX = chunkX;
                lastChunkZ = chunkZ;
            }
            if (lastChunk == null) {
                continue;
            }
            IBlockState state = lastChunk.getBlockState(x, y, z);
            if (state.getBlock() == Blocks.AIR) {
                continue;
            }
            if (predicate.test(state)) {
                count++;
            }
        }
        return count;
    }

    public IBlockPos[] getBlockPossInPatternInternal(final Predicate<IBlockState> predicate) {
        TaggedPositionBlockArray pattern = this.foundPattern;
        World world = getWorld();
        if (pattern == null || world == null) {
            return new IBlockPos[0];
        }
        BlockPos ctrlPos = getPos();
        List<IBlockPos> poss = new ObjectArrayList<>();
        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;
        Chunk lastChunk = null;
        for (final BlockPos pos : pattern.getPattern().keySet()) {
            int x = ctrlPos.getX() + pos.getX();
            int y = ctrlPos.getY() + pos.getY();
            int z = ctrlPos.getZ() + pos.getZ();
            if (y < 0 || y >= 256) {
                continue;
            }
            int chunkX = x >> 4;
            int chunkZ = z >> 4;
            if (chunkX != lastChunkX || chunkZ != lastChunkZ) {
                lastChunk = world.getChunkProvider().getLoadedChunk(chunkX, chunkZ);
                lastChunkX = chunkX;
                lastChunkZ = chunkZ;
            }
            if (lastChunk == null) {
                continue;
            }
            IBlockState state = lastChunk.getBlockState(x, y, z);
            if (state.getBlock() == Blocks.AIR) {
                continue;
            }
            if (predicate.test(state)) {
                poss.add(CraftTweakerMC.getIBlockPos(pos));
            }
        }
        return poss.toArray(new IBlockPos[0]);
    }

    @Nullable
    @Override
    @SuppressWarnings("ConstantValue")
    public IPlayer getOwnerIPlayer() {
        if (owner == null) {
            return null;
        }
        MinecraftServer server = getWorld().getMinecraftServer();
        if (server == null) {
            return null;
        }
        EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(owner);
        return player != null ? CraftTweakerMC.getIPlayer(player) : null;
    }

    @Nullable
    @Override
    public String getOwnerName() {
        if (owner == null) {
            return null;
        }
        MinecraftServer server = getWorld().getMinecraftServer();
        if (server == null) {
            return null;
        }
        GameProfile profile = server.getPlayerProfileCache().getProfileByUUID(owner);
        return profile != null ? profile.getName() : null;
    }

    @Nullable
    @Override
    public String getOwnerUUIDString() {
        return owner == null ? null : owner.toString();
    }

    public Map<String, DynamicPattern.Status> getDynamicPatterns() {
        return foundDynamicPatterns;
    }

    public TileMultiblockMachineController getController() {
        return this;
    }

    public void incrementRecipeSearchRetryCount() {
        recipeResearchRetryCounter++;
    }

    @Override
    public void markNoUpdate() {
        super.markNoUpdate();
        requireUpdateComparatorLevel = false;
    }

    @Override
    public void validate() {
        super.validate();
        if (!world.isRemote) {
            return;
        }

        ClientProxy.clientScheduler.addRunnable(() -> {
            BlockModelHider.hideOrShowBlocks(this);
            notifyStructureFormedState(isStructureFormed());
        }, 0);
        loaded = true;
    }

    @Override
    public void invalidate() {
        super.invalidate();
        loaded = false;
        this.foundComponents.forEach((i, map) -> map.forEach((te,c) -> MachineComponentManager.INSTANCE.removeOwner(te, this)));

        if (getWorld().isRemote) {
            BlockModelHider.hideOrShowBlocks(this);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!world.isRemote) {
            syncControllerRotationTick();
        }
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
    }

    @Override
    public void readCustomNBT(NBTTagCompound compound) {
        super.readCustomNBT(compound);
        controllerModes.deserialize(compound.getCompoundTag("controllerModes"));
        // 旧存档没有这个字段，保持原有的 GEO 模型显示行为。
        geoModelEnabled = !compound.hasKey("geoModelEnabled") || compound.getBoolean("geoModelEnabled");
        this.inventory = IOInventory.deserialize(this, compound.getCompoundTag("items"));
        this.inventory.setStackLimit(1, BLUEPRINT_SLOT);

        if (compound.hasKey("owner")) {
            String ownerUUIDStr = compound.getString("owner");
            try {
                this.owner = UUID.fromString(ownerUUIDStr);
            } catch (Exception e) {
                ModularMachinery.log.warn("Invalid owner uuid {}", ownerUUIDStr, e);
            }
        }

        readMachineNBT(compound);
        readSyncedUpgradeNames(compound);

        if (loaded && world.isRemote) {
            ClientProxy.clientScheduler.addRunnable(() -> {
                BlockModelHider.hideOrShowBlocks(this);
                notifyStructureFormedState(isStructureFormed());
                if (!isStructureFormed()) {
                    animationFactory = null;
                }
            }, 0);
        }
    }

    @Override
    public void readNetNBT(NBTTagCompound compound) {
        super.readNetNBT(compound);
        readSyncedUpgradeNames(compound);
    }

    protected void readSyncedUpgradeNames(NBTTagCompound compound) {
        syncedUpgradeNames.clear();
        if (!compound.hasKey("machineUpgrades", Constants.NBT.TAG_LIST)) {
            return;
        }

        NBTTagList tagList = compound.getTagList("machineUpgrades", Constants.NBT.TAG_STRING);
        IntStream.range(0, tagList.tagCount())
                 .mapToObj(tagList::getStringTagAt)
                 .forEach(syncedUpgradeNames::add);
    }

    @Override
    public void writeCustomNBT(NBTTagCompound compound) {
        super.writeCustomNBT(compound);

        compound.setTag("items", this.inventory.writeNBT());
        // 结构未成型时也保存，避免临时拆除结构后丢失模式。
        compound.setTag("controllerModes", controllerModes.serialize());
        compound.setBoolean("geoModelEnabled", geoModelEnabled);

        if (this.owner != null) {
            compound.setString("owner", this.owner.toString());
        }

        if (this.parentMachine != null) {
            compound.setString("parentMachine", this.parentMachine.getRegistryName().toString());
        }
        if (this.prevMachine != null) {
            compound.setString("prevMachine", this.prevMachine.getRegistryName().toString());
        }
        if (this.controllerRotation != null) {
            compound.setByte("rotation", (byte) this.controllerRotation.getHorizontalIndex());
        }
        if (this.foundMachine != null) {
            compound.setString("machine", this.foundMachine.getRegistryName().toString());

            if (!foundDynamicPatterns.isEmpty()) {
                NBTTagList tagList = new NBTTagList();
                foundDynamicPatterns.values().forEach(pattern -> {
                    NBTTagCompound patternTag = new NBTTagCompound();
                    pattern.writeToNBT(patternTag);
                    tagList.appendTag(patternTag);
                });
                compound.setTag("dynamicPatterns", tagList);
            }
            if (!customData.isEmpty()) {
                compound.setTag("customData", customData);
            }
            if (!customModifiers.isEmpty()) {
                NBTTagList tagList = new NBTTagList();
                customModifiers.forEach((key, modifier) -> {
                    if (key != null && modifier != null) {
                        NBTTagCompound modifierTag = new NBTTagCompound();
                        modifierTag.setString("key", key);
                        modifierTag.setTag("modifier", modifier.serialize());
                        tagList.appendTag(modifierTag);
                    }
                });
                compound.setTag("customModifier", tagList);
            }
        }
        writeSyncedUpgradeNames(compound);
    }

    @Override
    public void writeNetNBT(NBTTagCompound compound) {
        super.writeNetNBT(compound);
        writeSyncedUpgradeNames(compound);
    }

    protected void writeSyncedUpgradeNames(NBTTagCompound compound) {
        if (syncedUpgradeNames.isEmpty()) {
            return;
        }

        NBTTagList tagList = new NBTTagList();
        syncedUpgradeNames.forEach(upgradeName -> tagList.appendTag(new NBTTagString(upgradeName)));
        compound.setTag("machineUpgrades", tagList);
    }

    protected void readMachineNBT(NBTTagCompound compound) {
        if (compound.hasKey("rotation")) {
            this.controllerRotation = EnumFacing.byHorizontalIndex(compound.getByte("rotation"));
        }

        if (!compound.hasKey("machine") || !isHorizontalFacing(this.controllerRotation)) {
            resetMachine(true);
            return;
        }

        ResourceLocation rl = NamespaceAliases.parse(compound.getString("machine"));
        DynamicMachine machine = MachineRegistry.getRegistry().getMachine(rl);
        if (machine == null) {
            ModularMachinery.log.info("Couldn't find machine named {} for controller at {}", rl, getPos());
            resetMachine(true);
            return;
        }
        this.foundMachine = machine;

        if (compound.hasKey("prevMachine")) {
            this.prevMachine = MachineRegistry.getRegistry().getMachine(NamespaceAliases.parse(compound.getString("prevMachine")));
        }

        TaggedPositionBlockArray pattern = BlockArrayCache.getBlockArrayCache(machine.getPattern(), this.controllerRotation);
        if (pattern == null) {
            ModularMachinery.log.info("{} has a empty pattern cache! Please report this to the mod author.", rl);
            resetMachine(true);
            return;
        }
        this.foundPattern = pattern;

        if (compound.hasKey("dynamicPatterns", Constants.NBT.TAG_LIST)) {
            NBTTagList dynPatterns = compound.getTagList("dynamicPatterns", Constants.NBT.TAG_COMPOUND);
            IntStream.range(0, dynPatterns.tagCount())
                     .mapToObj(dynPatterns::getCompoundTagAt)
                     .map(tag -> DynamicPattern.Status.readFromNBT(tag, foundMachine))
                     .filter(Objects::nonNull)
                     .forEach(patternStatus -> foundDynamicPatterns.put(patternStatus.getPatternName(), patternStatus));
            if (!foundDynamicPatterns.isEmpty()) {
                addDynamicPatternToBlockArray();
            }
        }

        DynamicMachine.ModifierReplacementMap replacements = machine.getModifiersAsMatchingReplacements();
        EnumFacing offset = EnumFacing.NORTH;
        while (offset != this.controllerRotation) {
            replacements = replacements.rotateYCCW();
            offset = offset.rotateYCCW();
        }
        this.foundReplacements = replacements;

        if (compound.hasKey("customData")) {
            this.customData = compound.getCompoundTag("customData");
        }
        this.customModifiers.clear();
        if (compound.hasKey("customModifier")) {
            NBTTagList tagList = compound.getTagList("customModifier", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < tagList.tagCount(); i++) {
                NBTTagCompound modifierTag = tagList.getCompoundTagAt(i);
                this.customModifiers.put(modifierTag.getString("key"), RecipeModifier.deserialize(modifierTag.getCompoundTag("modifier")));
            }
        }
    }

    @Nullable
    @Override
    public <T> T getCapability(@Nonnull Capability<T> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return (T) inventory;
        }
        return super.getCapability(capability, facing);
    }

    @Override
    public boolean shouldRefresh(@Nonnull World world, @Nonnull BlockPos pos, IBlockState oldState, IBlockState newSate) {
        return oldState.getBlock() != newSate.getBlock();
    }

    @Override
    public boolean hasCapability(@Nonnull Capability<?> capability, @Nullable EnumFacing facing) {
        return capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY || super.hasCapability(capability, facing);
    }

    @ZenMethod
    public int getTicksExisted() {
        return ticksExisted;
    }

    public WorkMode getWorkMode() {
        return workMode;
    }

    public void setWorkMode(final WorkMode workMode) {
        this.workMode = workMode;
    }

    public UUID getOwner() {
        return owner;
    }

    public void setOwner(final UUID owner) {
        this.owner = owner;
    }

    @Nonnull
    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return INFINITE_EXTENT_AABB;
    }

    @Override
    public double getMaxRenderDistanceSquared() {
        return 65536D;
    }

    @Override
    @Method(modid = "geckolib3")
    public void registerControllers(final AnimationData data) {
        data.addAnimationController(new AnimationController<>(this, "controller", 0, this::animationPredicate));
    }

    @Override
    @Method(modid = "geckolib3")
    public AnimationFactory getFactory() {
        return (AnimationFactory) (animationFactory == null ? animationFactory = new AnimationFactory(this) : animationFactory);
    }

    @Method(modid = "geckolib3")
    public PlayState animationPredicate(AnimationEvent<TileMultiblockMachineController> event) {
        if (!isStructureFormed()) {
            return PlayState.STOP;
        }

        ControllerModelAnimationEvent eventMM = new ControllerModelAnimationEvent(this, event);
        eventMM.postEvent();

        AnimationBuilder animationBuilder = new AnimationBuilder();
        for (final ControllerModelAnimationEvent.AnimationCT animation : eventMM.getAnimations()) {
            animationBuilder.addAnimation(animation.animationName(),
                animation.loop() ? ILoopType.EDefaultLoopTypes.LOOP : ILoopType.EDefaultLoopTypes.PLAY_ONCE);
        }
        event.getController().setAnimation(animationBuilder);

        return switch (eventMM.getPlayState()) {
            case 0:
                yield PlayState.CONTINUE;
            case 1:
            default:
                yield PlayState.STOP;
        };
    }

    public boolean isGeoModelEnabled() {
        return geoModelEnabled;
    }

    /** 服务端修改后复用控制器 NBT 同步，客户端据此刷新模型与结构方块显示。 */
    public void setGeoModelEnabled(boolean enabled) {
        if (geoModelEnabled == enabled) {
            return;
        }
        geoModelEnabled = enabled;
        markForUpdate();
    }

    @Method(modid = "geckolib3")
    public MachineControllerModel getCurrentModel() {
        return geoModelEnabled ? getConfiguredModel() : null;
    }

    /** 判断模型配置时不受显示开关影响，未成型的专用控制器和蓝图也可提供默认模型。 */
    @Method(modid = "geckolib3")
    public boolean hasGeoModel() {
        return getConfiguredModel() != null
            || DynamicMachineModelRegistry.INSTANCE.getMachineDefaultModel(getControllerModeMachine()) != null;
    }

    @Method(modid = "geckolib3")
    public MachineControllerModel getConfiguredModel() {
        String modelName = getCurrentModelName();
        if (modelName != null && !modelName.isEmpty()) {
            MachineControllerModel model = DynamicMachineModelRegistry.INSTANCE.getMachineModel(modelName);
            if (model != null) {
                return model;
            }
        }

        return DynamicMachineModelRegistry.INSTANCE.getMachineDefaultModel(foundMachine);
    }

    @Method(modid = "geckolib3")
    public String getCurrentModelName() {
        ControllerModelGetEvent event = new ControllerModelGetEvent(this);
        event.postEvent();
        return event.getModelName();
    }

    public enum StructureCheckMode {
        FULL, OPTIONAL
    }

    public enum WorkMode {
        ASYNC(TextFormatting.GREEN + "ASYNC" + TextFormatting.WHITE),
        SEMI_SYNC(TextFormatting.YELLOW + "SEMI-SYNC" + TextFormatting.WHITE),
        SYNC(TextFormatting.RED + "SYNC" + TextFormatting.WHITE);

        private final String displayName;

        WorkMode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public enum Type {
        MISSING_STRUCTURE,
        CHUNK_UNLOADED,
        NO_RECIPE,
        IDLE,
        CRAFTING;

        public String getUnlocalizedDescription() {
            return "gui.controller.status." + this.name().toLowerCase();
        }

    }
}
