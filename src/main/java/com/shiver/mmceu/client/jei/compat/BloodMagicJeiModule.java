package com.shiver.mmceu.client.jei.compat;

import WayofTime.bloodmagic.BloodMagic;
import WayofTime.bloodmagic.soul.EnumDemonWillType;
import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawableStatic;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.util.ResourceLocation;

public final class BloodMagicJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record LifeEssence(int amount, boolean perTick) {}

    @Desugar
    public record DemonWill(EnumDemonWillType willType, double amount) {}

    private static final SlotLayout LIFE_ESSENCE_LAYOUT = SlotLayout.simple(18, 1, 0);
    private static final SlotLayout WILL_LAYOUT = SlotLayout.simple(18, 2, 10);

    @Override
    public void register(JeiResourceRegistry registry) {
        IIngredientRenderer<LifeEssence> lifeRenderer = JeiMagicWidgets.textureRenderer(
                () -> new ResourceLocation(BloodMagic.MODID, "textures/items/weakbloodorb.png"),
                ingredient -> Arrays.asList(
                        I18n.format("info.modularmachinery.lifeessence"),
                        ingredient.amount()
                                + I18n.format(
                                        ingredient.perTick()
                                                ? "info.modularmachinery.lppertick"
                                                : "info.modularmachinery.lp")));

        registry.register(JeiMagicWidgets.magicAdapter(
                "life_essence",
                LifeEssence.class,
                LIFE_ESSENCE_LAYOUT,
                "lifeessence",
                i -> "Life Essence",
                lifeRenderer,
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    return new LifeEssence(RecipeJeiEntry.clampInt(cost.amount()), req.perTick);
                }));

        registry.register(JeiMagicWidgets.magicAdapter(
                "will",
                DemonWill.class,
                WILL_LAYOUT,
                "demonwill",
                i -> i.willType().getName(),
                new DemonWillRenderer(),
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    EnumDemonWillType willType = EnumDemonWillType.DEFAULT;
                    for (EnumDemonWillType t : EnumDemonWillType.values()) {
                        if (t.name.equalsIgnoreCase(cost.variant) || t.name().equalsIgnoreCase(cost.variant)) {
                            willType = t;
                            break;
                        }
                    }
                    double amount = cost.amount() / (double) MagicResourceType.of("will").scale;
                    return new DemonWill(willType, amount);
                }));
    }

    private static final class DemonWillRenderer implements IIngredientRenderer<DemonWill> {
        private final Map<EnumDemonWillType, IDrawableStatic> iconCache = new EnumMap<>(EnumDemonWillType.class);

        @Override
        public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable DemonWill ingredient) {
            if (ingredient == null || ingredient.willType() == null) {
                return;
            }
            GlStateManager.enableDepth();
            RenderHelper.enableGUIStandardItemLighting();

            IDrawableStatic icon = iconCache.computeIfAbsent(ingredient.willType(), type -> {
                String path = type != EnumDemonWillType.DEFAULT
                        ? "textures/items/soulgemgrand_" + type.name + ".png"
                        : "textures/items/soulgemgrand.png";
                return JeiMagicWidgets.textureDrawable(new ResourceLocation(BloodMagic.MODID, path), 16, 16);
            });
            icon.draw(minecraft, xPosition, yPosition);

            JeiMagicWidgets.drawCornerAmount(
                    getFontRenderer(minecraft, ingredient),
                    String.valueOf((int) ingredient.amount()),
                    xPosition,
                    yPosition);

            GlStateManager.disableBlend();
            RenderHelper.disableStandardItemLighting();
        }

        @Override
        public List<String> getTooltip(Minecraft minecraft, DemonWill ingredient, ITooltipFlag tooltipFlag) {
            return Collections.singletonList(JeiMagicWidgets.capitalize(ingredient.willType().name) + " Will");
        }
    }
}
