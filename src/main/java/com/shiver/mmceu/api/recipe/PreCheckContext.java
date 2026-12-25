package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.resource.ResourceType;
import java.util.List;
import net.minecraft.util.ResourceLocation;

public interface PreCheckContext {
    ConditionContext conditions();

    default MachineHandle machine() {
        return null;
    }

    default ResourceType<?, ?, ?> resource(ResourceLocation id) {
        throw new UnsupportedOperationException();
    }

    default <H> List<H> inputs(ResourceType<?, ?, H> type, String tag) {
        throw new UnsupportedOperationException();
    }

    default void require(RecipeRequirement<?, ?, ?> line) {
        throw new UnsupportedOperationException();
    }

    int groupId();

    default void recipeData(net.minecraft.nbt.NBTTagCompound data) {
        throw new UnsupportedOperationException();
    }

    void cancel(String reasonKey);

    default void addDuration(double ticks) {
        throw new UnsupportedOperationException();
    }

    default void limitParallelism(int limit) {
        throw new UnsupportedOperationException();
    }

    default void adjust(ResourceType<?, ?, ?> type, boolean input, double add, double chanceAdd, double chanceScale) {
        throw new UnsupportedOperationException();
    }

    String cancellation();

    <H> void supply(ResourceType<?, ?, H> type, String selector, H source);

    void multiply(ResourceType<?, ?, ?> type, double input, double output, double duration);

    boolean inputsMutated();

    boolean modifiersMutated();
}
