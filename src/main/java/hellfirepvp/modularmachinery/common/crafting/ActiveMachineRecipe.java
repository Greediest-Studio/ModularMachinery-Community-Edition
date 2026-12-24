/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.common.crafting;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.data.IData;
import crafttweaker.api.minecraft.CraftTweakerMC;
import hellfirepvp.modularmachinery.common.crafting.helper.CraftingStatus;
import hellfirepvp.modularmachinery.common.crafting.helper.RecipeCraftingContext;
import hellfirepvp.modularmachinery.common.data.Config;
import hellfirepvp.modularmachinery.common.lib.RequirementTypesMM;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.RecipeFailureActions;
import hellfirepvp.modularmachinery.common.modifier.RecipeModifier;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * This class is part of the Modular Machinery Mod
 * The complete source code for this mod can be found on github.
 * Class: ActiveMachineRecipe
 * Created by HellFirePvP
 * Date: 29.06.2017 / 15:50
 */
@ZenRegister
@ZenClass("mods.modularmachinery.ActiveMachineRecipe")
public class ActiveMachineRecipe {
    private final MachineRecipe  recipe;
    private       NBTTagCompound data = new NBTTagCompound();
    private NBTTagCompound itemOutputCache = new NBTTagCompound();
    private NBTTagCompound dynamicOutputCache = new NBTTagCompound();
    private       int            tick = 0, totalTick;
    private int baseMaxParallelism, maxParallelism, parallelism = 1;
    private long groupId = 0L;
    private String persistentGroupKey = "";
    private boolean crafting = false;

    public ActiveMachineRecipe(MachineRecipe recipe, int maxParallelism) {
        this.recipe = recipe;
        this.totalTick = recipe.getRecipeTotalTickTime();
        setMachineMaxParallelism(maxParallelism);
    }

    public void setMachineMaxParallelism(int machineParallelism) {
        int effective = calculateEffectiveMaxParallelism(machineParallelism);
        this.baseMaxParallelism = effective;
        this.maxParallelism = effective;
    }

    public int calculateEffectiveMaxParallelism(int machineParallelism) {
        if (!recipe.isParallelized()) {
            return 1;
        }
        long effective = (long) machineParallelism * Math.max(1, recipe.getMultipleParallelism());
        effective += recipe.getMaxParallelismModifier();
        if (effective < 1) {
            effective = 1;
        }
        if (recipe.getRecipeMaxParallelism() > 0 && effective > recipe.getRecipeMaxParallelism()) {
            effective = recipe.getRecipeMaxParallelism();
        }
        return (int) Math.min(Integer.MAX_VALUE, effective);
    }

    public ActiveMachineRecipe(NBTTagCompound serialized) {
        this.recipe = RecipeRegistry.getRecipe(NamespaceAliases.parse(serialized.getString("recipeName")));
        this.tick = serialized.getInteger("tick");
        this.totalTick = serialized.getInteger("totalTick");
        if (serialized.hasKey("data", Constants.NBT.TAG_COMPOUND)) {
            data = serialized.getCompoundTag("data");
        }
        itemOutputCache = serialized.getCompoundTag("itemOutputCache");
        dynamicOutputCache = serialized.getCompoundTag("dynamicOutputCache");
        if (serialized.hasKey("baseMaxParallelism")) {
            baseMaxParallelism = serialized.getInteger("baseMaxParallelism");
        }
        if (serialized.hasKey("maxParallelism")) {
            maxParallelism = serialized.getInteger("maxParallelism");
        }
        if (baseMaxParallelism <= 0) {
            baseMaxParallelism = Math.max(1, maxParallelism);
        }
        if (serialized.hasKey("parallelism")) {
            parallelism = serialized.getInteger("parallelism");
        }
        if (serialized.hasKey("groupId")) {
            groupId = serialized.getLong("groupId");
        }
        persistentGroupKey = serialized.getString("persistentGroupKey");
        if (serialized.hasKey("crafting")) {
            crafting = serialized.getBoolean("crafting");
        } else {
            crafting = true;
        }
    }

    public void reset() {
        this.tick = 0;
        this.parallelism = 1;
        this.baseMaxParallelism = 1;
        this.maxParallelism = 1;
        this.groupId = 0L;
        this.persistentGroupKey = "";
        this.crafting = false;
        this.data = new NBTTagCompound();
        this.itemOutputCache = new NBTTagCompound();
        this.dynamicOutputCache = new NBTTagCompound();
    }

    public MachineRecipe getRecipe() {
        return recipe;
    }

