package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import java.util.Collections;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import thecodex6824.thaumicaugmentation.api.TAItems;

public final class ThaumicAugJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record Impetus(int amount) {}

    private static final SlotLayout IMPETUS_LAYOUT = SlotLayout.simple(16, 1, 0);

    @Override
    public void register(JeiResourceRegistry registry) {
        IIngredientRenderer<Impetus> renderer = JeiMagicWidgets.itemRenderer(
                () -> new ItemStack(TAItems.AUGMENT_CASTER_RIFT_ENERGY_STORAGE, 1, 0),
                i -> Collections.singletonList(I18n.format("info.modularmachinery.impetus", i.amount())));

        registry.register(JeiMagicWidgets.magicAdapter(
                "impetus", Impetus.class, IMPETUS_LAYOUT, "impetus", i -> "Impetus", renderer, req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    return new Impetus(RecipeJeiEntry.clampInt(cost.amount()));
                }));
    }
}
