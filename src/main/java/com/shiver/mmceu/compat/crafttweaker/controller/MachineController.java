package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.api.structure.*;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerDriver;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.compat.crafttweaker.callback.IBlockStatePredicate;
import com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade;
import com.shiver.mmceu.compat.crafttweaker.upgrade.SimpleDynamicMachineUpgrade;
import com.shiver.mmceu.compat.crafttweaker.value.*;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.block.IBlockStateMatcher;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import crafttweaker.api.player.IPlayer;
import crafttweaker.api.world.*;
import java.util.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineController")
public final class MachineController implements IMachineController {
    private final TileController tile;
    private final CraftTweakerDriver driver;
    private final List<MachineUpgrade> upgrades = new ArrayList<>();
    private final List<MachineUpgrade> installedView = Collections.unmodifiableList(upgrades);
    private final Map<String, SmartInterfaceData> smart = new LinkedHashMap<>();
    private final Map<String, RecipeModifier> modifiers = new LinkedHashMap<>(), permanent = new LinkedHashMap<>();
    private final Map<String, RecipeModifier> upgradeFactors = new LinkedHashMap<>();
    private final Map<String, Long> ids = new HashMap<>();
    private FactoryRecipeThread[] threads;
    private IData data = ScriptData.empty();
    private Map<String, RecipeModifier> attempt;
    private int extra;
    private String status = "";
    private UUID owner;
    private String ownerName;

    public MachineController(TileController tile, CraftTweakerDriver driver) {
        this.tile = tile;
        this.driver = driver;
    }

    public static MachineController of(TileController tile) {
        if (!(tile.driver() instanceof CraftTweakerDriver)) {
            throw new IllegalArgumentException("No script driver");
        }
        return ((CraftTweakerDriver) tile.driver()).controller();
    }

    @ZenMethod
    public static IMachineController getControllerAt(IWorld worldCT, IBlockPos posCT) {
        BlockPos pos = CraftTweakerMC.getBlockPos(posCT);
        return pos == null ? null : getControllerAt(worldCT, pos.getX(), pos.getY(), pos.getZ());
    }

    @ZenMethod
    public static IMachineController getControllerAt(IWorld worldCT, int x, int y, int z) {
        World world = CraftTweakerMC.getWorld(worldCT);
        BlockPos pos = new BlockPos(x, y, z);
        if (world == null || !world.isBlockLoaded(pos)) {
            return null;
        }
        TileEntity entity = world.getTileEntity(pos);
        return entity instanceof TileController && ((TileController) entity).driver() instanceof CraftTweakerDriver
                ? of((TileController) entity)
                : null;
    }

    @Override
    public TileController getController() {
        return tile;
    }

    @Override
    public IWorld getIWorld() {
        return CraftTweakerMC.getIWorld(tile.getWorld());
    }

    @Override
    public IBlockState getIBlockState() {
        net.minecraft.block.state.IBlockState state = tile.structure().loadedState(tile.getPos());
        return CraftTweakerMC.getBlockState(state == null ? Blocks.AIR.getDefaultState() : state);
    }

    @Override
    public IFacing getFacing() {
        return CraftTweakerMC.getIFacing(tile.facing());
    }

    @Override
    public IBlockPos getIPos() {
        return CraftTweakerMC.getIBlockPos(tile.getPos());
    }

    @Override
    public IBlockPos rotateWithControllerFacing(IBlockPos pos) {
        int turns = (tile.facing().getHorizontalIndex() + 2) & 3;
        return CraftTweakerMC.getIBlockPos(CraftTweakerMC.getBlockPos(pos).rotate(Rotation.values()[turns]));
    }

    @Override
    public int getTicksExisted() {
        return (int) tile.currentTick();
    }

    @Override
    public String getFormedMachineName() {
        return tile.structure().structureState() == StructureState.FORMED
                ? tile.machineId().toString()
                : null;
    }

    public boolean hasThreadFactors(int index) {
        return threads != null
                && index >= 0
                && index < threads.length
                && threads[index] != null
                && index < tile.slots().size()
                && threads[index].slot() == tile.slots().get(index)
                && threads[index].hasFactors();
    }

