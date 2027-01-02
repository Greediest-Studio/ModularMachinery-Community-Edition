package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeLayoutHelper;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.sereneseasons.SeasonName;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.ResourceLocation;

public final class SereneSeasonsJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation TEX_SEASON =
            new ResourceLocation(MMCEUConstants.MODID, "textures/blocks/overlay_season_detector_hatch.png");
    private static final SlotLayout SEASON_LAYOUT =
            new SlotLayout(18, 18, 1, 1, 0, 0, 450, count -> 1, () -> RecipeLayoutHelper.PART_INVENTORY_CELL);

    @Desugar
    public record SeasonIngredient(SeasonName season) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        registry.register(JeiMagicWidgets.magicAdapter(
                "season",
                SeasonIngredient.class,
                SEASON_LAYOUT,
                "season",
                s -> s.season().key(),
                new SeasonRenderer(),
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    return new SeasonIngredient(SeasonName.parse(cost.variant));
                }));
    }

    private static final class SeasonRenderer implements IIngredientRenderer<SeasonIngredient> {
        @Override
        public void render(Minecraft mc, int x, int y, @Nullable SeasonIngredient ingredient) {
            if (ingredient == null) {
                return;
            }
            int u;
            int v;
            switch (ingredient.season()) {
                case SPRING -> {
                    u = 2;
                    v = 2;
                }
                case SUMMER -> {
                    u = 9;
                    v = 2;
                }
                case AUTUMN -> {
                    u = 9;
                    v = 9;
                }
                case WINTER -> {
                    u = 2;
                    v = 9;
                }
                default -> {
                    u = 2;
                    v = 2;
                }
            }
            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            mc.getTextureManager().bindTexture(TEX_SEASON);
            Gui.drawScaledCustomSizeModalRect(x + 3, y + 3, u, v, 5, 5, 10, 10, 16.0F, 16.0F);
            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft mc, SeasonIngredient ingredient, ITooltipFlag flag) {
            String localizedSeason =
                    I18n.format("season.mmceu." + ingredient.season().key());
            return Collections.singletonList(I18n.format("jei.mmceu.season.required", localizedSeason));
        }
    }
}
