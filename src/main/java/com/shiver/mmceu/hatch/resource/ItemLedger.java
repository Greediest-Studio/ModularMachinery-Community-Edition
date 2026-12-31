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
        if (!fuelCached) {
            for (int i = 0; i < size; i++) {
                burnTimeAt(i);
            }
            fuelCached = true;
        }
    }

    public boolean hasFuelCache() {
        return fuelCached;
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
    }

    @Override
    public boolean isEmpty() {
        return totals.isEmpty();
    }

    public int entryCount() {
        return size;
    }

    public int keyAt(int index) {
        return keys[index];
    }

    public long amountAt(int index) {
        return amounts[index];
    }

    public int sourceAt(int index) {
        return sourceIds[index];
    }

    public int slotAt(int index) {
        return slots[index];
    }

    public boolean accepts(int index, ItemRequirementStack cost) {
        return cost.isFuel() ? burnTimeAt(index) > 0 : cost.matches(keys[index], tags[index]);
    }

    @Override
    public long available(Integer key) {
        return available(key.intValue());
    }

    public long available(int key) {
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
        copySourcesTo(other);
        other.ensure(size);
        other.size = size;
        other.fuelCached = fuelCached;
        other.sourceCount = sourceCount;
        System.arraycopy(sourceIds, 0, other.sourceIds, 0, size);
        System.arraycopy(slots, 0, other.slots, 0, size);
        System.arraycopy(keys, 0, other.keys, 0, size);
        System.arraycopy(tags, 0, other.tags, 0, size);
        System.arraycopy(amounts, 0, other.amounts, 0, size);
        System.arraycopy(burnTimes, 0, other.burnTimes, 0, size);
        other.totals.putAll(totals);
    }

    @Override
    public boolean tryDeduct(ItemRequirementStack cost, int parallel) {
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
