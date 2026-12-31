package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.nbt.NbtMatcher;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraftforge.oredict.OreDictionary;

public final class ItemRequirementStack implements com.shiver.mmceu.api.recipe.RecipeStack<ItemRequirementStack> {
    private final Item item;
    private final int meta;
    private final NBTTagCompound tag;
    private final String oreName;
    private volatile OreMembership membership;
    private final List<ItemRequirementStack> alternatives;
    private final boolean fuel;
    private final long amount;

    @Nullable
    public final ItemSpec spec;

    private ItemRequirementStack(ItemRequirementStack source, long amount, ItemSpec spec) {
        item = source.item;
        meta = source.meta;
        tag = source.tag;
        oreName = source.oreName;
        membership = source.membership;
        fuel = source.fuel;
        alternatives = source.alternatives;
        this.amount = ResourceAmounts.nonNegative(amount);
        this.spec = spec;
    }

    public ItemRequirementStack withSpec(ItemSpec spec) {
        return new ItemRequirementStack(this, amount, spec);
    }

    public long minAmount() {
        return spec == null ? amount : spec.minAmount;
    }

    public long maxAmount() {
        return spec == null ? amount : spec.maxAmount;
    }

    @Override
    public boolean advanced() {
        return spec != null;
    }

    @Override
    public boolean optional() {
        return spec != null && spec.catalystSpec != null;
    }

    @Override
    public boolean zeroMinimum() {
        if (spec != null && spec.ingredientArray) {
            for (ItemRequirementStack choice : alternatives) {
                if (choice.zeroMinimum()) {
                    return true;
                }
            }
            return false;
        }
        return minAmount() == 0;
    }

    @Override
    public boolean transformsInput() {
        if (spec == null) {
            return false;
        }
        if (!spec.itemModifiers.isEmpty()) {
            return true;
        }
        for (ItemRequirementStack choice : alternatives) {
            if (choice.transformsInput()) {
                return true;
            }
        }
        return false;
    }

    public ItemRequirementStack(Item item, int meta, long amount) {
        this(item, meta, null, amount);
    }

    public ItemRequirementStack(Item item, int meta, @Nullable NBTTagCompound tag, long amount) {
        this.item = Objects.requireNonNull(item);
        if (meta < 0 || meta > 0xffff) {
            throw new IllegalArgumentException("Invalid item meta");
        }
        this.meta = meta;
        this.tag = StackTags.copy(tag);
        this.amount = ResourceAmounts.nonNegative(amount);
        this.oreName = null;
        this.fuel = false;
        spec = null;
        alternatives = Collections.emptyList();
    }

    public ItemRequirementStack(String oreName, long amount) {
        if (oreName.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty ore name");
        }
        this.oreName = oreName;
        alternatives = Collections.emptyList();
        this.amount = ResourceAmounts.nonNegative(amount);
        this.fuel = false;
        spec = null;
        item = null;
        meta = OreDictionary.WILDCARD_VALUE;
        tag = null;
    }

    public ItemRequirementStack(List<ItemRequirementStack> choices, long amount) {
        if (choices.isEmpty()) {
            throw new IllegalArgumentException("Missing ingredient choices");
        }
        for (ItemRequirementStack choice : choices) {
            if (!choice.alternatives.isEmpty() || choice.fuel) {
                throw new IllegalArgumentException("Nested or fuel choices");
            }
        }
        alternatives = Collections.unmodifiableList(new ArrayList<>(choices));
        this.amount = ResourceAmounts.nonNegative(amount);
        this.fuel = false;
        spec = null;
        item = null;
        meta = OreDictionary.WILDCARD_VALUE;
        tag = null;
        oreName = null;
    }

    private ItemRequirementStack(long requiredTotalBurnTime, boolean fuelMarker) {
        this.amount = ResourceAmounts.nonNegative(requiredTotalBurnTime);
        this.fuel = fuelMarker;
        spec = null;
        this.item = null;
        this.meta = OreDictionary.WILDCARD_VALUE;
        this.tag = null;
        this.oreName = null;
        this.alternatives = Collections.emptyList();
    }

