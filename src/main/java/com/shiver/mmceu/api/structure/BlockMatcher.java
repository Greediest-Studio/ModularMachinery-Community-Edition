package com.shiver.mmceu.api.structure;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.Rotation;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Immutable state alternatives or a wildcard over all states of one block. */
public final class BlockMatcher {
    private final Set<IBlockState> states;
    private final Block wildcard;
    private final NBTTagCompound subset;
    private final BlockPredicate predicate;
    private final String description;
    private final int hash;
    private volatile String expectedSummary;

    private BlockMatcher(Set<IBlockState> states, Block wildcard, NBTTagCompound subset,
                         BlockPredicate predicate, String description) {
        this.states = states;
        this.wildcard = wildcard;
        this.subset = subset;
        this.predicate = predicate;
        this.description = description;
        hash = Objects.hash(states, wildcard, subset, System.identityHashCode(predicate), description);
    }

    public static BlockMatcher of(IBlockState... allowed) {
        if (allowed.length == 0) throw new IllegalArgumentException("Empty state set");
        Set<IBlockState> states = new HashSet<>(Arrays.asList(allowed));
        if (states.contains(null)) throw new IllegalArgumentException("Null block state");
        return new BlockMatcher(Collections.unmodifiableSet(states), null, null, null, null);
    }

    public static BlockMatcher wildcard(Block block) {
        return new BlockMatcher(Collections.emptySet(), Objects.requireNonNull(block), null, null, null);
    }

    public BlockMatcher withNbt(NBTTagCompound required) {
        return new BlockMatcher(states, wildcard, required.copy(), predicate, description);
    }

    public BlockMatcher withPredicate(String summary, BlockPredicate rule) {
        return new BlockMatcher(states, wildcard, subset, Objects.requireNonNull(rule), Objects.requireNonNull(summary));
    }

    /** Stable across hash iteration order, including after rotation. */
    public IBlockState representativeState() {
        if (wildcard != null) return wildcard.getDefaultState();
        IBlockState first = null;
        for (IBlockState state : states) {
            if (first == null || state.toString().compareTo(first.toString()) < 0) first = state;
        }
        return first;
    }

    @Nullable public NBTTagCompound placementNbt() {
        return subset == null ? null : subset.copy();
    }

    public boolean requiresTileNbt() {
        return subset != null || (predicate != null && predicate.requiresTileNbt());
    }

    @Nullable
    public MatchFailure match(@Nullable IBlockState state, @Nullable NBTTagCompound tileNbt) {
        if (state == null) return MatchFailure.MISSING;
        if (state.getBlock() != wildcard && !states.contains(state)) {
            if (state.getMaterial() == Material.AIR) return MatchFailure.MISSING;
            for (IBlockState candidate : states) {
                if (candidate.getBlock() == state.getBlock()) return MatchFailure.WRONG_STATE;
            }
            return MatchFailure.WRONG_BLOCK;
        }
        if (subset != null && !NBTUtil.areNBTEquals(subset, tileNbt, true)) return MatchFailure.WRONG_NBT;
        if (predicate != null && !predicate.test(state, tileNbt)) {
            return predicate.requiresTileNbt() ? MatchFailure.WRONG_NBT : MatchFailure.WRONG_STATE;
        }
        return null;
    }

    public String describeExpected() {
        String cached = expectedSummary;
        if (cached != null) return cached;
        String base;
        if (wildcard != null) base = wildcard.getRegistryName() + "[*]";
        else {
            String[] names = new String[states.size()];
            int i = 0;
            for (IBlockState state : states) names[i++] = state.toString();
            Arrays.sort(names);
            base = String.join(" | ", names);
        }
        String result = base + (subset == null ? "" : " " + subset) + (description == null ? "" : " " + description);
        expectedSummary = result;
        return result;
    }

    public BlockMatcher rotated(Rotation rotation) {
        if (wildcard != null || rotation == Rotation.NONE) return this;
        Set<IBlockState> rotated = new HashSet<>();
        for (IBlockState state : states) rotated.add(state.withRotation(rotation));
        return rotated.equals(states) ? this :
                new BlockMatcher(Collections.unmodifiableSet(rotated), null, subset, predicate, description);
    }

    @Override public int hashCode() { return hash; }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof BlockMatcher)) return false;
        BlockMatcher that = (BlockMatcher) other;
        return wildcard == that.wildcard && predicate == that.predicate && states.equals(that.states)
                && Objects.equals(subset, that.subset) && Objects.equals(description, that.description);
    }
}
