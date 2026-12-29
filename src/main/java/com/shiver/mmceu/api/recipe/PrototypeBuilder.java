package com.shiver.mmceu.api.recipe;

import java.util.function.Consumer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public interface PrototypeBuilder {
    PrototypeBuilder recipeId(ResourceLocation id);

    PrototypeBuilder sourceMod(String mod);

    PrototypeBuilder duration(int ticks);

    PrototypeBuilder energyTotal(long amount);

    PrototypeBuilder energyPerTick(long amount);

    PrototypeBuilder add(RecipeRequirement<?, ?, ?> requirement);

    default void secondary(RecipeRequirement<?, ?, ?> requirement, double chance) {
        add(requirement);
    }

    /** Pure data initializer for a new execution. It cannot change the match or supply inputs. */
    default void initialData(Consumer<NBTTagCompound> initializer) {
        throw new UnsupportedOperationException();
    }

    void skip();
}
