package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import java.util.Arrays;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

public final class ItemLedger extends BaseLedger<Integer, ItemRequirementStack> {
    private final Int2LongOpenHashMap totals = new Int2LongOpenHashMap(4);
    private int[] keys = new int[4];
    private int[] sourceIds = new int[4], slots = new int[4];
    private int sourceCount;
    private long[] amounts = new long[4];
    private NBTTagCompound[] tags = new NBTTagCompound[4];
    private int[] burnTimes = new int[4];
    private boolean fuelCached;
    private int size;
    private ItemLedger shared;

    /** Local handlers precede the disjoint shared handlers. Never mutate the shared balance on a debit. */
    public void shareInputs(ItemLedger inputs) {
        if (inputs == this || inputs.shared != null) throw new IllegalArgumentException("Nested shared ledger");
        shared = inputs;
    }

    public ItemLedger sharedInputs() {
        return shared;
    }

    private void ensure(int length) {
        if (length <= keys.length) {
            return;
        }
        int capacity = Math.max(length, keys.length * 2);
        keys = Arrays.copyOf(keys, capacity);
        sourceIds = Arrays.copyOf(sourceIds, capacity);
        slots = Arrays.copyOf(slots, capacity);
        amounts = Arrays.copyOf(amounts, capacity);
        tags = Arrays.copyOf(tags, capacity);
        burnTimes = Arrays.copyOf(burnTimes, capacity);
    }

    void beginSource() {
        sourceCount++;
    }

    void add(ItemStack stack, int slot) {
        if (stack.isEmpty()) {
            return;
        }
        ensure(size + 1);
        int key = FlatItemStorage.key(stack.getItem(), stack.getMetadata());
        keys[size] = key;
        slots[size] = slot;
        sourceIds[size] = sourceCount - 1;
        amounts[size] = stack.getCount();
        fuelCached = false;
        burnTimes[size] = -1;
        tags[size++] = StackTags.copy(stack.getTagCompound());
        totals.addTo(key, stack.getCount());
    }

    // Forge may dispatch mod events. Resolve even non-fuels before sharing the snapshot with workers.
    public void freezeFuelCache() {
        if (shared != null) shared.freezeFuelCache();
        if (!fuelCached) {
            for (int i = 0; i < size; i++) {
                burnTimeAt(i);
            }
            fuelCached = true;
        }
    }

    public boolean hasFuelCache() {
        return fuelCached && (shared == null || shared.hasFuelCache());
    }

    private int burnTimeAt(int index) {
        int cached = burnTimes[index];
        if (cached >= 0) {
            return cached;
        }
        net.minecraft.item.Item item = net.minecraft.item.Item.getItemById(keys[index] >>> 16);
        if (item == null) {
            burnTimes[index] = 0;
            return 0;
        }
        ItemStack probe = new ItemStack(item, 1, keys[index] & 0xffff);
        if (tags[index] != null) {
            probe.setTagCompound(tags[index].copy());
        }
        int computed = ItemRequirementStack.burnTime(probe);
        burnTimes[index] = computed;
        return computed;
    }

    @Override
    public void clear() {
        super.clear();
        totals.clear();
        Arrays.fill(tags, 0, size, null);
        size = 0;
        sourceCount = 0;
        shared = null;
    }

    @Override
    public boolean isEmpty() {
        return totals.isEmpty() && (shared == null || shared.isEmpty());
    }

    public it.unimi.dsi.fastutil.ints.IntIterator localKeys() {
        return totals.keySet().iterator();
    }

    public int entryCount() {
        return size + (shared == null ? 0 : shared.size);
    }

    public int keyAt(int index) {
        return index < size ? keys[index] : shared.keys[index - size];
    }

    public long amountAt(int index) {
        return index < size ? amounts[index] : shared.amounts[index - size];
    }

    public int sourceAt(int index) {
        return index < size ? sourceIds[index] : sourceCount + shared.sourceIds[index - size];
    }

    public int slotAt(int index) {
        return index < size ? slots[index] : shared.slots[index - size];
    }

    public boolean accepts(int index, ItemRequirementStack cost) {
        if (index >= size) return shared.accepts(index - size, cost);
        return cost.isFuel() ? burnTimeAt(index) > 0 : cost.matches(keys[index], tags[index]);
    }

    @Override
    public long available(Integer key) {
        return available(key.intValue());
    }

    public long available(int key) {
        return localAmount(key) + (shared == null ? 0 : shared.localAmount(key));
    }

    private long localAmount(int key) {
        if ((key & 0xffff) != OreDictionary.WILDCARD_VALUE) {
            return totals.get(key);
        }
        long sum = 0;
        for (int i = 0; i < size; i++) {
            if ((keys[i] >>> 16) == (key >>> 16)) {
                sum += amounts[i];
            }
        }
        return sum;
    }