    public static ItemRequirementStack fuel(long requiredTotalBurnTime) {
        return new ItemRequirementStack(requiredTotalBurnTime, true);
    }

    public static int burnTime(ItemStack stack) {
        return stack == null || stack.isEmpty() ? 0 : Math.max(0, TileEntityFurnace.getItemBurnTime(stack));
    }

    public boolean isFuel() {
        return fuel;
    }

    public List<ItemRequirementStack> alternatives() {
        return alternatives;
    }

    @Nullable
    public Item item() {
        return item;
    }

    public int meta() {
        return meta;
    }

    @Nullable
    public NBTTagCompound tag() {
        return StackTags.copy(tag);
    }

    @Nullable
    public String oreName() {
        return oreName;
    }

    public long amount() {
        return amount;
    }

    public boolean isExact() {
        return !fuel && item != null && meta != OreDictionary.WILDCARD_VALUE;
    }

    @Override
    public int specificity() {
        return fuel || item == null ? 0 : !isExact() ? 1 : tag == null ? 2 : 3;
    }

    @Override
    public boolean sameKey(ItemRequirementStack other) {
        if (fuel || other.fuel) {
            return fuel && other.fuel;
        }
        return isExact() && item == other.item && meta == other.meta && Objects.equals(tag, other.tag);
    }

    @Override
    public ItemRequirementStack withAmount(long count) {
        return new ItemRequirementStack(this, count, spec);
    }

    boolean hasTag() {
        return tag != null;
    }

    public boolean matchesTool(ItemStack stack) {
        if (!stack.isItemStackDamageable()) {
            return false;
        }
        if (tag != null && !NbtMatcher.match(tag, stack.getTagCompound())) {
            return false;
        }
        if (item != null) {
            return stack.getItem() == item;
        }
        for (ItemRequirementStack choice : alternatives) {
            if (choice.matchesTool(stack)) {
                return true;
            }
        }
        return oreName != null && oreMembership().containsItem(Item.getIdFromItem(stack.getItem()));
    }

    public boolean matches(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (fuel) {
            return burnTime(stack) > 0;
        }
        return matches(FlatItemStorage.key(stack.getItem(), stack.getMetadata()), stack.getTagCompound());
    }

    boolean matches(int key, NBTTagCompound actualTag) {
        if (fuel) {
            Item candidate = Item.getItemById(key >>> 16);
            if (candidate == null) {
                return false;
            }
            ItemStack probe = new ItemStack(candidate, 1, key & 0xffff);
            if (actualTag != null) {
                probe.setTagCompound(actualTag);
            }
            return burnTime(probe) > 0;
        }
        if (!alternatives.isEmpty()) {
            for (int i = 0; i < alternatives.size(); i++) {
                if (alternatives.get(i).matches(key, actualTag)) {
                    return true;
                }
            }
            return false;
        }
        if (item != null) {
            return matches(key, item, meta) && (tag == null || NbtMatcher.match(tag, actualTag));
        }
        return oreMembership().matches(key);
    }

    /** Resolve Forge-backed inputs on the book construction thread, including unindexed choices. */
    public void prepareOreMembership() {
        if (oreName != null) {
            oreMembership();
        }
        for (ItemRequirementStack choice : alternatives) {
            choice.prepareOreMembership();
        }
    }

    public OreMembership oreMembership() {
        if (oreName == null) throw new IllegalStateException("Not an ore ingredient");
        OreMembership current = membership;
        if (current == null) {
            membership = current = OreMembership.acquire(oreName);
        }
        return current;
    }

    private static boolean matches(int key, Item item, int meta) {
        return meta == OreDictionary.WILDCARD_VALUE
                ? (key >>> 16) == Item.getIdFromItem(item)
                : key == FlatItemStorage.key(item, meta);
    }

    public ItemStack output(int count) {
        if (!isExact()) {
            throw new IllegalArgumentException("Output needs a concrete item and meta");
        }
        ItemStack stack = new ItemStack(item, count, meta);
        stack.setTagCompound(tag());
        return stack;
    }
}
