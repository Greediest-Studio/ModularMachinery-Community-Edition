package com.shiver.mmceu.api.structure;

import com.shiver.mmceu.api.nbt.NbtMatcher;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.Rotation;

public final class BlockMatcher {
    private final Set<IBlockState> states;
    private final Block wildcard;
    private final IBlockState firstState;
    private final NBTTagCompound subset, preview;
    private final BlockPredicate predicate;
    private final String description;
    private final int hash;
    private final boolean stated, colorable;
    private final BlockMatcher alternative;
    private volatile String expectedSummary;

    private BlockMatcher(
            Set<IBlockState> states,
            Block wildcard,
            NBTTagCompound subset,
            BlockPredicate predicate,
            String description) {
        this(states, wildcard, subset, predicate, description, null, null);
    }

    private BlockMatcher(
            Set<IBlockState> states,
            Block wildcard,
            NBTTagCompound subset,
            BlockPredicate predicate,
            String description,
            BlockMatcher alternative,
            NBTTagCompound preview) {
        this.preview = preview;
        this.alternative = alternative;
        this.states = states;
        firstState = states.isEmpty() ? null : states.iterator().next();
        this.wildcard = wildcard;
        this.subset = subset;
        this.predicate = predicate;
        this.description = description;
        boolean component = wildcard instanceof StatedComponent;
        for (IBlockState state : states) {
            component |= state.getBlock() instanceof StatedComponent;
        }
        stated = component;
        boolean tint = supportsColor(wildcard) || alternative != null && alternative.colorable;
        for (IBlockState state : states) {
            tint |= supportsColor(state.getBlock());
        }
        colorable = tint;
        hash = Objects.hash(
                states, wildcard, subset, System.identityHashCode(predicate), description, alternative, preview);
    }

    public static BlockMatcher of(IBlockState... allowed) {
        if (allowed.length == 0) {
            throw new IllegalArgumentException("Empty state set");
        }
        Set<IBlockState> states = new java.util.LinkedHashSet<>();
        for (IBlockState state : allowed) {
            if (state == null) {
                throw new IllegalArgumentException("Null block state");
            }
            states.add(structuralState(state));
        }
        return new BlockMatcher(Collections.unmodifiableSet(states), null, null, null, null);
    }

    public interface StatedComponent {
        IBlockState withWorkingState(IBlockState state, boolean working);
    }

    private static IBlockState structuralState(IBlockState state) {
        return state.getBlock() instanceof StatedComponent component ? component.withWorkingState(state, false) : state;
    }

    public interface Colorable {
        boolean acceptsMachineColor();
    }

    private static boolean supportsColor(Block block) {
        return block instanceof Colorable colorable && colorable.acceptsMachineColor();
    }

    public boolean acceptsColorable() {
        return colorable;
    }

    public boolean acceptsStatedComponent() {
        return stated || alternative != null && alternative.acceptsStatedComponent();
    }

    public static BlockMatcher wildcard(Block block) {
        return new BlockMatcher(Collections.emptySet(), Objects.requireNonNull(block), null, null, null);
    }

    public BlockMatcher or(BlockMatcher other) {
        return new BlockMatcher(
                states,
                wildcard,
                subset,
                predicate,
                description,
                alternative == null ? Objects.requireNonNull(other) : alternative.or(other),
                preview);
    }

    public BlockMatcher withNbt(NBTTagCompound required) {
        return new BlockMatcher(states, wildcard, required.copy(), predicate, description, alternative, preview);
    }

    public BlockMatcher withPreviewNbt(NBTTagCompound tag) {
        return new BlockMatcher(states, wildcard, subset, predicate, description, alternative, tag.copy());
    }

    @Nullable
    public NBTTagCompound previewNbt() {
        return preview == null ? placementNbt() : preview.copy();
    }

    public BlockMatcher withPredicate(String summary, BlockPredicate rule) {
        return new BlockMatcher(
                states,
                wildcard,
                subset,
                Objects.requireNonNull(rule),
                Objects.requireNonNull(summary),
                alternative,
                preview);
    }

    public IBlockState representativeState() {
        if (wildcard != null) {
            return wildcard.getDefaultState();
        }
        if (firstState != null) {
            return firstState;
        }
        if (alternative != null) {
            return alternative.representativeState();
        }
        throw new IllegalStateException("Empty block matcher");
    }

    @Nullable
    public NBTTagCompound placementNbt() {
        return subset == null ? null : subset.copy();
    }

