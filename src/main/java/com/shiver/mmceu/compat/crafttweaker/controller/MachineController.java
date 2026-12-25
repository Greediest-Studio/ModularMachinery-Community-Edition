package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.api.structure.*;
import com.shiver.mmceu.compat.crafttweaker.callback.IBlockStatePredicate;
import com.shiver.mmceu.compat.crafttweaker.value.*;
import com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerDriver;
import net.minecraft.nbt.NBTTagList;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.structure.CompiledStructure;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.block.IBlockStateMatcher;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import crafttweaker.api.player.IPlayer;
import crafttweaker.api.world.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

import java.util.*;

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
    private RecipeThread[] threads;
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
        if (!(tile.driver() instanceof CraftTweakerDriver)) throw new IllegalArgumentException("No script driver");
        return ((CraftTweakerDriver) tile.driver()).controller();
    }

    @ZenMethod public static IMachineController getControllerAt(IWorld worldCT, IBlockPos posCT) {
        BlockPos pos = CraftTweakerMC.getBlockPos(posCT);
        return pos == null ? null : getControllerAt(worldCT, pos.getX(), pos.getY(), pos.getZ());
    }
    @ZenMethod public static IMachineController getControllerAt(IWorld worldCT, int x, int y, int z) {
        World world = CraftTweakerMC.getWorld(worldCT);
        BlockPos pos = new BlockPos(x, y, z);
        if (world == null || !world.isBlockLoaded(pos)) return null;
        TileEntity entity = world.getTileEntity(pos);
        return entity instanceof TileController && ((TileController) entity).driver() instanceof CraftTweakerDriver
                ? of((TileController) entity) : null;
    }

    @Override public TileController getController() { return tile; }
    @Override public IWorld getIWorld() { return CraftTweakerMC.getIWorld(tile.getWorld()); }
    @Override public IBlockState getIBlockState() {
        net.minecraft.block.state.IBlockState state = tile.structure().loadedState(tile.getPos());
        return CraftTweakerMC.getBlockState(state == null ? Blocks.AIR.getDefaultState() : state);
    }
    @Override public IFacing getFacing() { return CraftTweakerMC.getIFacing(tile.facing()); }
    @Override public IBlockPos getIPos() { return CraftTweakerMC.getIBlockPos(tile.getPos()); }
    @Override public IBlockPos rotateWithControllerFacing(IBlockPos pos) {
        int turns = (tile.facing().getHorizontalIndex() + 2) & 3;
        return CraftTweakerMC.getIBlockPos(CraftTweakerMC.getBlockPos(pos).rotate(Rotation.values()[turns]));
    }
    @Override public int getTicksExisted() { return (int) tile.currentTick(); }
    @Override public String getFormedMachineName() {
        return tile.structure().structureState() == StructureState.FORMED ? tile.machineId().toString() : null;
    }
    public RecipeThread thread(int index) {
        if (threads == null || threads.length != tile.slots().size()) threads = new RecipeThread[tile.slots().size()];
        Slot slot = tile.slots().get(index);
        if (threads[index] == null || threads[index].slot() != slot) {
            String coreName = slot.threadName().isEmpty() ? null : slot.threadName();
            threads[index] = threads.length == 1 && coreName == null
                    ? new MachineRecipeThread(slot) : new FactoryRecipeThread(slot, coreName);
        }
        return threads[index];
    }
    @Override public RecipeThread[] getRecipeThreadList() {
        for (int i = 0; i < tile.slots().size(); i++) thread(i);
        return threads.clone();
    }
    @Override public ActiveMachineRecipe getActiveRecipe() {
        for (Slot slot : tile.slots()) if (slot.active()) return thread(slot.slotIndex()).getActiveRecipe();
        return null;
    }
    @Override public ActiveMachineRecipe[] getActiveRecipeList() {
        return Arrays.stream(getRecipeThreadList()).map(RecipeThread::getActiveRecipe)
                .filter(Objects::nonNull).toArray(ActiveMachineRecipe[]::new);
    }
    @Override public boolean isWorking() { return getActiveRecipe() != null; }
    @Override public int getExtraThreadCount() { return extra; }
    @Override public void setExtraThreadCount(int value) {
        int clamped = Math.max(0, value);
        if (extra == clamped && tile.slots().size() == tile.baseExecutionSlots() + clamped) return;
        extra = clamped;
        tile.setExtraThreadCount(extra);
        threads = null;
        tile.markDirty();
    }
    @Override public IData getCustomData() { return data; }
    @Override public void setCustomData(IData value) { data = ScriptData.read(ScriptData.write(value)); tile.markDirty(); }
    @Override public void overrideStatusInfo(String info) { status = info; }
    public String status() { return status; }

    public void write(NBTTagCompound tag) {
        tag.setTag("ScriptData", ScriptData.write(data));
        tag.setInteger("ExtraThreads", extra);
        NBTTagCompound keys = new NBTTagCompound();
        ids.forEach(keys::setLong);
        tag.setTag("ScriptKeys", keys);
        tag.setTag("ScriptModifiers", RecipeModifier.write(modifiers));
        tag.setTag("PermanentModifiers", RecipeModifier.write(permanent));
        tag.setTag("UpgradeModifiers", RecipeModifier.write(upgradeFactors));
        NBTTagList installed = new NBTTagList();
        for (MachineUpgrade upgrade : upgrades) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("Name", upgrade.getType().getName());
            entry.setInteger("Count", upgrade.getStackSize());
            entry.setTag("Data", upgrade.writeNBT());
            installed.appendTag(entry);
        }
        tag.setTag("InstalledUpgrades", installed);
        if (threads != null) {
            NBTTagList states = new NBTTagList();
            for (RecipeThread thread : threads) {
                NBTTagCompound state = new NBTTagCompound();
                if (thread != null) thread.write(state);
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
        for (String key : keys.getKeySet()) ids.put(key, keys.getLong(key));
        RecipeModifier.read(tag.getCompoundTag("ScriptModifiers"), modifiers);
        RecipeModifier.read(tag.getCompoundTag("PermanentModifiers"), permanent);
        RecipeModifier.read(tag.getCompoundTag("UpgradeModifiers"), upgradeFactors);
        upgrades.clear();
        NBTTagList installed = tag.getTagList("InstalledUpgrades", 10);
        for (int i = 0; i < installed.tagCount(); i++) {
            NBTTagCompound entry = installed.getCompoundTagAt(i);
            MachineUpgrade definition = driver.upgrade(entry.getString("Name"));
            if (definition == null || !definition.getType().accepts(tile.machineId())) continue;
            MachineUpgrade upgrade = definition.copy(ItemStack.EMPTY);
            upgrade.incrementStackSize(Math.min(entry.getInteger("Count"), definition.getType().maxStack) - 1);
            upgrade.readNBT(entry.getCompoundTag("Data"));
            upgrades.add(upgrade);
        }
        rebuildUpgrades();
        NBTTagList states = tag.getTagList("ScriptThreads", 10);
        for (int i = 0; i < tile.slots().size(); i++) thread(i).read(states.getCompoundTagAt(i));
        if (tag.hasUniqueId("Owner")) owner(tag.getUniqueId("Owner"), tag.getString("OwnerName"));
    }

    public void beginCheck(Map<String, RecipeModifier> scoped) { attempt = scoped; }
    public void endCheck() { attempt = null; }
    @Override public void addModifier(String key, RecipeModifier modifier) {
        if (attempt != null) { attempt.put(key, modifier); return; }
        put(modifiers, key, modifier, ModifierLedger.Layer.SCRIPT);
    }
    @Override public void removeModifier(String key) {
        if (attempt != null) { attempt.remove(key); return; }
        put(modifiers, key, null, ModifierLedger.Layer.SCRIPT);
    }
    @Override public void addPermanentModifier(String key, RecipeModifier modifier) {
        put(permanent, key, modifier, ModifierLedger.Layer.SCRIPT);
    }
    @Override public void removePermanentModifier(String key) { put(permanent, key, null, ModifierLedger.Layer.SCRIPT); }
    @Override public boolean hasModifier(String key) {
        return modifiers.containsKey(key) || permanent.containsKey(key) || upgradeFactors.containsKey(key)
                || attempt != null && attempt.containsKey(key);
    }
    private void put(Map<String, RecipeModifier> target, String key, RecipeModifier modifier, ModifierLedger.Layer layer) {
        long id = ids.computeIfAbsent((target == permanent ? "p:" : "s:") + key, k -> (long) ids.size() + 1);
        RecipeModifier previous = target.get(key);
        tile.modifiers().set(layer, id, modifier == null || !modifier.multiplier() ? null : modifier.factor(driver.resources()));
        if (modifier == null) target.remove(key);
        else target.put(key, modifier);
        if (previous != null && !previous.multiplier() || modifier != null && !modifier.multiplier()) driver.refresh();
    }

    public void collectAdjustments(Map<String, RecipeModifier> target) {
        upgradeFactors.forEach((key, value) -> { if (!value.multiplier()) target.put(key, value); });
        permanent.forEach((key, value) -> { if (!value.multiplier()) target.put(key, value); });
        modifiers.forEach((key, value) -> { if (!value.multiplier()) target.put(key, value); });
    }

    public List<MachineUpgrade> installed() { return installedView; }
    public void install(MachineUpgrade upgrade) {
        if (!upgrade.getType().accepts(tile.machineId())) throw new IllegalArgumentException("Incompatible machine");
        upgrades.add(upgrade);
        rebuildUpgrades();
    }
    public void uninstall(MachineUpgrade upgrade) {
        if (upgrades.remove(upgrade)) rebuildUpgrades();
    }
    public void syncBusUpgrades(List<MachineUpgrade> busUpgrades) {
        upgrades.clear();
        upgrades.addAll(busUpgrades);
        rebuildUpgrades();
    }
    private void rebuildUpgrades() {
        for (String key : new ArrayList<>(upgradeFactors.keySet())) put(upgradeFactors, key, null, ModifierLedger.Layer.UPGRADE);
        Map<String, RecipeModifier> factors = new LinkedHashMap<>();
        for (MachineUpgrade upgrade : upgrades) upgrade.collectStaticModifiers(factors);
        factors.forEach((key, value) -> put(upgradeFactors, key, value, ModifierLedger.Layer.UPGRADE));
        driver.refresh();
    }
    public void rebindUpgrades() {
        if (upgrades.isEmpty()) return;
        List<MachineUpgrade> old = new ArrayList<>(upgrades);
        upgrades.clear();
        for (MachineUpgrade installed : old) {
            MachineUpgrade definition = driver.upgrade(installed.getType().getName());
            if (definition == null || !definition.getType().accepts(tile.machineId())) continue;
            MachineUpgrade next = definition.copy(ItemStack.EMPTY);
            next.incrementStackSize(Math.min(installed.getStackSize(), definition.getType().maxStack) - 1);
            next.readNBT(installed.writeNBT());
            upgrades.add(next);
        }
        rebuildUpgrades();
    }

    public void reset() {
        if (threads != null) for (RecipeThread thread : threads) if (thread != null) thread.reset();
        upgrades.clear();
        for (String key : new ArrayList<>(modifiers.keySet())) removeModifier(key);
        for (String key : new ArrayList<>(permanent.keySet())) removePermanentModifier(key);
        rebuildUpgrades();
    }
    @Override public MachineUpgrade[] getMachineUpgrade(String name) {
        return upgrades.stream().filter(u -> u.getType().getName().equals(name)).toArray(MachineUpgrade[]::new);
    }
    @Override public boolean hasMachineUpgrade(String name) { return getMachineUpgrade(name).length > 0; }
    @Override public int getControllerMode(String name) {
        List<String> modes = tile.structure().definition.meta.modes;
        if (modes.contains(name)) return tile.mode();
        if (tile.mode() >= modes.size()) return -1;
        String selected = modes.get(tile.mode());
        return selected.startsWith(name + "=") ? Integer.parseInt(selected.substring(name.length() + 1)) : -1;
    }
    @Override public boolean setControllerMode(String name, int value) {
        List<String> modes = tile.structure().definition.meta.modes;
        int index = modes.contains(name) ? value : modes.indexOf(name + "=" + value);
        return index >= 0 && index < modes.size() && tile.selectMode(index);
    }
    public void update(SmartInterfaceData value) {
        smart.put(value.getType(), value);
        driver.smartInterfaceChanged(value);
    }
    @Override public SmartInterfaceData getSmartInterfaceData(String type) { return smart.get(type); }
    @Override public SmartInterfaceData[] getSmartInterfaceDataList() { return smart.values().toArray(new SmartInterfaceData[0]); }
    @Override public String[] getFoundModifierReplacements() {
        List<String> names = new ArrayList<>();
        if (getFormedMachineName() != null) {
            com.shiver.mmceu.structure.FunctionalSlotTable table = tile.structure().compiledStructure().functionalSlots;
            for (int i = 0; i < table.size(); i++) {
                FunctionalSlot slot = table.get(i);
                if (slot.kind == FunctionalSlotKind.MODIFIER && slot.selectorTag != null) names.add(slot.selectorTag);
            }
        }
        return names.toArray(new String[0]);
    }
    @Override public boolean hasModifierReplacement(String name) { return Arrays.asList(getFoundModifierReplacements()).contains(name); }
    @Override public IDynamicPatternInfo getDynamicPattern(String name) {
        CompiledStructure structure = tile.structure().compiledStructure();
        if (getFormedMachineName() != null) for (int i = 0; i < structure.dynamicPatternCount(); i++)
            if (structure.dynamicPattern(i).name.equals(name)) return new PatternView(tile.structure(), i);
        return null;
    }
    @Override public IBlockPos[] getBlockPosInPattern(IItemStack stack) {
        ItemStack template = CraftTweakerMC.getItemStack(stack);
        return PatternView.find(tile.structure(), state -> Item.getItemFromBlock(state.getBlock()) == template.getItem()
                && (template.getMetadata() == 32767 || template.getMetadata() == state.getBlock().getMetaFromState(state)));
    }
    @Override public IBlockPos[] getBlockPosInPattern(IBlockStateMatcher matcher) {
        return PatternView.find(tile.structure(), state -> matcher.matches(CraftTweakerMC.getBlockState(state)));
    }
    @Override public IBlockPos[] getBlockPosInPattern(String name) {
        return PatternView.find(tile.structure(), state -> name.equals(String.valueOf(state.getBlock().getRegistryName())));
    }
    @Override public IBlockPos[] getBlockPosInPattern(IBlockStatePredicate predicate) {
        return PatternView.find(tile.structure(), state -> predicate.test(CraftTweakerMC.getBlockState(state)));
    }
    @Override public int getBlocksInPattern(IItemStack stack) { return getBlockPosInPattern(stack).length; }
    @Override public int getBlocksInPattern(IBlockStateMatcher matcher) { return getBlockPosInPattern(matcher).length; }
    @Override public int getBlocksInPattern(String name) { return getBlockPosInPattern(name).length; }
    @Override public int getBlocksInPattern(IBlockStatePredicate predicate) { return getBlockPosInPattern(predicate).length; }
    public void owner(UUID id, String name) { owner = id; ownerName = name; }
    @Override public String getOwnerName() { return ownerName; }
    @Override public String getOwnerUUIDString() { return owner == null ? null : owner.toString(); }
    @Override public IPlayer getOwnerIPlayer() {
        EntityPlayer player = owner == null || tile.getWorld() == null ? null : tile.getWorld().getPlayerEntityByUUID(owner);
        return player == null ? null : CraftTweakerMC.getIPlayer(player);
    }
}
