package com.shiver.mmceu.recipe.adapter;

import net.minecraft.item.ItemStack;

import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/** The central catalyst is a consumed core. Tier -1 selects a source without tier separation. */
public final class ParameterizedFusionSource<R> extends TabularMachineSource<R> {
    public ParameterizedFusionSource(String id, int tier, Supplier<? extends Collection<R>> recipes,
                                     ToIntFunction<R> level, Function<R, ItemStack> core, String coreSelector,
                                     BiConsumer<R, Row> injectors, Function<R, ItemStack> product,
                                     ToLongFunction<R> total, ToIntFunction<R> duration) {
        super(id, recipes, (raw, out) -> {
            if (tier >= 0 && level.applyAsInt(raw) != tier) return;
            out.input(core.apply(raw), coreSelector);
            injectors.accept(raw, out);
            out.output(product.apply(raw)).duration(duration.applyAsInt(raw)).energyTotal(total.applyAsLong(raw));
        });
    }
}
