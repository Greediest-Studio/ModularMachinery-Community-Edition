package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.EnvironmentJeiAdapters;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.compat.nuclearcraft.ScrubberResourceType;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

public final class NuclearCraftJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation TEX_RAD =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/overlay_radiationprovider.png");
    private static final SlotLayout RAD_LAYOUT = SlotLayout.simple(16, 8, 0);

    @Desugar
    public record RadiationIngredient(double amount, int chunkRange, boolean scrubber) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        IIngredientRenderer<RadiationIngredient> renderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_RAD,
                ing -> {
                    String amountText = ing.scrubber()
                            ? I18n.format("jei.tooltip.mmceu.scrubber_special")
                            : BigDecimal.valueOf(ing.amount()).stripTrailingZeros().toPlainString();
                    return Arrays.asList(
                            EnvironmentJeiAdapters.formatPair(I18n.format("jei.tooltip.mmceu.radiation"), amountText),
                            EnvironmentJeiAdapters.formatPair(
                                    I18n.format("jei.tooltip.mmceu.chunk_range"), Integer.toString(ing.chunkRange())));
                });

        registry.register(new JeiResourceAdapter<RadiationIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return CompatResourceTypes.RADIATION.id();
            }

            @Override
            public Class<RadiationIngredient> ingredientClass() {
                return RadiationIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return RAD_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<RadiationIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof MultiChunkResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new RadiationIngredient(cost.amount, cost.chunkRange, false)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        RadiationIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("radiation", r -> "Radiation"),
                        renderer);
            }

            @Override
            public IIngredientRenderer<RadiationIngredient> rendererFor(
                    @Nullable RecipeJeiEntry<RadiationIngredient> entry) {
                return renderer;
            }
        });

        registry.register(new JeiResourceAdapter<RadiationIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return ScrubberResourceType.INSTANCE.id();
            }

            @Override
            public Class<RadiationIngredient> ingredientClass() {
                return RadiationIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return RAD_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<RadiationIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof ScrubberResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new RadiationIngredient(0.0D, cost.chunkRange, true)));
            }

            @Override
            public IIngredientRenderer<RadiationIngredient> rendererFor(
                    @Nullable RecipeJeiEntry<RadiationIngredient> entry) {
                return renderer;
            }
        });
    }
}
