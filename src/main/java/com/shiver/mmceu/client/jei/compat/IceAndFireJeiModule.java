package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.EnvironmentJeiAdapters;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.iceandfire.DragonBreathType;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawableStatic;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.ResourceLocation;

public final class IceAndFireJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation TEX_SKULL =
            new ResourceLocation("iceandfire", "textures/items/dragon_skull_fire.png");
    private static final SlotLayout DRAGON_LAYOUT = SlotLayout.simple(16, 8, 0);

    @Desugar
    public record DragonBreathIngredient(DragonBreathType type, int amount) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        registry.register(JeiMagicWidgets.magicAdapter(
                "dragon_breath",
                DragonBreathIngredient.class,
                DRAGON_LAYOUT,
                "dragon_breath",
                ing -> ing.type().getName(),
                new DragonBreathRenderer(),
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    return new DragonBreathIngredient(
                            DragonBreathType.parse(cost.variant), RecipeJeiEntry.clampInt(cost.amount()));
                }));
    }

    private static final class DragonBreathRenderer implements IIngredientRenderer<DragonBreathIngredient> {
        private IDrawableStatic icon;

        @Override
        public void render(Minecraft mc, int x, int y, @Nullable DragonBreathIngredient ingredient) {
            if (ingredient == null) {
                return;
            }
            if (icon == null) {
                icon = JeiMagicWidgets.textureDrawable(TEX_SKULL, 16, 16);
            }
            float r;
            float g;
            float b;
            switch (ingredient.type()) {
                case ICE -> {
                    r = 99 / 255.0F;
                    g = 253 / 255.0F;
                    b = 255 / 255.0F;
                }
                case LIGHTNING -> {
                    r = 140 / 255.0F;
                    g = 43 / 255.0F;
                    b = 253 / 255.0F;
                }
                default -> {
                    r = 229 / 255.0F;
                    g = 79 / 255.0F;
                    b = 6 / 255.0F;
                }
            }
            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();
            GlStateManager.color(r, g, b, 1.0F);
            icon.draw(mc, x, y);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft mc, DragonBreathIngredient ingredient, ITooltipFlag flag) {
            String typeName = I18n.format("dragon.type." + ingredient.type().getName());
            return Arrays.asList(
                    EnvironmentJeiAdapters.formatPair(I18n.format("jei.tooltip.mmceu.breath_type"), typeName),
                    EnvironmentJeiAdapters.formatPair(
                            I18n.format("jei.tooltip.mmceu.breath_amount"), Integer.toString(ingredient.amount())));
        }
    }
}
