package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.CycleResource;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;

/** A recipe owns its credits, even if several simultaneous recipes use the same assembly.
 * A trial ledger is published only after all physical transfers have committed. */
@SuppressWarnings({"rawtypes", "unchecked"})
final class CycleLedger {
    private static final class Credit {
        final long position;
        final ResourceType type;
        final int slot;
        final RecipeStack key;
        final long left;

        Credit(long position, ResourceType type, int slot, RecipeStack key, long left) {
            this.position = position;
            this.type = type;
            this.slot = slot;
            this.key = key;
            this.left = left;
        }
    }

    private List<Credit> credits;
    private boolean captured;
    private boolean shared;

    CycleLedger(CycleLedger previous) {
        shared = previous != null && !previous.credits.isEmpty();
        credits = shared ? previous.credits : new ArrayList<>();
    }

    // Immutable keys and unchanged credits can be shared across a trial. Replace
    // individual balances on first write so a rejected output leaves its recipe intact.
    private void update(int index, Credit c, long amount) {
        writable();
        credits.set(index, new Credit(c.position, c.type, c.slot, c.key, amount));
    }

    private void writable() {
        if (shared) {
            credits = new ArrayList<>(credits);
            shared = false;
        }
    }

    static CycleLedger begin(RecipeInventory.Scope scope, CycleLedger previous) {
        return scope.cycles.isEmpty() ? null : new CycleLedger(previous);
    }

    private void credit(long pos, ResourceType type, int slot, RecipeStack key, long amount) {
        if (amount <= 0) {
            return;
        }
        for (int i = 0; i < credits.size(); i++) {
            Credit c = credits.get(i);
            if (c.position == pos && c.slot == slot && c.type == type && c.key.sameKey(key)) {
                update(i, c, ResourceAmounts.add(c.left, amount));
                return;
            }
        }
        writable();
        credits.add(new Credit(pos, type, slot, key, amount));
    }

    private void capture(RecipeInventory.Scope scope, TransactionLog tx) {
        if (captured) {
            return;
        }
        captured = true;
        for (RecipeInventory.Source source : scope.cycles) {
            var type = scope.registry.getByOrdinal(source.ordinal);
            if (type instanceof CycleResource resource) {
                resource.debits(
                        source.handler,
                        tx,
                        (slot, key, amount) -> credit(source.cyclePosition.toLong(), type, slot, key, amount));
            }
        }
    }

    /** Inputs precede outputs in the compiled buckets. Read the native plans before restoring any tank. */
    long route(
            RecipeInventory.Scope scope,
            int ordinal,
            String selector,
            RecipeStack product,
            long amount,
            TransactionLog tx) {
        capture(scope, tx);
        var type = scope.registry.getByOrdinal(ordinal);
        if (!(type instanceof CycleResource resource) || credits.isEmpty()) {
            return amount;
        }
        List<Object> selected = scope.handlers(ordinal, true, selector);
        for (RecipeInventory.Source source : scope.cycles) {
            if (source.ordinal != ordinal || !selected.contains(source.handler)) {
                continue;
            }
            for (int i = 0; i < credits.size(); i++) {
                Credit c = credits.get(i);
                if (c.left == 0
                        || c.position != source.cyclePosition.toLong()
                        || c.type != type
                        || !c.key.sameKey(product)) {
                    continue;
                }
                int request = (int) Math.min(Integer.MAX_VALUE, Math.min(amount, c.left));
                int moved = resource.restore(source.handler, c.slot, product, request, tx);
                if (moved == 0) {
                    continue;
                }
                update(i, c, c.left - moved);
                amount -= moved;
                if (amount == 0) {
                    return 0;
                }
            }
        }
        return amount;
    }

    static CycleLedger commit(RecipeInventory.Scope scope, TransactionLog tx, CycleLedger trial, CycleLedger previous) {
        if (trial != null) {
            trial.capture(scope, tx);
        }
        tx.commit();
        if (trial == null || trial.shared) {
            return previous;
        }
        trial.credits.removeIf(c -> c.left <= 0);
        return trial.credits.isEmpty() ? null : trial;
    }

    void save(NBTTagCompound data) {
        NBTTagList list = new NBTTagList();
        for (Credit c : credits) {
            if (c.left <= 0) {
                continue;
            }
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("Position", c.position);
            tag.setString("Resource", c.type.id().toString());
            tag.setInteger("Slot", c.slot);
            tag.setTag("Key", ((CycleResource) c.type).writeKey(c.key));
            tag.setLong("Amount", c.left);
            list.appendTag(tag);
        }
        if (!list.isEmpty()) {
            data.setTag("CycleCredits", list);
        }
    }

    static CycleLedger read(NBTTagCompound data, ResourceTypeRegistry types) {
        if (!data.hasKey("CycleCredits")) {
            return null;
        }
        NBTTagList list = data.getTagList("CycleCredits", 10);
        CycleLedger ledger = new CycleLedger(null);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            var type = types.getById(new ResourceLocation(tag.getString("Resource")));
            if (!(type instanceof CycleResource resource)) {
                continue;
            }
            RecipeStack key = resource.readKey(tag.getCompoundTag("Key"));
            if (key != null) {
                ledger.credit(tag.getLong("Position"), type, tag.getInteger("Slot"), key, tag.getLong("Amount"));
            }
        }
        return ledger;
    }
}
