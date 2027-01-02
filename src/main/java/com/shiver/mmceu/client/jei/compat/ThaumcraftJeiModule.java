package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.EnvironmentJeiAdapters;
import com.shiver.mmceu.client.jei.FlowJeiPlugin;
import com.shiver.mmceu.client.jei.JeiNumberFormat;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawableStatic;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextFormatting;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

public final class ThaumcraftJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation ASPECT_ID = new ResourceLocation(MMCEUConstants.MODID, "aspect");
    private static final ResourceLocation TEX_VIS =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/jei_vis.png");
    private static final ResourceLocation TEX_FLUX =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/jei_flux.png");
    private static final SlotLayout ASPECT_LAYOUT = SlotLayout.simple(16, 3, 60);
    private static final SlotLayout AURA_CHUNK_LAYOUT = SlotLayout.simple(16, 8, 0);

    @Desugar
    public record VisIngredient(double amount, int chunkRange) {}

    @Desugar
    public record FluxIngredient(double amount, int chunkRange) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        AspectRenderer fallbackRenderer = new AspectRenderer();
        registry.register(new JeiResourceAdapter<AspectList>() {
            @Override
            public ResourceLocation resourceId() {
                return ASPECT_ID;
            }

            @Override
            public Class<AspectList> ingredientClass() {
                return AspectList.class;
            }

            @Override
            public SlotLayout layout() {
                return ASPECT_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<AspectList> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof AspectResourceType.Cost cost)) {
                    return null;
                }
                AspectList list = new AspectList();
                list.add(cost.aspect, RecipeJeiEntry.clampCount(cost.amount()));
                return RecipeJeiEntry.simple(req, this, Collections.singletonList(list));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                if (JeiNumberFormat.isModLoaded("thaumicjei")) {
                    return;
                }
                reg.register(
                        AspectList.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper(
                                "aspect",
                                list -> list.getAspects().length > 0 && list.getAspects()[0] != null
                                        ? list.getAspects()[0].getName()
                                        : "Aspect"),
                        fallbackRenderer);
            }

            @Override
            @SuppressWarnings("deprecation")
            public IIngredientRenderer<AspectList> rendererFor(@Nullable RecipeJeiEntry<AspectList> entry) {
                if (FlowJeiPlugin.ingredientRegistry != null) {
                    IIngredientRenderer<AspectList> registered =
                            FlowJeiPlugin.ingredientRegistry.getIngredientRenderer(AspectList.class);
                    if (registered != null) {
                        return registered;
                    }
                }
                return fallbackRenderer;
            }
        });

        IIngredientRenderer<VisIngredient> visRenderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_VIS,
                ing -> Arrays.asList(
                        EnvironmentJeiAdapters.formatPair(
                                I18n.format("jei.tooltip.mmceu.vis"),
                                BigDecimal.valueOf(ing.amount())
                                        .stripTrailingZeros()
                                        .toPlainString()),
                        EnvironmentJeiAdapters.formatPair(
                                I18n.format("jei.tooltip.mmceu.chunk_range"), Integer.toString(ing.chunkRange()))));
        registry.register(new JeiResourceAdapter<VisIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return CompatResourceTypes.VIS.id();
            }

            @Override
            public Class<VisIngredient> ingredientClass() {
                return VisIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return AURA_CHUNK_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<VisIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof MultiChunkResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new VisIngredient(cost.amount, cost.chunkRange)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        VisIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("vis", v -> "Vis"),
                        visRenderer);
            }

            @Override
            public IIngredientRenderer<VisIngredient> rendererFor(@Nullable RecipeJeiEntry<VisIngredient> entry) {
                return visRenderer;
            }
        });

        IIngredientRenderer<FluxIngredient> fluxRenderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_FLUX,
                ing -> Arrays.asList(
                        TextFormatting.DARK_PURPLE + I18n.format("jei.tooltip.mmceu.flux") + " "
                                + TextFormatting.GRAY + ": " + TextFormatting.DARK_PURPLE
                                + BigDecimal.valueOf(ing.amount())
                                        .stripTrailingZeros()
                                        .toPlainString(),
                        TextFormatting.DARK_PURPLE + I18n.format("jei.tooltip.mmceu.chunk_range") + " "
                                + TextFormatting.GRAY + ": " + TextFormatting.DARK_PURPLE + ing.chunkRange()));
        registry.register(new JeiResourceAdapter<FluxIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return CompatResourceTypes.FLUX.id();
            }

            @Override
            public Class<FluxIngredient> ingredientClass() {
                return FluxIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return AURA_CHUNK_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<FluxIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof MultiChunkResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new FluxIngredient(cost.amount, cost.chunkRange)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        FluxIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("flux", f -> "Flux"),
                        fluxRenderer);
            }

            @Override
            public IIngredientRenderer<FluxIngredient> rendererFor(@Nullable RecipeJeiEntry<FluxIngredient> entry) {
                return fluxRenderer;
            }
        });
    }

    private static final class AspectRenderer implements IIngredientRenderer<AspectList> {
        private final Map<Aspect, IDrawableStatic> iconCache = new HashMap<>();

        @Override
        public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable AspectList ingredient) {
            if (ingredient == null || ingredient.getAspects().length == 0) {
                return;
            }
            Aspect aspect = ingredient.getAspects()[0];
            if (aspect == null) {
                return;
            }
            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();

            int color = aspect.getColor();
            GlStateManager.color(
                    ((color >> 16) & 0xFF) / 255.0F, ((color >> 8) & 0xFF) / 255.0F, (color & 0xFF) / 255.0F, 1.0F);

            iconCache
                    .computeIfAbsent(aspect, a -> JeiMagicWidgets.textureDrawable(a.getImage(), 16, 16))
                    .draw(minecraft, xPosition, yPosition);

            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            int amt = ingredient.getAmount(aspect);
            if (amt > 1) {
                JeiMagicWidgets.drawCornerAmount(
                        getFontRenderer(minecraft, ingredient), String.valueOf(amt), xPosition, yPosition);
            }

            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft minecraft, AspectList ingredient, ITooltipFlag tooltipFlag) {
            if (ingredient.getAspects().length > 0 && ingredient.getAspects()[0] != null) {
                Aspect aspect = ingredient.getAspects()[0];
                return Arrays.asList(
                        TextFormatting.AQUA + aspect.getName(), TextFormatting.GRAY + aspect.getLocalizedDescription());
            }
            return Collections.emptyList();
        }
    }
}
