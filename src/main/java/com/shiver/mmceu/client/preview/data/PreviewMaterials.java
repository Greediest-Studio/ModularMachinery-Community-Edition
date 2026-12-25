package com.shiver.mmceu.client.preview.data;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.assembly.StructureMaterialAggregator;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidUtil;

public final class PreviewMaterials {
    public static final int CYCLE_TICKS = 20;

    private PreviewMaterials() {}

    public static List<IBlockState> variants(BlockMatcher matcher) {
        return matcher.variants();
    }

    public static IBlockState sample(BlockMatcher matcher, long tick) {
        List<IBlockState> states = variants(matcher);
        return states.get((int) Math.floorMod(tick / CYCLE_TICKS, (long) states.size()));
    }

    public static ItemStack stack(IBlockState state) {
        return stack(state, null);
    }

    private static ItemStack stack(IBlockState state, BlockMatcher matcher) {
        StructureMaterialAggregator.Ingredient material =
                StructureMaterialAggregator.resolve(state, matcher == null ? null : matcher.placementNbt());
        if (material == null) {
            return ItemStack.EMPTY;
        }
        return material.isFluid() ? FluidUtil.getFilledBucket(material.fluid()) : material.item();
    }

    public static final class ItemStackKey {
        private final ItemStack stack;

        public ItemStackKey(ItemStack item) {
            stack = item.copy();
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ItemStackKey k)) {
                return false;
            }
            return ItemStack.areItemsEqual(stack, k.stack) && ItemStack.areItemStackTagsEqual(stack, k.stack);
        }

        @Override
        public int hashCode() {
            return Objects.hash(stack.getItem(), stack.getMetadata(), stack.getTagCompound());
        }
    }

    public static final class MaterialEntry {
        private final ItemStackKey key;
        private final Set<BlockMatcher> sources = new LinkedHashSet<>();
        private final Set<IBlockState> states = new LinkedHashSet<>();
        private int count, variants;
        private boolean controller;

        MaterialEntry(ItemStackKey key) {
            this.key = key;
        }

        public ItemStackKey getKey() {
            return key;
        }

        public ItemStack getStack() {
            return key.stack.copy();
        }

        public int getCount() {
            return count;
        }

        public boolean isController() {
            return controller;
        }

        public int getVariantCount() {
            return variants;
        }

        public boolean isReplaceable() {
            return variants > 1;
        }

        public Set<BlockMatcher> getSourceInfos() {
            return Collections.unmodifiableSet(sources);
        }

        public Set<IBlockState> getCurrentStates() {
            return Collections.unmodifiableSet(states);
        }
    }

    public static List<MaterialEntry> aggregatePreviewMaterials(
            Reference2IntOpenHashMap<BlockMatcher> counts,
            long tick,
            World world,
            BlockPos origin,
            BlockMatcher controller) {
        Map<ItemStackKey, MaterialEntry> totals = new HashMap<>();
        counts.reference2IntEntrySet().forEach(row -> {
            BlockMatcher source = row.getKey();
            IBlockState state = sample(source, tick);
            ItemStack item = stack(state, source);
            if (item.isEmpty()) {
                return;
            }
            MaterialEntry entry = totals.computeIfAbsent(new ItemStackKey(item), MaterialEntry::new);
            entry.sources.add(source);
            entry.states.add(state);
            entry.controller |= source == controller;
            entry.count += row.getIntValue();
            entry.variants = Math.max(entry.variants, variants(source).size());
        });
        List<MaterialEntry> sorted = new ArrayList<>(totals.values());
        sorted.sort(Comparator.comparing(MaterialEntry::isController)
                .reversed()
                .thenComparing(Comparator.comparingInt(MaterialEntry::getCount).reversed())
                .thenComparing(e -> e.key.stack.serializeNBT().toString()));
        return sorted;
    }
}
