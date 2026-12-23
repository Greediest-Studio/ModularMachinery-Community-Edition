package github.kasuminova.mmce.client.preview.data;

import github.kasuminova.mmce.common.machine.pattern.SpecialItemBlockProxy;
import github.kasuminova.mmce.common.machine.pattern.SpecialItemBlockProxyRegistry;
import hellfirepvp.modularmachinery.common.item.ItemBlockController;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import hellfirepvp.modularmachinery.common.util.ItemUtils;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * O(U) two-phase material aggregator for multiblock patterns.
 * <p>
 * Phase 1 counts unique {@link BlockArray.BlockInformation} references in O(N) using identity hashing.
 * Phase 2 resolves {@link ItemStack} representations once per unique block definition and merges by exact
 * {@link ItemUtils#matchStacks(ItemStack, ItemStack)} semantics in O(U).
 */
public final class MaterialAggregator {

    private MaterialAggregator() {
    }

    /**
     * Exact-match hash key equivalent to {@link ItemUtils#matchStacks(ItemStack, ItemStack)}
     * (item identity, metadata, NBT tag, and Forge capabilities).
     */
    public static final class ItemStackKey {
        private final ItemStack stack;
        private final int       hashCode;

        public ItemStackKey(@Nonnull ItemStack stack) {
            ItemStack normalized = stack.copy();
            normalized.setCount(1);
            this.stack = normalized;
            this.hashCode = computeHash(normalized);
        }

        private static int computeHash(ItemStack stack) {
            if (stack.isEmpty()) {
                return 0;
            }
            int h = System.identityHashCode(stack.getItem());
            h = 31 * h + stack.getItemDamage();
            NBTTagCompound tag = stack.getTagCompound();
            h = 31 * h + (tag == null ? 0 : tag.hashCode());
            return h;
        }

        @Nonnull
        public ItemStack getPrototype() {
            return stack;
        }

        @Override
        public int hashCode() {
            return hashCode;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof ItemStackKey other)) {
                return false;
            }
            return this.hashCode == other.hashCode && ItemUtils.matchStacks(this.stack, other.stack);
        }
    }

    /**
     * RegistryName + damage key matching {@link BlockArray#getAsDescriptiveStacks(long)}.
     */
    private static final class SimpleItemDamageKey {
        private final ResourceLocation registryName;
        private final int              damage;
        private final int              hashCode;

        private SimpleItemDamageKey(ItemStack stack) {
            this.registryName = stack.getItem().getRegistryName();
            this.damage = stack.getItemDamage();
            this.hashCode = 31 * Objects.hashCode(this.registryName) + this.damage;
        }

        @Override
        public int hashCode() {
            return hashCode;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof SimpleItemDamageKey other)) {
                return false;
            }
            return this.damage == other.damage && Objects.equals(this.registryName, other.registryName);
        }
    }

    /**
     * Aggregated material entry for preview UI display and exact 3D highlight lookup.
     */
    public static final class MaterialEntry {
        private final ItemStack                             stack;
        private final ItemStackKey                          key;
        private final int                                   count;
        private final boolean                               controller;
        private final boolean                               replaceable;
        private final int                                   variantCount;
        private final java.util.Set<IBlockState>            currentStates;
        private final java.util.Set<BlockArray.BlockInformation> sourceInfos;

        public MaterialEntry(@Nonnull ItemStack stack, @Nonnull ItemStackKey key, int count, boolean controller) {
            this(stack, key, count, controller, false, 1, Collections.emptySet(), Collections.emptySet());
        }

        public MaterialEntry(@Nonnull ItemStack stack,
                             @Nonnull ItemStackKey key,
                             int count,
                             boolean controller,
                             boolean replaceable,
                             int variantCount,
                             @Nonnull java.util.Set<IBlockState> currentStates,
                             @Nonnull java.util.Set<BlockArray.BlockInformation> sourceInfos) {
            this.stack = stack;
            this.key = key;
            this.count = count;
            this.controller = controller;
            this.replaceable = replaceable;
            this.variantCount = variantCount;
            this.currentStates = currentStates;
            this.sourceInfos = sourceInfos;
        }

        @Nonnull
        public ItemStack getStack() {
            return stack;
        }

        @Nonnull
        public ItemStackKey getKey() {
            return key;
        }

        public int getCount() {
            return count;
        }

        public boolean isController() {
            return controller;
        }

        public boolean isReplaceable() {
            return replaceable;
        }

        public int getVariantCount() {
            return variantCount;
        }

        @Nonnull
        public java.util.Set<IBlockState> getCurrentStates() {
            return currentStates;
        }

        @Nonnull
        public java.util.Set<BlockArray.BlockInformation> getSourceInfos() {
            return sourceInfos;
        }
    }

    private static final class MultiIngredientKey {
        private final List<ItemStackKey> keys;
        private final int                hashCode;

        private MultiIngredientKey(List<ItemStack> stacks) {
            List<ItemStackKey> k = new ArrayList<>(stacks.size());
            int h = 1;
            for (ItemStack s : stacks) {
                ItemStackKey key = new ItemStackKey(s);
                k.add(key);
                h = 31 * h + key.hashCode();
            }
            this.keys = k;
            this.hashCode = h;
        }

        @Override
        public int hashCode() {
            return hashCode;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof MultiIngredientKey other)) {
                return false;
            }
            return this.hashCode == other.hashCode && this.keys.equals(other.keys);
        }
    }

    /**
     * Fast O(U) implementation of {@link BlockArray#getAsDescriptiveStacks(long)}.
     */
    @Nonnull
    public static List<ItemStack> aggregateAsDescriptiveStacks(@Nonnull Map<BlockPos, BlockArray.BlockInformation> pattern, long snapSample) {
        if (pattern.isEmpty()) {
            return new ArrayList<>();
        }
        Reference2IntOpenHashMap<BlockArray.BlockInformation> counts = countByBlockInfo(pattern);
        Map<SimpleItemDamageKey, ItemStack> merged = new Object2ObjectLinkedOpenHashMap<>();

        for (Reference2IntMap.Entry<BlockArray.BlockInformation> entry : counts.reference2IntEntrySet()) {
            ItemStack stack = entry.getKey().getDescriptiveStack(snapSample);
            if (stack.isEmpty()) {
                continue;
            }
            int addCount = entry.getIntValue();
            SimpleItemDamageKey key = new SimpleItemDamageKey(stack);
            ItemStack existing = merged.get(key);
            if (existing != null) {
                existing.setCount(existing.getCount() + addCount);
            } else {
                ItemStack copy = stack.copy();
                copy.setCount(addCount);
                merged.put(key, copy);
            }
        }
        return new ArrayList<>(merged.values());
    }

    /**
     * Fast O(U) implementation of {@link BlockArray#getDescriptiveStackList(long)}.
     */
    @Nonnull
    public static List<ItemStack> aggregateDescriptiveStackList(@Nonnull Map<BlockPos, BlockArray.BlockInformation> pattern, long snapTick) {
        if (pattern.isEmpty()) {
            return new ArrayList<>();
        }
        Reference2IntOpenHashMap<BlockArray.BlockInformation> counts = countByBlockInfo(pattern);
        Map<ItemStackKey, ItemStack> merged = new Object2ObjectLinkedOpenHashMap<>();

        for (Reference2IntMap.Entry<BlockArray.BlockInformation> entry : counts.reference2IntEntrySet()) {
            ItemStack stack = entry.getKey().getDescriptiveStack(snapTick);
            if (stack.isEmpty()) {
                continue;
            }
            addToMerged(merged, stack, entry.getIntValue());
        }
        return new ArrayList<>(merged.values());
    }

    /**
     * Fast O(U) implementation of {@link BlockArray#getDescriptiveStackList(long, World, BlockPos)}.
     * Non-TE, non-proxy blocks are resolved once per unique {@link BlockArray.BlockInformation};
     * TE/NBT/proxy blocks fall back to per-position resolution to preserve exact world-aware behavior.
     */
    @Nonnull
    public static List<ItemStack> aggregateDescriptiveStackList(@Nonnull Map<BlockPos, BlockArray.BlockInformation> pattern,
                                                                long snapTick,
                                                                @Nonnull World world,
                                                                @Nonnull BlockPos offset) {
        if (pattern.isEmpty()) {
            return new ArrayList<>();
        }

        Reference2IntOpenHashMap<BlockArray.BlockInformation> fastCounts = new Reference2IntOpenHashMap<>();
        fastCounts.defaultReturnValue(0);
        Map<BlockArray.BlockInformation, Boolean> needsWorldLookup = new Object2ObjectOpenHashMap<>();
        Map<ItemStackKey, ItemStack> merged = new Object2ObjectLinkedOpenHashMap<>();

        for (Map.Entry<BlockPos, BlockArray.BlockInformation> entry : pattern.entrySet()) {
            BlockArray.BlockInformation info = entry.getValue();
            if (info == null) {
                continue;
            }
            Boolean perPos = needsWorldLookup.get(info);
            if (perPos == null) {
                perPos = requiresWorldLookup(info, snapTick);
                needsWorldLookup.put(info, perPos);
            }
            if (perPos) {
                BlockPos realPos = entry.getKey().add(offset);
                ItemStack stack = resolveWorldStack(info, snapTick, realPos, world);
                if (!stack.isEmpty()) {
                    addToMerged(merged, stack, 1);
                }
            } else {
                fastCounts.addTo(info, 1);
            }
        }

        for (Reference2IntMap.Entry<BlockArray.BlockInformation> entry : fastCounts.reference2IntEntrySet()) {
            ItemStack stack = entry.getKey().getDescriptiveStack(snapTick);
            if (!stack.isEmpty()) {
                addToMerged(merged, stack, entry.getIntValue());
            }
        }

        return new ArrayList<>(merged.values());
    }

    /**
     * Fast O(U) implementation of {@link BlockArray#getIngredientList()}.
     */
    @Nonnull
    public static List<List<ItemStack>> aggregateIngredientList(@Nonnull Map<BlockPos, BlockArray.BlockInformation> pattern) {
        if (pattern.isEmpty()) {
            return new ArrayList<>();
        }
        Reference2IntOpenHashMap<BlockArray.BlockInformation> counts = countByBlockInfo(pattern);
        Map<ItemStackKey, List<ItemStack>> singleIngredients = new Object2ObjectLinkedOpenHashMap<>();
        Map<MultiIngredientKey, List<ItemStack>> multiIngredients = new Object2ObjectLinkedOpenHashMap<>();

        for (Reference2IntMap.Entry<BlockArray.BlockInformation> entry : counts.reference2IntEntrySet()) {
            List<ItemStack> infoList = entry.getKey().getIngredientList();
            if (infoList.isEmpty()) {
                continue;
            }
            int count = entry.getIntValue();
            if (infoList.size() == 1) {
                ItemStack first = infoList.get(0);
                if (first.isEmpty()) {
                    continue;
                }
                ItemStackKey key = new ItemStackKey(first);
                List<ItemStack> existing = singleIngredients.get(key);
                if (existing != null) {
                    existing.get(0).grow(count);
                } else {
                    ItemStack copy = first.copy();
                    copy.setCount(count);
                    singleIngredients.put(key, Collections.singletonList(copy));
                }
            } else {
                MultiIngredientKey multiKey = new MultiIngredientKey(infoList);
                List<ItemStack> existing = multiIngredients.get(multiKey);
                if (existing != null) {
                    for (ItemStack s : existing) {
                        s.grow(count);
                    }
                } else {
                    List<ItemStack> copies = new ArrayList<>(infoList.size());
                    for (ItemStack s : infoList) {
                        ItemStack copy = s.copy();
                        copy.setCount(count);
                        copies.add(copy);
                    }
                    multiIngredients.put(multiKey, copies);
                }
            }
        }

        List<List<ItemStack>> result = new ArrayList<>(singleIngredients.size() + multiIngredients.size());
        result.addAll(singleIngredients.values());
        result.addAll(multiIngredients.values());
        return result;
    }

    /**
     * Builds sorted preview {@link MaterialEntry} list from pre-counted {@link BlockArray.BlockInformation} map.
     * Controllers are placed first, followed by remaining items sorted by descending count and stable registry key.
     */
    @Nonnull
    public static List<MaterialEntry> aggregatePreviewMaterials(@Nonnull Reference2IntMap<BlockArray.BlockInformation> counts,
                                                                long snapTick,
                                                                @Nullable World optionalWorld,
                                                                @Nullable BlockPos controllerWorldPos,
                                                                @Nullable BlockArray.BlockInformation controllerInfo) {
        if (counts.isEmpty()) {
            return Collections.emptyList();
        }
        Map<ItemStackKey, ItemStack> merged = new Object2ObjectLinkedOpenHashMap<>();
        Map<ItemStackKey, Boolean> controllerFlags = new Object2ObjectOpenHashMap<>();
        Map<ItemStackKey, Integer> variantCounts = new Object2ObjectOpenHashMap<>();
        Map<ItemStackKey, java.util.Set<IBlockState>> statesByKey = new Object2ObjectOpenHashMap<>();
        Map<ItemStackKey, java.util.Set<BlockArray.BlockInformation>> infosByKey = new Object2ObjectOpenHashMap<>();

        for (Reference2IntMap.Entry<BlockArray.BlockInformation> entry : counts.reference2IntEntrySet()) {
            BlockArray.BlockInformation info = entry.getKey();
            if (info == null) {
                continue;
            }
            int count = entry.getIntValue();
            if (count <= 0) {
                continue;
            }

            IBlockState sampleState = null;
            try {
                sampleState = info.getSampleState(snapTick);
            } catch (Throwable ignored) {
            }

            ItemStack stack;
            if (optionalWorld != null && controllerWorldPos != null && info == controllerInfo) {
                stack = resolveWorldStack(info, snapTick, controllerWorldPos, optionalWorld);
            } else {
                stack = resolveStackSafe(info, snapTick);
            }
            if (stack.isEmpty()) {
                continue;
            }

            ItemStackKey key = new ItemStackKey(stack);
            ItemStack existing = merged.get(key);
            if (existing != null) {
                existing.setCount(existing.getCount() + count);
            } else {
                ItemStack copy = stack.copy();
                copy.setCount(count);
                merged.put(key, copy);
            }
            if (info == controllerInfo || stack.getItem() instanceof ItemBlockController) {
                controllerFlags.put(key, Boolean.TRUE);
            }

            if (sampleState != null) {
                statesByKey.computeIfAbsent(key, k -> new ReferenceOpenHashSet<>(4)).add(sampleState);
            }
            infosByKey.computeIfAbsent(key, k -> new ReferenceOpenHashSet<>(4)).add(info);

            if (info.hasMultipleSamples()) {
                int variants = countDistinctVariantsSafe(info);
                if (variants > 1) {
                    Integer prev = variantCounts.get(key);
                    if (prev == null || variants > prev) {
                        variantCounts.put(key, variants);
                    }
                }
            }
        }

        List<MaterialEntry> entries = new ArrayList<>(merged.size());
        for (Map.Entry<ItemStackKey, ItemStack> e : merged.entrySet()) {
            ItemStackKey key = e.getKey();
            ItemStack stack = e.getValue();
            boolean isCtrl = Boolean.TRUE.equals(controllerFlags.get(key));
            Integer vCount = variantCounts.get(key);
            boolean isReplaceable = vCount != null && vCount > 1;
            java.util.Set<IBlockState> states = statesByKey.getOrDefault(key, Collections.emptySet());
            java.util.Set<BlockArray.BlockInformation> infos = infosByKey.getOrDefault(key, Collections.emptySet());
            entries.add(new MaterialEntry(
                stack, key, stack.getCount(), isCtrl,
                isReplaceable, isReplaceable ? vCount : 1,
                states, infos
            ));
        }

        entries.sort((a, b) -> {
            if (a.isController() != b.isController()) {
                return a.isController() ? -1 : 1;
            }
            int countCmp = Integer.compare(b.getCount(), a.getCount());
            if (countCmp != 0) {
                return countCmp;
            }
            ResourceLocation rA = a.getStack().getItem().getRegistryName();
            ResourceLocation rB = b.getStack().getItem().getRegistryName();
            String sA = rA == null ? "" : rA.toString();
            String sB = rB == null ? "" : rB.toString();
            int nameCmp = sA.compareTo(sB);
            if (nameCmp != 0) {
                return nameCmp;
            }
            return Integer.compare(a.getStack().getItemDamage(), b.getStack().getItemDamage());
        });

        return entries;
    }

    private static int countDistinctVariantsSafe(BlockArray.BlockInformation info) {
        try {
            return Math.max(1, info.getIngredientList().size());
        } catch (Throwable ignored) {
            return Math.max(1, info.getSamples().size());
        }
    }

    @Nonnull
    public static ItemStack resolveStackSafe(@Nonnull BlockArray.BlockInformation info, long snapTick) {
        try {
            ItemStack stack = info.getDescriptiveStack(snapTick);
            return stack == null ? ItemStack.EMPTY : stack;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static Reference2IntOpenHashMap<BlockArray.BlockInformation> countByBlockInfo(Map<BlockPos, BlockArray.BlockInformation> pattern) {
        Reference2IntOpenHashMap<BlockArray.BlockInformation> counts = new Reference2IntOpenHashMap<>();
        counts.defaultReturnValue(0);
        for (BlockArray.BlockInformation info : pattern.values()) {
            if (info != null) {
                counts.addTo(info, 1);
            }
        }
        return counts;
    }

    private static boolean requiresWorldLookup(BlockArray.BlockInformation info, long snapTick) {
        if (info.getPreviewTag() != null || info.hasTileEntity()) {
            return true;
        }
        ItemStack base = resolveStackSafe(info, snapTick);
        if (base.isEmpty()) {
            return true;
        }
        return SpecialItemBlockProxyRegistry.INSTANCE.getValidProxy(base) != null;
    }

    @Nonnull
    private static ItemStack resolveWorldStack(BlockArray.BlockInformation info, long snapTick, BlockPos realPos, World world) {
        try {
            ItemStack descriptiveStack = info.getDescriptiveStack(snapTick, realPos, world);
            SpecialItemBlockProxy proxy = SpecialItemBlockProxyRegistry.INSTANCE.getValidProxy(descriptiveStack);
            if (proxy != null) {
                IBlockState state = world.getBlockState(realPos);
                TileEntity te = world.getTileEntity(realPos);
                ItemStack proxyStack = proxy.getTrueStack(state, te);
                if (proxyStack != null) {
                    descriptiveStack = proxyStack;
                }
            }
            return descriptiveStack == null ? ItemStack.EMPTY : descriptiveStack;
        } catch (Throwable ignored) {
            return resolveStackSafe(info, snapTick);
        }
    }

    private static void addToMerged(Map<ItemStackKey, ItemStack> merged, ItemStack stack, int count) {
        if (stack.isEmpty() || count <= 0) {
            return;
        }
        ItemStackKey key = new ItemStackKey(stack);
        ItemStack existing = merged.get(key);
        if (existing != null) {
            existing.setCount(existing.getCount() + count);
        } else {
            ItemStack copy = stack.copy();
            copy.setCount(count);
            merged.put(key, copy);
        }
    }
}
