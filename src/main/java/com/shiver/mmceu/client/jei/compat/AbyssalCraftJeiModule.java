package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.EnvironmentJeiAdapters;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import java.util.Collections;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

public final class AbyssalCraftJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation TEX_PE =
            new ResourceLocation("abyssalcraft", "textures/items/necronomicon.png");
    private static final SlotLayout PE_LAYOUT = SlotLayout.simple(16, 8, 0);

    @Desugar
    public record PotentialEnergyIngredient(float amount) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        IIngredientRenderer<PotentialEnergyIngredient> renderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_PE,
                ing -> Collections.singletonList(EnvironmentJeiAdapters.formatPair(
                        I18n.format("jei.tooltip.mmceu.potential_energy"), Float.toString(ing.amount()))));
        registry.register(JeiMagicWidgets.magicAdapter(
                "potential_energy",
                PotentialEnergyIngredient.class,
                PE_LAYOUT,
                "potential_energy",
                ing -> Float.toString(ing.amount()),
                renderer,
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    float val = (float) ((double) cost.amount() / (double) CompatResourceTypes.POTENTIAL_ENERGY.scale);
                    return new PotentialEnergyIngredient(val);
                }));
    }
}