    public FactoryRecipeThread thread(int index) {
        if (threads == null) {
            threads = new FactoryRecipeThread[tile.slots().size()];
        } else if (threads.length != tile.slots().size()) {
            threads = Arrays.copyOf(threads, tile.slots().size());
        }
        Slot slot = tile.slots().get(index);
        if (threads[index] == null || threads[index].slot() != slot) {
            String coreName = slot.threadName().isEmpty() ? null : slot.threadName();
            threads[index] = new FactoryRecipeThread(slot, coreName);
        }
        return threads[index];
    }

    @Override
    public RecipeThread[] getRecipeThreadList() {
        if (tile.slots().isEmpty()) {
            return new RecipeThread[0];
        }
        for (int i = 0; i < tile.slots().size(); i++) {
            thread(i);
        }
        return threads.clone();
    }

    private RecipeThread starting;

    public void duringStart(RecipeThread thread, Runnable callbacks) {
        RecipeThread previous = starting;
        starting = thread;
        try {
            callbacks.run();
        } finally {
            starting = previous;
        }
    }

    @Override
    public ActiveMachineRecipe getActiveRecipe() {
        if (starting != null) {
            return starting.getActiveRecipe();
        }
        int first = tile.nextActiveSlot(0);
        if (first >= 0) {
            return thread(first).getActiveRecipe();
        }
        return null;
    }

    @Override
    public ActiveMachineRecipe[] getActiveRecipeList() {
        List<ActiveMachineRecipe> active = new ArrayList<>();
        for (int i = tile.nextActiveSlot(0); i >= 0; i = tile.nextActiveSlot(i + 1)) {
            active.add(thread(i).getActiveRecipe());
        }
        return active.toArray(new ActiveMachineRecipe[0]);
    }

    @Override
    public boolean isWorking() {
        return getActiveRecipe() != null;
    }

    @Override
    public int getExtraThreadCount() {
        return extra;
    }

    @Override
    public void setExtraThreadCount(int value) {
        int clamped = Math.max(0, value);
        if (extra == clamped && tile.extraExecutionSlots() == clamped) {
            return;
        }
        extra = clamped;
        tile.setExtraThreadCount(extra);
        if (threads != null && threads.length > tile.slots().size()) {
            threads = Arrays.copyOf(threads, tile.slots().size());
        }
        tile.markDirty();
    }

    @Override
    public IData getCustomData() {
        return data;
    }

    @Override
    public void setCustomData(IData value) {
        data = ScriptData.read(ScriptData.write(value));
        tile.markDirty();
    }

    @Override
    public void overrideStatusInfo(String info) {
        status = info;
    }

    public String status() {
        return status;
    }

