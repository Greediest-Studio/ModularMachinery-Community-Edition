package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import java.util.Arrays;

/** Each slot contributes once. Ore aliases, tags and wildcards all spend the same primitive balances. */
public final class ItemLedger extends BaseLedger<Integer, ItemRequirementStack> {
    private final Int2LongOpenHashMap totals = new Int2LongOpenHashMap();
    private int[] keys = new int[16];
    private int[] sourceIds = new int[16], slots = new int[16];
    private int sourceCount;
    private long[] amounts = new long[16];
    private NBTTagCompound[] tags = new NBTTagCompound[16];
    private int size;

    private void ensure(int length) {
        if (length <= keys.length) return;
        int capacity = Math.max(length, keys.length * 2);
        keys = Arrays.copyOf(keys, capacity);
        sourceIds = Arrays.copyOf(sourceIds, capacity);
        slots = Arrays.copyOf(slots, capacity);
        amounts = Arrays.copyOf(amounts, capacity);
        tags = Arrays.copyOf(tags, capacity);
    }

    void beginSource() { sourceCount++; }

    void add(ItemStack stack, int slot) {
        if (stack.isEmpty()) return;
        ensure(size + 1);
        int key = FlatItemStorage.key(stack.getItem(), stack.getMetadata());
        keys[size] = key;
        slots[size] = slot;
        sourceIds[size] = sourceCount - 1;
        amounts[size] = stack.getCount();
        tags[size++] = StackTags.copy(stack.getTagCompound());
        totals.addTo(key, stack.getCount());
    }

    @Override
    public void clear() {
        super.clear();
        totals.clear();
        Arrays.fill(tags, 0, size, null);
        size = 0;
        sourceCount = 0;
    }

    @Override public boolean isEmpty() { return totals.isEmpty(); }

    public int entryCount() { return size; }
    public int keyAt(int index) { return keys[index]; }
    public long amountAt(int index) { return amounts[index]; }
    public int sourceAt(int index) { return sourceIds[index]; }
    public int slotAt(int index) { return slots[index]; }
    public boolean accepts(int index, ItemRequirementStack cost) { return cost.matches(keys[index], tags[index]); }

    @Override public long available(Integer key) { return available(key.intValue()); }

    public long available(int key) {
        if ((key & 0xffff) != OreDictionary.WILDCARD_VALUE) return totals.get(key);
        long sum = 0;
        for (int i = 0; i < size; i++) {
            if ((keys[i] >>> 16) == (key >>> 16)) sum += amounts[i];
        }
        return sum;
    }

    public long available(ItemRequirementStack cost) {
        if (cost.isExact() && !cost.hasTag()) return totals.get(FlatItemStorage.key(cost.item(), cost.meta()));
        long sum = 0;
        for (int i = 0; i < size; i++) {
            if (amounts[i] != 0 && cost.matches(keys[i], tags[i])) sum += amounts[i];
        }
        return sum;
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Integer, ItemRequirementStack> scratch) {
        if (scratch == this) return;
        ItemLedger other = (ItemLedger) scratch;
        copySourcesTo(other);
        other.ensure(size);
        other.size = size;
        other.sourceCount = sourceCount;
        System.arraycopy(sourceIds, 0, other.sourceIds, 0, size);
        System.arraycopy(slots, 0, other.slots, 0, size);
        System.arraycopy(keys, 0, other.keys, 0, size);
        System.arraycopy(tags, 0, other.tags, 0, size);
        System.arraycopy(amounts, 0, other.amounts, 0, size);
        other.totals.putAll(totals);
    }

    @Override
    public boolean tryDeduct(ItemRequirementStack cost, int parallel) {
        long needed = ResourceAmounts.required(cost.amount(), parallel);
        if (needed < 0 || needed > available(cost)) return false;
        for (int i = 0; i < size && needed > 0; i++) {
            if (amounts[i] == 0 || !cost.matches(keys[i], tags[i])) continue;
            long used = Math.min(needed, amounts[i]);
            amounts[i] -= used;
            needed -= used;
            long left = totals.get(keys[i]) - used;
            if (left == 0) totals.remove(keys[i]);
            else totals.put(keys[i], left);
        }
        return true;
    }
}
