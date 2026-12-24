package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.compat.crafttweaker.callback.IBlockStatePredicate;
import com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.compat.crafttweaker.value.SmartInterfaceData;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.block.IBlockStateMatcher;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.player.IPlayer;
import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IFacing;
import crafttweaker.api.world.IWorld;
import javax.annotation.Nullable;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.IMachineController")
public interface IMachineController {

    @ZenGetter("world")
    IWorld getIWorld();

    @ZenGetter("blockState")
    IBlockState getIBlockState();

    @ZenGetter("facing")
    IFacing getFacing();

    @ZenGetter("pos")
    IBlockPos getIPos();

    @ZenMethod
    IBlockPos rotateWithControllerFacing(final IBlockPos pos);

    @ZenGetter("ticksExisted")
    int getTicksExisted();

    @Nullable
    @Deprecated
    @ZenGetter("activeRecipe")
    ActiveMachineRecipe getActiveRecipe();

    @ZenGetter("activeRecipeList")
    ActiveMachineRecipe[] getActiveRecipeList();

    @ZenGetter("recipeThreadList")
    RecipeThread[] getRecipeThreadList();

    @ZenGetter("extraThreadCount")
    int getExtraThreadCount();

    @ZenSetter("extraThreadCount")
    void setExtraThreadCount(int extraThreadCount);

    @ZenGetter("isWorking")
    boolean isWorking();

    @Nullable
    @ZenGetter("formedMachineName")
    String getFormedMachineName();

    @ZenGetter("customData")
    IData getCustomData();

    @ZenSetter("customData")
    void setCustomData(IData data);

    @ZenMethod
    void addModifier(String key, RecipeModifier modifier);

    @ZenMethod
    void removeModifier(String key);

    @ZenMethod
    void addPermanentModifier(String key, RecipeModifier modifier);

    @ZenMethod
    void removePermanentModifier(String key);

    @ZenMethod
    boolean hasModifier(String key);

    @Deprecated
    @ZenSetter("statusMessage")
    void overrideStatusInfo(String newInfo);

    @Nullable
    @ZenMethod
    SmartInterfaceData getSmartInterfaceData(String type);

    @ZenMethod
    int getControllerMode(String name);

    @ZenMethod
    boolean setControllerMode(String name, int value);

    @ZenGetter("smartInterfaceDataList")
    SmartInterfaceData[] getSmartInterfaceDataList();

    @ZenGetter("foundModifiers")
    String[] getFoundModifierReplacements();

    @ZenMethod
    boolean hasModifierReplacement(String modifierName);

    @ZenMethod
    boolean hasMachineUpgrade(String upgradeName);

    @ZenMethod
    MachineUpgrade[] getMachineUpgrade(String upgradeName);

    @Nullable
    @ZenMethod
    IDynamicPatternInfo getDynamicPattern(String patternName);

    @ZenMethod
    int getBlocksInPattern(final IItemStack blockStack);

    @ZenMethod
    int getBlocksInPattern(final IBlockStateMatcher blockStateMatcher);

    @ZenMethod
    int getBlocksInPattern(final String blockName);

    @ZenMethod
    int getBlocksInPattern(final IBlockStatePredicate predicate);

    @ZenMethod
    IBlockPos[] getBlockPosInPattern(final IItemStack blockStack);

    @ZenMethod
    IBlockPos[] getBlockPosInPattern(final IBlockStateMatcher blockStateMatcher);

    @ZenMethod
    IBlockPos[] getBlockPosInPattern(final String blockName);

    @ZenMethod
    IBlockPos[] getBlockPosInPattern(final IBlockStatePredicate predicate);

    @Nullable
    @ZenGetter("ownerPlayer")
    IPlayer getOwnerIPlayer();

    @Nullable
    @ZenGetter("ownerName")
    String getOwnerName();

    @Nullable
    @ZenGetter("ownerUUID")
    String getOwnerUUIDString();

    com.shiver.mmceu.machine.TileController getController();
}