    public void write(NBTTagCompound tag) {
        tag.setTag("ScriptData", ScriptData.write(data));
        tag.setInteger("ExtraThreads", extra);
        NBTTagCompound keys = new NBTTagCompound();
        ids.forEach(keys::setLong);
        tag.setTag("ScriptKeys", keys);
        tag.setBoolean("SeparateStructureModifiers", true);
        tag.setTag("ScriptModifiers", RecipeModifier.write(modifiers));
        tag.setTag("PermanentModifiers", RecipeModifier.write(permanent));
        tag.setTag("UpgradeModifiers", RecipeModifier.write(upgradeFactors));
        NBTTagList installed = new NBTTagList();
        for (MachineUpgrade upgrade : upgrades) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("Name", upgrade.getType().getName());
            entry.setInteger("Count", upgrade.getStackSize());
            entry.setTag("Data", upgrade.writeNBT());
            if (upgrade instanceof SimpleDynamicMachineUpgrade dynamic) {
                dynamic.saveLocation(entry);
            }
            installed.appendTag(entry);
        }
        tag.setTag("InstalledUpgrades", installed);
        if (threads != null) {
            NBTTagList states = new NBTTagList();
            for (int i = 0; i < threads.length; i++) {
                if (!hasThreadFactors(i)) {
                    continue;
                }
                NBTTagCompound state = new NBTTagCompound();
                state.setInteger("Index", i);
                threads[i].write(state);
                states.appendTag(state);
            }
            tag.setTag("ScriptThreads", states);
        }
        if (owner != null) {
            tag.setUniqueId("Owner", owner);
            tag.setString("OwnerName", ownerName);
        }
    }

    public void read(NBTTagCompound tag) {
        data = ScriptData.read(tag.getCompoundTag("ScriptData"));
        extra = Math.max(0, tag.getInteger("ExtraThreads"));
        tile.setExtraThreadCount(extra);
        threads = null;
        NBTTagCompound keys = tag.getCompoundTag("ScriptKeys");
        ids.clear();
        for (String key : keys.getKeySet()) {
            ids.put(key, keys.getLong(key));
        }
        RecipeModifier.read(tag.getCompoundTag("ScriptModifiers"), modifiers);
        if (!tag.getBoolean("SeparateStructureModifiers")) {
            for (String key : new ArrayList<>(modifiers.keySet())) {
                if (key.matches("mmceu:structure/[0-9]+")) {
                    removeModifier(key);
                }
            }
        }
        RecipeModifier.read(tag.getCompoundTag("PermanentModifiers"), permanent);
        RecipeModifier.read(tag.getCompoundTag("UpgradeModifiers"), upgradeFactors);
        upgrades.clear();
        NBTTagList installed = tag.getTagList("InstalledUpgrades", 10);
        for (int i = 0; i < installed.tagCount(); i++) {
            NBTTagCompound entry = installed.getCompoundTagAt(i);
            MachineUpgrade definition = driver.upgrade(entry.getString("Name"));
            if (definition == null || !definition.getType().accepts(tile.machineId())) {
                continue;
            }
            MachineUpgrade upgrade = definition.copy(ItemStack.EMPTY);
            upgrade.incrementStackSize(
                    Math.max(1, Math.min(entry.getInteger("Count"), definition.getType().maxStack)) - 1);
            upgrade.readNBT(entry.getCompoundTag("Data"));
            if (upgrade instanceof SimpleDynamicMachineUpgrade dynamic) {
                dynamic.restoreLocation(entry);
            }
            upgrades.add(upgrade);
        }
        modifiers.forEach((key, value) -> put(modifiers, key, value, ModifierLedger.Layer.SCRIPT));
        permanent.forEach((key, value) -> put(permanent, key, value, ModifierLedger.Layer.SCRIPT));
        rebuildUpgrades();
        NBTTagList states = tag.getTagList("ScriptThreads", 10);
        for (int i = 0; i < states.tagCount(); i++) {
            NBTTagCompound state = states.getCompoundTagAt(i);
            if (state.getCompoundTag("Permanent").isEmpty()
                    && state.getCompoundTag("Temporary").isEmpty()) continue;
            if (!state.hasKey("Index", 3)) continue;
            int index = state.getInteger("Index");
            if (tile.ensureExecutionSlot(index)) thread(index).read(state);
        }
        if (tag.hasUniqueId("Owner")) {
            owner(tag.getUniqueId("Owner"), tag.getString("OwnerName"));
        }
    }

    public void beginCheck(Map<String, RecipeModifier> scoped) {
        attempt = scoped;
    }

    public void endCheck() {
        attempt = null;
    }

    @Override
    public void addModifier(String key, RecipeModifier modifier) {
        if (attempt != null) {
            attempt.put(key, modifier);
            return;
        }
        put(modifiers, key, modifier, ModifierLedger.Layer.SCRIPT);
    }

    @Override
    public void removeModifier(String key) {
        if (attempt != null) {
            attempt.remove(key);
            return;
        }
        put(modifiers, key, null, ModifierLedger.Layer.SCRIPT);
    }

    @Override
    public void addPermanentModifier(String key, RecipeModifier modifier) {
        put(permanent, key, modifier, ModifierLedger.Layer.SCRIPT);
    }

    @Override
    public void removePermanentModifier(String key) {
        put(permanent, key, null, ModifierLedger.Layer.SCRIPT);
    }

    @Override
    public boolean hasModifier(String key) {
        if (key != null
                && key.startsWith("mmceu:structure/")
                && tile.structure() != null
                && tile.structure().structureState() == StructureState.FORMED) {
            try {
                int index = Integer.parseInt(key.substring("mmceu:structure/".length()));
                if (index >= 0
                        && index
                                < tile.modifiers()
                                        .sources(ModifierLedger.Layer.STRUCTURE)
                                        .size()) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return modifiers.containsKey(key)
                || permanent.containsKey(key)
                || upgradeFactors.containsKey(key)
                || attempt != null && attempt.containsKey(key);
    }

    private void put(
            Map<String, RecipeModifier> target, String key, RecipeModifier modifier, ModifierLedger.Layer layer) {
        long id = ids.computeIfAbsent((target == permanent ? "p:" : "s:") + key, k -> (long) ids.size() + 1);
        ModifierLedger.Factor factor = modifier == null ? null : modifier.factor(driver.resources());
        if (modifier == null) {
            target.remove(key);
        } else {
            target.put(key, modifier);
        }
        tile.modifiers().set(layer, id, factor);
    }

    public List<MachineUpgrade> installed() {
        return installedView;
    }

    public void install(MachineUpgrade upgrade) {
        if (!upgrade.getType().accepts(tile.machineId())) {
            throw new IllegalArgumentException("Incompatible machine");
        }
        upgrades.add(upgrade);
        rebuildUpgrades();
    }

    public void uninstall(MachineUpgrade upgrade) {
        if (upgrades.remove(upgrade)) {
            rebuildUpgrades();
        }
    }

    public void syncBusUpgrades(List<MachineUpgrade> busUpgrades) {
        for (MachineUpgrade next : busUpgrades) {
            for (MachineUpgrade previous : upgrades) {
                if (!previous.getType().getName().equals(next.getType().getName())) {
                    continue;
                }
                if (next instanceof SimpleDynamicMachineUpgrade dynamic) {
                    if (!(previous instanceof SimpleDynamicMachineUpgrade old) || !dynamic.sameSlot(old)) {
                        continue;
                    }
                } else if (previous instanceof SimpleDynamicMachineUpgrade) {
                    continue;
                }
                next.readNBT(previous.writeNBT());
                break;
            }
        }
        int common = Math.min(upgrades.size(), busUpgrades.size());
        for (int i = 0; i < common; i++) {
            upgrades.set(i, busUpgrades.get(i));
        }
        while (upgrades.size() > common) {
            upgrades.remove(upgrades.size() - 1);
        }
        for (int i = common; i < busUpgrades.size(); i++) {
            upgrades.add(busUpgrades.get(i));
        }
        rebuildUpgrades();
    }

    private void rebuildUpgrades() {
        Map<String, RecipeModifier> factors = new LinkedHashMap<>();
        for (MachineUpgrade upgrade : upgrades) {
            upgrade.collectStaticModifiers(factors);
        }
        for (String key : new ArrayList<>(upgradeFactors.keySet())) {
            if (!factors.containsKey(key)) {
                put(upgradeFactors, key, null, ModifierLedger.Layer.UPGRADE);
            }
        }
        factors.forEach((key, value) -> put(upgradeFactors, key, value, ModifierLedger.Layer.UPGRADE));
        driver.refresh();
    }

    public void rebindUpgrades() {
        if (upgrades.isEmpty()) {
            return;
        }
        List<MachineUpgrade> old = new ArrayList<>(upgrades);
        upgrades.clear();
        for (MachineUpgrade installed : old) {
            MachineUpgrade definition = driver.upgrade(installed.getType().getName());
            if (definition == null || !definition.getType().accepts(tile.machineId())) {
                continue;
            }
            MachineUpgrade next = definition.copy(ItemStack.EMPTY);
            next.incrementStackSize(Math.min(installed.getStackSize(), definition.getType().maxStack) - 1);
            next.readNBT(installed.writeNBT());
            if (installed instanceof SimpleDynamicMachineUpgrade oldDynamic
                    && next instanceof SimpleDynamicMachineUpgrade newDynamic) {
                NBTTagCompound location = new NBTTagCompound();
                oldDynamic.saveLocation(location);
                newDynamic.restoreLocation(location);
            }
            upgrades.add(next);
        }
        rebuildUpgrades();
    }

    public void reset() {
        if (threads != null) {
            for (RecipeThread thread : threads) {
                if (thread != null) {
                    thread.reset();
                }
            }
        }
        upgrades.clear();
        for (String key : new ArrayList<>(modifiers.keySet())) {
            removeModifier(key);
        }
        for (String key : new ArrayList<>(permanent.keySet())) {
            removePermanentModifier(key);
        }
        rebuildUpgrades();
    }

    @Override
    public MachineUpgrade[] getMachineUpgrade(String name) {
        return upgrades.stream().filter(u -> u.getType().getName().equals(name)).toArray(MachineUpgrade[]::new);
    }

    @Override
    public boolean hasMachineUpgrade(String name) {
        for (int i = 0; i < upgrades.size(); i++) {
            if (upgrades.get(i).getType().getName().equals(name)) return true;
        }
        return false;
    }

    @Override
    public int getControllerMode(String name) {
        return tile.modes().get(name);
    }

    @Override
    public boolean setControllerMode(String name, int value) {
        if (tile.getWorld() == null
                || tile.getWorld().isRemote
                || tile.structure() == null
                || tile.structure().definition == null
                || tile.structure().structureState() != com.shiver.mmceu.api.structure.StructureState.FORMED)
            return false;
        boolean changed = tile.modes().select(name, value);
        if (changed && tile.getWorld() != null && !tile.getWorld().isRemote) {
            var state = tile.getWorld().getBlockState(tile.getPos());
            tile.getWorld().notifyBlockUpdate(tile.getPos(), state, state, 2);
        }
        return changed;
    }

    public void update(SmartInterfaceData value) {
        smart.put(value.getType(), value);
        driver.smartInterfaceChanged(value);
    }

    @Override
    public SmartInterfaceData getSmartInterfaceData(String type) {
        return smart.get(type);
    }

    @Override
    public SmartInterfaceData[] getSmartInterfaceDataList() {
        return smart.values().toArray(new SmartInterfaceData[0]);
    }

    @Override
    public String[] getFoundModifierReplacements() {
        return tile.structure() == null
                ? new String[0]
                : tile.structure().foundModifiers().toArray(new String[0]);
    }

    @Override
    public boolean hasModifierReplacement(String name) {
        return tile.structure() != null && tile.structure().foundModifiers().contains(name);
    }

    @Override
    public IDynamicPatternInfo getDynamicPattern(String name) {
        CompiledStructure structure = tile.structure().compiledStructure();
        if (getFormedMachineName() != null) {
            for (int i = 0; i < structure.dynamicPatternCount(); i++) {
                if (structure.dynamicPattern(i).name.equals(name)) {
                    return new PatternView(tile.structure(), i);
                }
            }
        }
        return null;
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(IItemStack stack) {
        ItemStack template = CraftTweakerMC.getItemStack(stack);
        return PatternView.find(
                tile.structure(),
                state -> Item.getItemFromBlock(state.getBlock()) == template.getItem()
                        && (template.getMetadata() == 32767
                                || template.getMetadata() == state.getBlock().getMetaFromState(state)));
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(IBlockStateMatcher matcher) {
        return PatternView.find(tile.structure(), state -> matcher.matches(CraftTweakerMC.getBlockState(state)));
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(String name) {
        return PatternView.find(
                tile.structure(),
                state -> name.equals(String.valueOf(state.getBlock().getRegistryName())));
    }

    @Override
    public IBlockPos[] getBlockPosInPattern(IBlockStatePredicate predicate) {
        return PatternView.find(tile.structure(), state -> predicate.test(CraftTweakerMC.getBlockState(state)));
    }

    @Override
    public int getBlocksInPattern(IItemStack stack) {
        return getBlockPosInPattern(stack).length;
    }

    @Override
    public int getBlocksInPattern(IBlockStateMatcher matcher) {
        return getBlockPosInPattern(matcher).length;
    }

    @Override
    public int getBlocksInPattern(String name) {
        return getBlockPosInPattern(name).length;
    }

    @Override
    public int getBlocksInPattern(IBlockStatePredicate predicate) {
        return getBlockPosInPattern(predicate).length;
    }

    public void owner(UUID id, String name) {
        owner = id;
        ownerName = name;
    }

    @Override
    public String getOwnerName() {
        return ownerName;
    }

    @Override
    public String getOwnerUUIDString() {
        return owner == null ? null : owner.toString();
    }

    @Override
    public IPlayer getOwnerIPlayer() {
        EntityPlayer player = owner == null || tile.getWorld() == null
                ? null
                : tile.getWorld().getPlayerEntityByUUID(owner);
        return player == null ? null : CraftTweakerMC.getIPlayer(player);
    }
}