    public void forEachState(java.util.function.Consumer<IBlockState> sink) {
        if (wildcard != null) {
            sink.accept(wildcard.getDefaultState());
        } else {
            states.forEach(sink);
        }
        if (alternative != null) {
            alternative.forEachState(sink);
        }
    }

    private volatile java.util.List<IBlockState> variants;

    public java.util.List<IBlockState> variants() {
        java.util.List<IBlockState> cached = variants;
        if (cached == null) {
            java.util.List<IBlockState> values = new java.util.ArrayList<>();
            forEachState(values::add);
            variants = cached = java.util.Collections.unmodifiableList(values);
        }
        return cached;
    }

    public boolean hasPredicate() {
        return predicate != null || alternative != null && alternative.hasPredicate();
    }

    public boolean requiresTileNbt() {
        return (alternative != null && alternative.requiresTileNbt())
                || subset != null
                || (predicate != null && predicate.requiresTileNbt());
    }

    @Nullable
    public MatchFailure match(@Nullable IBlockState state, @Nullable NBTTagCompound tileNbt) {
        return match(null, 0, 0, 0, state, tileNbt);
    }

    @Nullable
    public MatchFailure match(
            @Nullable StructureAccess access,
            int x,
            int y,
            int z,
            @Nullable IBlockState state,
            @Nullable NBTTagCompound tileNbt) {
        if (alternative != null && alternative.match(access, x, y, z, state, tileNbt) == null) {
            return null;
        }
        if (state == null) {
            return MatchFailure.MISSING;
        }
        if (stated) {
            state = structuralState(state);
        }
        if (state != firstState && state.getBlock() != wildcard && !states.contains(state)) {
            if (state.getMaterial() == Material.AIR) {
                return MatchFailure.MISSING;
            }
            for (IBlockState candidate : states) {
                if (candidate.getBlock() == state.getBlock()) {
                    return MatchFailure.WRONG_STATE;
                }
            }
            return MatchFailure.WRONG_BLOCK;
        }
        if (subset != null && !NbtMatcher.match(subset, tileNbt)) {
            return MatchFailure.WRONG_NBT;
        }
        if (predicate != null && !predicate.test(access, x, y, z, state, tileNbt)) {
            return predicate.requiresTileNbt() ? MatchFailure.WRONG_NBT : MatchFailure.WRONG_STATE;
        }
        return null;
    }

    public String describeExpected() {
        String cached = expectedSummary;
        if (cached != null) {
            return cached;
        }
        String base;
        if (wildcard != null) {
            base = wildcard.getRegistryName() + "[*]";
        } else {
            String[] names = new String[states.size()];
            int i = 0;
            for (IBlockState state : states) {
                names[i++] = state.toString();
            }
            Arrays.sort(names);
            base = String.join(" | ", names);
        }
        String result = base + (subset == null ? "" : " " + subset) + (description == null ? "" : " " + description);
        if (alternative != null) {
            result += " | " + alternative.describeExpected();
        }
        expectedSummary = result;
        return result;
    }

    public BlockMatcher rotated(Rotation rotation) {
        if (rotation == Rotation.NONE) {
            return this;
        }
        BlockMatcher alt = alternative == null ? null : alternative.rotated(rotation);
        Set<IBlockState> rotated = new java.util.LinkedHashSet<>();
        for (IBlockState state : states) {
            rotated.add(state.withRotation(rotation));
        }
        return sameOrder(states, rotated) && alt == alternative
                ? this
                : new BlockMatcher(
                        Collections.unmodifiableSet(rotated), wildcard, subset, predicate, description, alt, preview);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BlockMatcher)) {
            return false;
        }
        BlockMatcher that = (BlockMatcher) other;
        return Objects.equals(alternative, that.alternative)
                && wildcard == that.wildcard
                && predicate == that.predicate
                && states.equals(that.states)
                && Objects.equals(preview, that.preview)
                && Objects.equals(subset, that.subset)
                && Objects.equals(description, that.description);
    }

    private static boolean sameOrder(Set<IBlockState> a, Set<IBlockState> b) {
        if (a == b) {
            return true;
        }
        if (a.size() != b.size()) {
            return false;
        }
        java.util.Iterator<IBlockState> it = b.iterator();
        for (IBlockState state : a) {
            if (!state.equals(it.next())) {
                return false;
            }
        }
        return true;
    }

    public boolean samePaletteEntry(BlockMatcher other) {
        return this == other
                || equals(other)
                        && sameOrder(states, other.states)
                        && (alternative == null || alternative.samePaletteEntry(other.alternative));
    }
}