    public long available(ItemRequirementStack cost) {
        long own = localAmount(cost);
        return shared == null ? own : ResourceAmounts.add(own, shared.localAmount(cost));
    }

    private long localAmount(ItemRequirementStack cost) {
        if (cost.isFuel()) {
            long totalBurn = 0;
            for (int i = 0; i < size; i++) {
                if (amounts[i] == 0) {
                    continue;
                }
                int burn = burnTimeAt(i);
                if (burn <= 0) {
                    continue;
                }
                long add = amounts[i] > Long.MAX_VALUE / burn ? Long.MAX_VALUE : amounts[i] * burn;
                totalBurn = ResourceAmounts.add(totalBurn, add);
            }
            return totalBurn;
        }
        if (cost.isExact() && !cost.hasTag()) {
            return totals.get(FlatItemStorage.key(cost.item(), cost.meta()));
        }
        long sum = 0;
        for (int i = 0; i < size; i++) {
            if (amounts[i] != 0 && cost.matches(keys[i], tags[i])) {
                sum += amounts[i];
            }
        }
        return sum;
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Integer, ItemRequirementStack> scratch) {
        if (scratch == this) {
            return;
        }
        ItemLedger other = (ItemLedger) scratch;
        copyLocalTo(other);
        if (shared != null) other.append(shared);
    }

    /** Copies only the local entries. The inventory attaches the same frozen shared ledger to every group. */
    public void copyLocalTo(ItemLedger other) {
        if (other == this) return;
        copySourcesTo(other);
        other.fuelCached = fuelCached;
        other.append(this);
    }

    private void append(ItemLedger source) {
        int count = source.size;
        ensure(size + count);
        System.arraycopy(source.slots, 0, slots, size, count);
        System.arraycopy(source.keys, 0, keys, size, count);
        System.arraycopy(source.tags, 0, tags, size, count);
        System.arraycopy(source.amounts, 0, amounts, size, count);
        System.arraycopy(source.burnTimes, 0, burnTimes, size, count);
        if (sourceCount == 0) {
            System.arraycopy(source.sourceIds, 0, sourceIds, size, count);
        } else {
            for (int i = 0; i < count; i++) sourceIds[size + i] = sourceCount + source.sourceIds[i];
        }
        for (var entries = source.totals.int2LongEntrySet().fastIterator(); entries.hasNext(); ) {
            var entry = entries.next();
            totals.addTo(entry.getIntKey(), entry.getLongValue());
        }
        size += count;
        sourceCount += source.sourceCount;
        fuelCached &= source.fuelCached;
    }

    /** Undo a failed or successful probe against the same source, keeping the slot layout and tags. */
    public void restoreAmounts(ItemLedger source) {
        for (int i = 0; i < size; i++) {
            long original = source.amountAt(i);
            if (original != amounts[i]) {
                totals.addTo(keys[i], original - amounts[i]);
                amounts[i] = original;
            }
        }
    }

    @Override
    public boolean tryDeduct(ItemRequirementStack cost, int parallel) {
        if (shared != null) {
            append(shared);
            shared = null;
        }
        if (cost.isFuel()) {
            long neededBurn = ResourceAmounts.required(cost.amount(), parallel);
            if (neededBurn < 0 || neededBurn > available(cost)) {
                return false;
            }
            for (int i = 0; i < size && neededBurn > 0; i++) {
                if (amounts[i] == 0) {
                    continue;
                }
                int burn = burnTimeAt(i);
                if (burn <= 0) {
                    continue;
                }
                long maxItems = neededBurn / burn + (neededBurn % burn == 0 ? 0 : 1);
                long used = Math.min(amounts[i], maxItems);
                amounts[i] -= used;
                long provided = used > Long.MAX_VALUE / burn ? Long.MAX_VALUE : used * burn;
                neededBurn = Math.max(0L, neededBurn - provided);
                long left = totals.get(keys[i]) - used;
                if (left == 0) {
                    totals.remove(keys[i]);
                } else {
                    totals.put(keys[i], left);
                }
            }
            return neededBurn <= 0;
        }
        long needed = ResourceAmounts.required(cost.amount(), parallel);
        if (needed < 0 || needed > available(cost)) {
            return false;
        }
        for (int i = 0; i < size && needed > 0; i++) {
            if (amounts[i] == 0 || !cost.matches(keys[i], tags[i])) {
                continue;
            }
            long used = Math.min(needed, amounts[i]);
            amounts[i] -= used;
            needed -= used;
            long left = totals.get(keys[i]) - used;
            if (left == 0) {
                totals.remove(keys[i]);
            } else {
                totals.put(keys[i], left);
            }
        }
        return true;
    }
}
