package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import javax.annotation.Nullable;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;

/** A missing input tag permits any NBT. Wildcards and ore names describe inputs only. */
public final class ItemRequirementStack implements com.shiver.mmceu.api.recipe.RecipeStack<ItemRequirementStack> {
    private final Item item;
    private final int meta;
    private final NBTTagCompound tag;
    private final String oreName;
    private final List<ItemRequirementStack> alternatives;
    private final long amount;

    public ItemRequirementStack(Item item, int meta, long amount) { this(item, meta, null, amount); }

    public ItemRequirementStack(Item item, int meta, @Nullable NBTTagCompound tag, long amount) {
        this.item = Objects.requireNonNull(item);
        if (meta < 0 || meta > 0xffff) throw new IllegalArgumentException("Invalid item meta");
        this.meta = meta;
        this.tag = StackTags.copy(tag);
        this.amount = ResourceAmounts.nonNegative(amount);
        this.oreName = null;
        alternatives = Collections.emptyList();
    }

    public ItemRequirementStack(String oreName, long amount) {
        if (oreName.trim().isEmpty()) throw new IllegalArgumentException("Empty ore name");
        this.oreName = oreName;
        alternatives = Collections.emptyList();
        this.amount = ResourceAmounts.nonNegative(amount);
        item = null;
        meta = OreDictionary.WILDCARD_VALUE;
        tag = null;
    }

    /** A single requirement with interchangeable matches. Every choice spends the same unit amount. */
    public ItemRequirementStack(List<ItemRequirementStack> choices, long amount) {
        if (choices.isEmpty()) throw new IllegalArgumentException("Missing ingredient choices");
        for (ItemRequirementStack choice : choices) {
            if (!choice.alternatives.isEmpty()) throw new IllegalArgumentException("Nested choices");
        }
        alternatives = Collections.unmodifiableList(new ArrayList<>(choices));
        this.amount = ResourceAmounts.nonNegative(amount);
        item = null;
        meta = OreDictionary.WILDCARD_VALUE;
        tag = null;
        oreName = null;
    }
    public List<ItemRequirementStack> alternatives() { return alternatives; }
    @Nullable public Item item() { return item; }
    public int meta() { return meta; }
    @Nullable public NBTTagCompound tag() { return StackTags.copy(tag); }
    @Nullable public String oreName() { return oreName; }
    public long amount() { return amount; }

    public boolean isExact() { return item != null && meta != OreDictionary.WILDCARD_VALUE; }

    @Override public int specificity() { return item == null ? 0 : !isExact() ? 1 : tag == null ? 2 : 3; }
    @Override public boolean sameKey(ItemRequirementStack other) {
        return isExact() && item == other.item && meta == other.meta && Objects.equals(tag, other.tag);
    }
    @Override public ItemRequirementStack withAmount(long count) {
        if (!alternatives.isEmpty()) return new ItemRequirementStack(alternatives, count);
        return oreName == null ? new ItemRequirementStack(item, meta, tag, count) : new ItemRequirementStack(oreName, count);
    }

    boolean hasTag() { return tag != null; }

    public boolean matches(ItemStack stack) {
        return !stack.isEmpty() && matches(FlatItemStorage.key(stack.getItem(), stack.getMetadata()), stack.getTagCompound());
    }

    boolean matches(int key, NBTTagCompound actualTag) {
        if (!alternatives.isEmpty()) {
            for (int i = 0; i < alternatives.size(); i++) if (alternatives.get(i).matches(key, actualTag)) return true;
            return false;
        }
        if (tag != null && !tag.equals(actualTag)) return false;
        if (item != null) return matches(key, item, meta);
        List<ItemStack> ores = OreDictionary.getOres(oreName, false);
        for (int i = 0; i < ores.size(); i++) {
            ItemStack ore = ores.get(i);
            if (!ore.isEmpty() && matches(key, ore.getItem(), ore.getMetadata())) return true;
        }
        return false;
    }

    private static boolean matches(int key, Item item, int meta) {
        return meta == OreDictionary.WILDCARD_VALUE
                ? (key >>> 16) == Item.getIdFromItem(item) : key == FlatItemStorage.key(item, meta);
    }

    public ItemStack output(int count) {
        if (!isExact()) throw new IllegalArgumentException("Output needs a concrete item and meta");
        ItemStack stack = new ItemStack(item, count, meta);
        stack.setTagCompound(tag());
        return stack;
    }
}