    @Nonnull
    public CraftingStatus tick(TileMultiblockMachineController ctrl, RecipeCraftingContext context) {
        float rawTotalTick = RecipeModifier.applyModifiers(
            context, RequirementTypesMM.REQUIREMENT_DURATION, null, this.recipe.getRecipeTotalTickTime(), false);
        this.totalTick = rawTotalTick < 1F ? 1 : Math.round(rawTotalTick);

        //Skip per-tick logic until the controller can finish the recipe
        if (this.isCompleted()) {
            return CraftingStatus.working();
        }

        RecipeCraftingContext.CraftingCheckResult check;
        if ((check = context.ioTick(tick)).isFailure()) {
            //On Failure
            DynamicMachine machine = ctrl.getFoundMachine();
            //Some Actions
            if (machine != null) {
                RecipeFailureActions action = machine.getFailureAction();
                doFailureAction(action);
            } else {
                doFailureAction(RecipeFailureActions.getDefaultAction());
            }
            return CraftingStatus.failure(check.getFirstErrorMessage(""));
        } else {
            //Success
            this.tick++;
            return CraftingStatus.working();
        }
    }

    public void doFailureAction(RecipeFailureActions action) {
        switch (action) {
            case RESET -> this.tick = 0;
            case DECREASE -> {
                if (this.tick > 0) {
                    this.tick--;
                }
            }
        }
    }

    public boolean isCompleted() {
        return this.tick >= totalTick;
    }

    public RecipeCraftingContext.CraftingCheckResult canStartCrafting(RecipeCraftingContext context) {
        calculateExtraParallelism(context);
        RecipeCraftingContext.CraftingCheckResult result = context.canStartCrafting();
        if (result.isSuccess()) {
            calculateExtraParallelism(context);
        }
        return result;
    }

    public RecipeCraftingContext.CraftingCheckResult canRestartCrafting(RecipeCraftingContext context) {
        calculateExtraParallelism(context);
        RecipeCraftingContext.CraftingCheckResult result = context.canRestartCrafting();
        if (result.isSuccess()) {
            calculateExtraParallelism(context);
        }
        return result;
    }

    public void calculateExtraParallelism(final RecipeCraftingContext context) {
        float totalTick = RecipeModifier.applyModifiers(
            context, RequirementTypesMM.REQUIREMENT_DURATION, null, this.recipe.getRecipeTotalTickTime(), false);
        if (totalTick < 0F) {
            this.totalTick = 1;
            this.maxParallelism = this.baseMaxParallelism;
        } else if (totalTick < 1) {
            int extraParallelism = (int) (1F / totalTick);
            long extra = (long) this.baseMaxParallelism * extraParallelism;
            extra = Math.min(extra, getExtraParallelismCap());
            this.maxParallelism = (int) Math.min(Integer.MAX_VALUE, extra);
            this.totalTick = 1;
        } else {
            this.totalTick = Math.round(totalTick);
            this.maxParallelism = this.baseMaxParallelism;
        }
    }

    private long getExtraParallelismCap() {
        long cap = this.recipe.getRecipeMaxParallelism() > 0
            ? this.recipe.getRecipeMaxParallelism()
            : Integer.MAX_VALUE;

        DynamicMachine machine = this.recipe.getOwningMachine();
        int machineMax = machine != null && machine.getMaxParallelism() > 0
            ? machine.getMaxParallelism()
            : Config.maxMachineParallelism;
        cap = Math.min(cap, machineMax);

        return Math.max(cap, this.baseMaxParallelism);
    }

    public void start(RecipeCraftingContext context) {
        this.crafting = true;
        this.groupId = context.getGroupId();
        this.persistentGroupKey = context.getPersistentGroupKey();
        context.startCrafting();
        float rawTotalTick = RecipeModifier.applyModifiers(
            context, RequirementTypesMM.REQUIREMENT_DURATION, null, this.recipe.getRecipeTotalTickTime(), false);
        this.totalTick = rawTotalTick < 1F ? 1 : Math.round(rawTotalTick);
    }

    public NBTTagCompound serialize() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("tick", this.tick);
        tag.setInteger("totalTick", this.totalTick);
        tag.setString("recipeName", this.recipe.getRegistryName().toString());
        tag.setInteger("baseMaxParallelism", this.baseMaxParallelism);
        tag.setInteger("maxParallelism", this.maxParallelism);
        tag.setInteger("parallelism", this.parallelism);
        tag.setLong("groupId", this.groupId);
        if (!this.persistentGroupKey.isEmpty()) {
            tag.setString("persistentGroupKey", this.persistentGroupKey);
        }
        tag.setBoolean("crafting", this.crafting);

