package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.naturesaura.AuraResourceType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.ResourceLocation;

public final class NaturesAuraJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation TEX_RECIPES_UI =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/recipes_ui.png");
    private static final SlotLayout AURA_LAYOUT = SlotLayout.of(6, 80, 4, 10, 2, 200);
    private static final int BAR_REFERENCE_MAX = 166_666;

    @Desugar
    public record AuraIngredient(int perTick, boolean force) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        AuraRenderer renderer = new AuraRenderer();
        registry.register(new JeiResourceAdapter<AuraIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return AuraResourceType.INSTANCE.id();
            }

            @Override
            public Class<AuraIngredient> ingredientClass() {
                return AuraIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return AURA_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<AuraIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof AuraResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new AuraIngredient(cost.amount, cost.force)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        AuraIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("aura", a -> "Aura"),
                        renderer);
            }

            @Override
            public IIngredientRenderer<AuraIngredient> rendererFor(@Nullable RecipeJeiEntry<AuraIngredient> entry) {
                return renderer;
            }
        });
    }

    private static final class AuraRenderer implements IIngredientRenderer<AuraIngredient> {
        @Override
        public void render(Minecraft mc, int x, int y, @Nullable AuraIngredient ingredient) {
            if (ingredient == null) {
                return;
            }
            float ratio = Math.max(0.0F, Math.min(1.0F, (float) ingredient.perTick() / (float) BAR_REFERENCE_MAX));
            int filled = Math.max(ingredient.perTick() > 0 ? 1 : 0, Math.round(ratio * 80.0F));
            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();
            GlStateManager.enableAlpha();
            mc.getTextureManager().bindTexture(TEX_RECIPES_UI);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            Gui.drawModalRectWithCustomSizedTexture(x, y, 0, 104, 6, 80, 256.0F, 256.0F);
            if (filled > 0) {
                GlStateManager.color(0.3255F, 0.6275F, 0.0314F, 0.75F);
                Gui.drawModalRectWithCustomSizedTexture(
                        x, y + (80 - filled), 6, 104 + (80 - filled), 6, filled, 256.0F, 256.0F);
            }
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            if (ingredient.perTick() > BAR_REFERENCE_MAX) {
                mc.fontRenderer.drawString("+", x + 4, y - 1, 0x53A008);
            }
            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft mc, AuraIngredient ingredient, ITooltipFlag flag) {
            List<String> lines = new ArrayList<>();
            lines.add(I18n.format("tooltips.mmceu.aura_amount.tick", ingredient.perTick()));
            if (ingredient.force()) {
                lines.add(I18n.format("tooltips.mmceu.aura.force"));
            }
            return lines;
        }
    }
}
