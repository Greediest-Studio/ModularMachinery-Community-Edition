package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.embers.EmberResourceType;
import com.shiver.mmceu.compat.embers.EmbersTier;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class EmbersJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation TEX_RECIPES_UI =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/recipes_ui.png");
    private static final SlotLayout EMBER_LAYOUT = SlotLayout.of(5, 102, 4, 4, 4, 200);

    @Desugar
    public record EmberIngredient(double amount, EmbersTier minTier) {}

    @Override
    public void register(JeiResourceRegistry registry) {
        EmberRenderer renderer = new EmberRenderer();
        registry.register(new JeiResourceAdapter<EmberIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return EmberResourceType.INSTANCE.id();
            }

            @Override
            public Class<EmberIngredient> ingredientClass() {
                return EmberIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return EMBER_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<EmberIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof EmberResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new EmberIngredient(cost.ember, cost.minTier)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        EmberIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("ember", e -> "Ember"),
                        renderer);
            }

            @Override
            public IIngredientRenderer<EmberIngredient> rendererFor(@Nullable RecipeJeiEntry<EmberIngredient> entry) {
                return renderer;
            }
        });
    }

    private static final class EmberRenderer implements IIngredientRenderer<EmberIngredient> {
        @Override
        public void render(Minecraft mc, int x, int y, @Nullable EmberIngredient ingredient) {
            if (ingredient == null) {
                return;
            }
            int max = Math.max(800, ingredient.minTier().maxStorage);
            float ratio = Math.max(0.0F, Math.min(1.0F, (float) (ingredient.amount() / max)));
            int barHeight = Math.max(ingredient.amount() > 0 ? 1 : 0, Math.round(ratio * 100.0F));
            int uAnim = 16 + (int) ((System.currentTimeMillis() / 16L) % 87L);

            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();
            GlStateManager.enableAlpha();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 0.7F);
            mc.getTextureManager().bindTexture(TEX_RECIPES_UI);
            Gui.drawModalRectWithCustomSizedTexture(x, y, 8, 0, 5, 102, 256.0F, 256.0F);
            Gui.drawModalRectWithCustomSizedTexture(x + 1, y + 1, 13, 0, 3, 100, 256.0F, 256.0F);
            if (barHeight > 0) {
                Gui.drawModalRectWithCustomSizedTexture(
                        x + 1, y + 1 + (100 - barHeight), uAnim, 100 - barHeight, 3, barHeight, 256.0F, 256.0F);
            }
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft mc, EmberIngredient ingredient, ITooltipFlag flag) {
            if (ingredient.amount() <= 0.0D) {
                return Collections.emptyList();
            }
            String formatted =
                    BigDecimal.valueOf(ingredient.amount()).stripTrailingZeros().toPlainString();
            ResourceLocation hatchKey = new ResourceLocation(
                    MMCEUConstants.MODID, ingredient.minTier().hatchId());
            String hatchName = Block.REGISTRY.containsKey(hatchKey)
                    ? new ItemStack(Block.REGISTRY.getObject(hatchKey)).getDisplayName()
                    : I18n.format("tile.mmceu." + ingredient.minTier().hatchId() + ".name");
            return Arrays.asList(
                    I18n.format("tooltips.mmceu.ember_amount", formatted),
                    I18n.format("tooltips.mmceu.ember_minimum_hatch", hatchName));
        }
    }
}
