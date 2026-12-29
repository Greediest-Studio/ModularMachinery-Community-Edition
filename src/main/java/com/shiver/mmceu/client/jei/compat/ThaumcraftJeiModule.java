package com.shiver.mmceu.client.jei.compat;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.FlowJeiPlugin;
import com.shiver.mmceu.client.jei.JeiNumberFormat;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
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
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.ResourceLocation;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

public final class ThaumcraftJeiModule implements JeiResourceRegistry.Module {
    private static final ResourceLocation ASPECT_ID = new ResourceLocation(MMCEUConstants.MODID, "aspect");
    private static final SlotLayout ASPECT_LAYOUT = SlotLayout.simple(16, 4, 0);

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
            JeiMagicWidgets.drawCornerAmount(
                    getFontRenderer(minecraft, ingredient),
                    String.valueOf(ingredient.getAmount(aspect)),
                    xPosition,
                    yPosition);

            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft minecraft, AspectList ingredient, ITooltipFlag tooltipFlag) {
            if (ingredient.getAspects().length > 0 && ingredient.getAspects()[0] != null) {
                return Collections.singletonList(ingredient.getAspects()[0].getName());
            }
            return Collections.emptyList();
        }
    }
}