        if (!data.isEmpty()) {
            tag.setTag("data", data);
        }
        if (!itemOutputCache.isEmpty()) {
            tag.setTag("itemOutputCache", itemOutputCache);
        }
        if (!dynamicOutputCache.isEmpty()) {
            tag.setTag("dynamicOutputCache", dynamicOutputCache);
        }
        return tag;
    }

    public ItemStack getOrCreateItemOutput(final int requirementIndex, final Supplier<ItemStack> output) {
        String key = String.valueOf(requirementIndex);
        if (!itemOutputCache.hasKey(key)) {
            itemOutputCache.setTag(key, writeOutputStack(output.get()));
        }
        return readOutputStack(itemOutputCache.getCompoundTag(key));
    }

    public List<ItemStack> getOrCreateDynamicOutputs(final int index, final Supplier<List<ItemStack>> output) {
        String key = String.valueOf(index);
        if (!dynamicOutputCache.hasKey(key)) {
            NBTTagList list = new NBTTagList();
            for (ItemStack stack : output.get()) {
                list.appendTag(writeOutputStack(stack));
            }
            dynamicOutputCache.setTag(key, list);
        }
        return readOutputList(dynamicOutputCache.getTagList(key, Constants.NBT.TAG_COMPOUND));
    }

    public List<ItemStack> getDynamicOutputs() {
        List<ItemStack> outputs = new ArrayList<>();
        for (String key : dynamicOutputCache.getKeySet()) {
            outputs.addAll(readOutputList(dynamicOutputCache.getTagList(key, Constants.NBT.TAG_COMPOUND)));
        }
        return outputs;
    }

    private static List<ItemStack> readOutputList(final NBTTagList list) {
        List<ItemStack> outputs = new ArrayList<>();
        for (int i = 0; i < list.tagCount(); i++) {
            outputs.add(readOutputStack(list.getCompoundTagAt(i)));
        }
        return outputs;
    }

    private static NBTTagCompound writeOutputStack(final ItemStack stack) {
        NBTTagCompound tag = stack.writeToNBT(new NBTTagCompound());
        tag.setInteger("outputCount", stack.getCount());
        return tag;
    }

    private static ItemStack readOutputStack(final NBTTagCompound tag) {
        NBTTagCompound copy = tag.copy();
        copy.setByte("Count", (byte) 1);
        ItemStack stack = new ItemStack(copy);
        stack.setCount(tag.getInteger("outputCount"));
        return stack;
    }

    @ZenGetter("maxParallelism")
    public int getMaxParallelism() {
        return maxParallelism;
    }

    @ZenSetter("maxParallelism")
    public void setMaxParallelism(int maxParallelism) {
        setMachineMaxParallelism(maxParallelism);
    }

    public void setRawMaxParallelism(int maxParallelism) {
        this.baseMaxParallelism = maxParallelism;
        this.maxParallelism = maxParallelism;
    }

    @ZenGetter("parallelism")
    public int getParallelism() {
        return parallelism;
    }

    @ZenSetter("parallelism")
    public void setParallelism(int parallelism) {
        this.parallelism = parallelism;
    }

    @ZenGetter("tick")
    public int getTick() {
        return tick;
    }

    @ZenSetter("tick")
    public void setTick(int tick) {
        if (tick >= 0) {
            this.tick = tick;
        }
    }

    @ZenGetter("totalTick")
    public int getTotalTick() {
        return totalTick;
    }

    @ZenSetter("totalTick")
    public void setTotalTick(int totalTick) {
        this.totalTick = totalTick;
    }

    @ZenGetter("registryName")
    public String getRegistryName() {
        return recipe.getRegistryName().getPath();
    }

    @ZenGetter("data")
    public IData getData() {
        return CraftTweakerMC.getIDataModifyable(data);
    }

    @ZenSetter("data")
    public void setData(IData data) {
        this.data = CraftTweakerMC.getNBTCompound(data);
    }

    public NBTTagCompound getDataCompound() {
        return data;
    }

    @ZenGetter("groupId")
    public long getGroupId() {
        return groupId;
    }

    @ZenSetter("groupId")
    public void setGroupId(long groupId) {
        this.groupId = groupId;
    }

    public String getPersistentGroupKey() {
        return persistentGroupKey;
    }

    @ZenGetter("isCrafting")
    public boolean isCrafting() {
        return crafting;
    }

    @ZenSetter("isCrafting")
    public void setCrafting(boolean crafting) {
        this.crafting = crafting;
    }
}
