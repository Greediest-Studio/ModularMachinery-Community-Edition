package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.RecipeLayoutHelper;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import java.awt.Color;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawableStatic;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;

public final class BotaniaJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record Mana(int manaAmount, boolean perTick) {}

    private static final SlotLayout MANA_LAYOUT = SlotLayout.of(5, 63, 4, 4, 1, 900);

    @Override
    public void register(JeiResourceRegistry registry) {
        registry.register(JeiMagicWidgets.magicAdapter(
                "mana", Mana.class, MANA_LAYOUT, "mana", m -> "Mana", new ManaRenderer(), req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    return new Mana(RecipeJeiEntry.clampInt(cost.amount()), req.perTick);
                }));
    }

    private static final class ManaRenderer implements IIngredientRenderer<Mana> {
        private IDrawableStatic manaBar;
        private IDrawableStatic manaBarFilled;

        @Override
        public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Mana ingredient) {
            if (ingredient == null) {
                return;
            }
            if (manaBar == null) {
                manaBar = JeiMagicWidgets.guiHelper()
                        .drawableBuilder(RecipeLayoutHelper.LOCATION_WIDGETS, 0, 0, 5, 63)
                        .build();
                manaBarFilled = JeiMagicWidgets.guiHelper()
                        .drawableBuilder(RecipeLayoutHelper.LOCATION_WIDGETS, 5, 0, 3, 61)
                        .build();
            }

            GlStateManager.enableDepth();
            RenderHelper.enableGUIStandardItemLighting();

            GlStateManager.color(1F, 1F, 1F, 1F);
            manaBar.draw(minecraft, xPosition, yPosition);

            double scaleMax = ingredient.manaAmount() <= 100_000 ? 100_000.0 : 1_000_000.0;
            int manaPercentage = Math.max(0, (int) ((double) ingredient.manaAmount() / scaleMax * 61.0));
            if (manaPercentage == 0 && ingredient.manaAmount() > 0) {
                manaPercentage = 1;
            }

            manaBarFilled.draw(minecraft, xPosition + 1, yPosition + 1);

            GlStateManager.enableAlpha();
            int rgb = Color.HSBtoRGB(
                    0.55F, (float) Math.min(1F, Math.sin(System.currentTimeMillis() / 200D) * 0.5 + 1F), 1F);
            GL11.glColor4ub((byte) ((rgb >> 16) & 0xFF), (byte) ((rgb >> 8) & 0xFF), (byte) (rgb & 0xFF), (byte) 255);
            manaBarFilled.draw(
                    minecraft, xPosition + 1, yPosition + 1, MathHelper.clamp(61 - manaPercentage, 0, 61), 0, 0, 0);
            GL11.glColor4ub((byte) 255, (byte) 255, (byte) 255, (byte) 255);

            GlStateManager.disableAlpha();
            GlStateManager.disableBlend();
            RenderHelper.disableStandardItemLighting();
        }

        @Override
        public List<String> getTooltip(Minecraft minecraft, Mana ingredient, ITooltipFlag tooltipFlag) {
            if (ingredient.perTick()) {
                return Collections.singletonList(
                        I18n.format("tooltips.mmceu.mana_amount.tick", ingredient.manaAmount()));
            }
            return Collections.singletonList(I18n.format("tooltips.mmceu.mana_amount", ingredient.manaAmount()));
        }
    }
}
