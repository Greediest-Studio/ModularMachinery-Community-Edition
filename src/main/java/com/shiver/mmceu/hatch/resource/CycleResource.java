package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.TransactionLog;
import net.minecraft.nbt.NBTTagCompound;

/** Credits use exact recipe keys in memory. Only saved executions need the NBT representation. */
public interface CycleResource<H, S extends RecipeStack<S>> {
    interface Debits {
        void add(int slot, RecipeStack<?> key, int count);
    }

    void debits(H handler, TransactionLog tx, Debits out);

    NBTTagCompound writeKey(S key);

    S readKey(NBTTagCompound tag);

    int restore(H handler, int slot, S product, int amount, TransactionLog tx);
}
