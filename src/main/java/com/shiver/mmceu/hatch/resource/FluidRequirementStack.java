package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.nbt.NbtMatcher;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

public final class FluidRequirementStack implements com.shiver.mmceu.api.recipe.RecipeStack<FluidRequirementStack> {
    private final Fluid fluid;
    private final NBTTagCompound tag;
    private final long amount;

    public FluidRequirementStack(Fluid fluid, long amount) {
        this(fluid, null, amount);
    }

    public FluidRequirementStack(Fluid fluid, @Nullable NBTTagCompound tag, long amount) {
        this.fluid = Objects.requireNonNull(fluid);
        this.tag = StackTags.copy(tag);
        this.amount = ResourceAmounts.nonNegative(amount);
    }

    public Fluid fluid() {
        return fluid;
    }

    @Nullable
    public NBTTagCompound tag() {
        return StackTags.copy(tag);
    }

    public long amount() {
        return amount;
    }

    @Override
    public boolean sameKey(FluidRequirementStack other) {
        return fluid == other.fluid && Objects.equals(tag, other.tag);
    }

    @Override
    public FluidRequirementStack withAmount(long count) {
        return new FluidRequirementStack(fluid, tag, count);
    }

    boolean matches(NBTTagCompound other) {
        return tag == null ? other == null : NbtMatcher.match(tag, other);
    }

    FluidStack stack(int size) {
        return new FluidStack(fluid, size, tag);
    }
}
