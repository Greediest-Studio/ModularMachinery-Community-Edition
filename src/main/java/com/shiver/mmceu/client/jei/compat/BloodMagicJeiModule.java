package com.shiver.mmceu.client.jei.compat;

import WayofTime.bloodmagic.BloodMagic;
import WayofTime.bloodmagic.meteor.Meteor;
import WayofTime.bloodmagic.meteor.MeteorComponent;
import WayofTime.bloodmagic.meteor.MeteorRegistry;
import WayofTime.bloodmagic.soul.EnumDemonWillType;
import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.EnvironmentJeiAdapters;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.magic.bloodmagic.MeteorResourceType;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawableStatic;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextFormatting;

public final class BloodMagicJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record LifeEssence(int amount, boolean perTick) {}

    @Desugar
    public record DemonWill(EnumDemonWillType willType, double amount, int chunkRange) {}

    @Desugar
    public record MeteorIngredient(String catalystItemName) {}

    private static final ResourceLocation TEX_METEOR =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/jei_meteor.png");
    private static final SlotLayout LIFE_ESSENCE_LAYOUT = SlotLayout.simple(18, 1, 0);
    private static final SlotLayout WILL_LAYOUT = SlotLayout.simple(18, 2, 10);
    private static final SlotLayout METEOR_LAYOUT = SlotLayout.simple(16, 8, 0);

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

        DemonWillRenderer willRenderer = new DemonWillRenderer();
        registry.register(new JeiResourceAdapter<DemonWill>() {
            @Override
            public ResourceLocation resourceId() {
                return CompatResourceTypes.WILL.id();
            }

            @Override
            public Class<DemonWill> ingredientClass() {
                return DemonWill.class;
            }

            @Override
            public SlotLayout layout() {
                return WILL_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<DemonWill> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (req.stack instanceof MultiChunkResourceType.Cost cost) {
                    return RecipeJeiEntry.simple(
                            req,
                            this,
                            Collections.singletonList(
                                    new DemonWill(resolveWillType(cost.variant), cost.amount, cost.chunkRange)));
                }
                if (req.stack instanceof MagicResourceType.Cost cost) {
                    double amt = cost.amount() / (double) MagicResourceType.of("will").scale;
                    return RecipeJeiEntry.simple(
                            req, this, Collections.singletonList(new DemonWill(resolveWillType(cost.variant), amt, 0)));
                }
                return null;
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        DemonWill.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper(
                                "demonwill", i -> i.willType().getName()),
                        willRenderer);
            }

            @Override
            public IIngredientRenderer<DemonWill> rendererFor(@Nullable RecipeJeiEntry<DemonWill> entry) {
                return willRenderer;
            }
        });

        IIngredientRenderer<MeteorIngredient> meteorRenderer =
                JeiMagicWidgets.textureRenderer(() -> TEX_METEOR, BloodMagicJeiModule::buildMeteorTooltip);
        registry.register(new JeiResourceAdapter<MeteorIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return MeteorResourceType.INSTANCE.id();
            }

            @Override
            public Class<MeteorIngredient> ingredientClass() {
                return MeteorIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return METEOR_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<MeteorIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof MeteorResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new MeteorIngredient(cost.catalystItemName)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        MeteorIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("meteor", MeteorIngredient::catalystItemName),
                        meteorRenderer);
            }

            @Override
            public IIngredientRenderer<MeteorIngredient> rendererFor(@Nullable RecipeJeiEntry<MeteorIngredient> entry) {
                return meteorRenderer;
            }
        });
    }

    private static EnumDemonWillType resolveWillType(String variant) {
        for (EnumDemonWillType t : EnumDemonWillType.values()) {
            if (t.name.equalsIgnoreCase(variant) || t.name().equalsIgnoreCase(variant)) {
                return t;
            }
        }
        return EnumDemonWillType.DEFAULT;
    }

    private static List<String> buildMeteorTooltip(MeteorIngredient ingredient) {
        List<String> lines = new ArrayList<>();
        lines.add(TextFormatting.BOLD + I18n.format("jei.tooltip.mmceu.meteor_contents"));
        ItemStack catalyst = MeteorResourceType.parseCatalystStack(ingredient.catalystItemName());
        if (catalyst.isEmpty()) {
            lines.add(ingredient.catalystItemName());
            return lines;
        }
        Meteor meteor = MeteorRegistry.getMeteorForItem(catalyst);
        if (meteor == null || meteor.getComponents() == null) {
            lines.add(catalyst.getDisplayName());
            return lines;
        }
        double totalWeight = 0.0D;
        for (MeteorComponent c : meteor.getComponents()) {
            totalWeight += c.getWeight();
        }
        for (MeteorComponent c : meteor.getComponents()) {
            String name = c.getOreName();
            IBlockState state = c.getStateFromOre();
            if (state != null) {
                Block block = state.getBlock();
                Item blockItem = Item.getItemFromBlock(block);
                if (blockItem != Items.AIR) {
                    name = blockItem.getItemStackDisplayName(new ItemStack(blockItem, 1, block.damageDropped(state)));
                }
            }
            double pct = totalWeight > 0.0D ? (c.getWeight() / totalWeight) * 100.0D : 0.0D;
            lines.add(EnvironmentJeiAdapters.formatPair(name, String.format(Locale.ROOT, "%.2f%%", pct)));
        }
        return lines;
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
            List<String> lines = new ArrayList<>();
            lines.add(JeiMagicWidgets.capitalize(ingredient.willType().name) + " Will");
            if (ingredient.chunkRange() > 0) {
                lines.add(EnvironmentJeiAdapters.formatPair(
                        I18n.format("jei.tooltip.mmceu.chunk_range"), Integer.toString(ingredient.chunkRange())));
            }
            return lines;
        }
    }
}
