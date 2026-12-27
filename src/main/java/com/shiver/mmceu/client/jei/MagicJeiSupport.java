package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.adapter.AspectResourceType;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import java.awt.Color;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import javax.annotation.Nullable;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.gui.IDrawableBuilder;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;

final class MagicJeiSupport {
    private MagicJeiSupport() {}

    static void registerIngredients(IModIngredientRegistration registry) {
        if (JeiNumberFormat.isModLoaded("bloodmagic")) {
            BloodMagicBridge.register(registry);
        }
        if (JeiNumberFormat.isModLoaded("thaumcraft") && !JeiNumberFormat.isModLoaded("thaumicjei")) {
            ThaumcraftBridge.register(registry);
        }
        if (JeiNumberFormat.isModLoaded("astralsorcery")) {
            AstralBridge.register(registry);
        }
        if (JeiNumberFormat.isModLoaded("naturesaura")) {
            NaturesAuraBridge.register(registry);
        }
        if (JeiNumberFormat.isModLoaded("botania")) {
            BotaniaBridge.register(registry);
        }
        if (JeiNumberFormat.isModLoaded("thaumicaugmentation")) {
            ThaumicAugmentationBridge.register(registry);
        }
    }

    @Nullable
    static RecipeJeiEntry<?> createEntry(RecipeRequirement<?, ?, ?> req) {
        String path = req.type.id().getPath();
        if ("aspect".equals(path) && JeiNumberFormat.isModLoaded("thaumcraft")) {
            return ThaumcraftBridge.createEntry(req);
        }
        if (!(req.stack instanceof MagicResourceType.Cost)) {
            return null;
        }
        return switch (path) {
            case "life_essence" -> JeiNumberFormat.isModLoaded("bloodmagic")
                    ? BloodMagicBridge.createLifeEssence(req)
                    : null;
            case "will" -> JeiNumberFormat.isModLoaded("bloodmagic") ? BloodMagicBridge.createWill(req) : null;
            case "starlight" -> JeiNumberFormat.isModLoaded("astralsorcery") ? AstralBridge.createStarlight(req) : null;
            case "constellation" -> JeiNumberFormat.isModLoaded("astralsorcery")
                    ? AstralBridge.createConstellation(req)
                    : null;
            case "aura" -> JeiNumberFormat.isModLoaded("naturesaura") ? NaturesAuraBridge.createAura(req) : null;
            case "mana" -> JeiNumberFormat.isModLoaded("botania") ? BotaniaBridge.createMana(req) : null;
            case "impetus" -> JeiNumberFormat.isModLoaded("thaumicaugmentation")
                    ? ThaumicAugmentationBridge.createImpetus(req)
                    : null;
            default -> null;
        };
    }

    private static IGuiHelper guiHelper() {
        return FlowJeiPlugin.jeiHelpers.getGuiHelper();
    }

    private abstract static class SimpleHelper<T> implements IIngredientHelper<T> {
        private final String id;

        SimpleHelper(String id) {
            this.id = id;
        }

        @Nullable
        @Override
        public T getMatch(Iterable<T> ingredients, T ingredientToMatch) {
            for (T item : ingredients) {
                return item;
            }
            return null;
        }

        @Override
        public String getUniqueId(T ingredient) {
            return id;
        }

        @Override
        public String getWildcardId(T ingredient) {
            return id;
        }

        @Override
        public String getModId(T ingredient) {
            return MMCEUConstants.MODID;
        }

        @Override
        public String getResourceId(T ingredient) {
            return id;
        }

        @Override
        public T copyIngredient(T ingredient) {
            return ingredient;
        }

        @Override
        public String getErrorInfo(@Nullable T ingredient) {
            return ingredient == null ? "null" : ingredient.toString();
        }
    }

    // --- Blood Magic ---
    private static final class BloodMagicBridge {
        static final class LifeEssence {
            final int amount;
            final boolean perTick;

            LifeEssence(int amount, boolean perTick) {
                this.amount = amount;
                this.perTick = perTick;
            }
        }

        static final class DemonWill {
            final WayofTime.bloodmagic.soul.EnumDemonWillType willType;
            final double amount;

            DemonWill(WayofTime.bloodmagic.soul.EnumDemonWillType willType, double amount) {
                this.willType = willType;
                this.amount = amount;
            }
        }

        static final class LifeEssenceRenderer implements IIngredientRenderer<LifeEssence> {
            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable LifeEssence ingredient) {
                ResourceLocation texture =
                        new ResourceLocation(WayofTime.bloodmagic.BloodMagic.MODID, "textures/items/weakbloodorb.png");
                IDrawableBuilder builder = guiHelper().drawableBuilder(texture, 0, 0, 16, 16);
                builder.setTextureSize(16, 16);
                builder.build().draw(minecraft, xPosition, yPosition);
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, LifeEssence ingredient, ITooltipFlag tooltipFlag) {
                List<String> tooltip = new ArrayList<>();
                tooltip.add(I18n.format("info.modularmachinery.lifeessence"));
                if (!ingredient.perTick) {
                    tooltip.add(ingredient.amount + I18n.format("info.modularmachinery.lp"));
                } else {
                    tooltip.add(ingredient.amount + I18n.format("info.modularmachinery.lppertick"));
                }
                return tooltip;
            }

            @Override
            public FontRenderer getFontRenderer(Minecraft minecraft, LifeEssence ingredient) {
                return minecraft.fontRenderer;
            }
        }

        static final class DemonWillRenderer implements IIngredientRenderer<DemonWill> {
            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable DemonWill ingredient) {
                if (ingredient == null || ingredient.willType == null) {
                    return;
                }
                GlStateManager.enableDepth();
                RenderHelper.enableGUIStandardItemLighting();

                ResourceLocation texture = ingredient.willType != WayofTime.bloodmagic.soul.EnumDemonWillType.DEFAULT
                        ? new ResourceLocation(
                                WayofTime.bloodmagic.BloodMagic.MODID,
                                "textures/items/soulgemgrand_" + ingredient.willType.name + ".png")
                        : new ResourceLocation(
                                WayofTime.bloodmagic.BloodMagic.MODID, "textures/items/soulgemgrand.png");
                IDrawableBuilder willCrystal = guiHelper().drawableBuilder(texture, 0, 0, 16, 16);
                willCrystal.setTextureSize(16, 16);
                willCrystal.build().draw(minecraft, xPosition, yPosition);

                FontRenderer fr = getFontRenderer(minecraft, ingredient);
                String s = String.valueOf((int) ingredient.amount);
                fr.drawStringWithShadow(
                        s, (float) (xPosition + 19 - 2 - fr.getStringWidth(s)), (float) (yPosition + 6 + 3), 0xFFFFFF);

                GlStateManager.disableBlend();
                RenderHelper.disableStandardItemLighting();
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, DemonWill ingredient, ITooltipFlag tooltipFlag) {
                List<String> tooltip = new ArrayList<>();
                String name = ingredient.willType.name;
                tooltip.add(name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1) + " Will");
                return tooltip;
            }

            @Override
            public FontRenderer getFontRenderer(Minecraft minecraft, DemonWill ingredient) {
                return minecraft.fontRenderer;
            }
        }

        static final class LayoutLifeEssence extends RecipeLayoutPart<LifeEssence> {
            LayoutLifeEssence(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 18;
            }

            @Override
            public int getComponentHeight() {
                return 18;
            }

            @Override
            public Class<LifeEssence> getLayoutTypeClass() {
                return LifeEssence.class;
            }

            @Override
            public IIngredientRenderer<LifeEssence> provideIngredientRenderer() {
                return new LifeEssenceRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 1;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 0;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        static final class LayoutWill extends RecipeLayoutPart<DemonWill> {
            LayoutWill(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 18;
            }

            @Override
            public int getComponentHeight() {
                return 18;
            }

            @Override
            public Class<DemonWill> getLayoutTypeClass() {
                return DemonWill.class;
            }

            @Override
            public IIngredientRenderer<DemonWill> provideIngredientRenderer() {
                return new DemonWillRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 2;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 10;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        @SuppressWarnings("deprecation")
        static void register(IModIngredientRegistration registry) {
            registry.register(
                    DemonWill.class,
                    Collections.emptyList(),
                    new SimpleHelper<DemonWill>("demonwill") {
                        @Override
                        public String getDisplayName(DemonWill ingredient) {
                            return ingredient.willType.getName();
                        }
                    },
                    new DemonWillRenderer());
            registry.register(
                    LifeEssence.class,
                    Collections.emptyList(),
                    new SimpleHelper<LifeEssence>("lifeessence") {
                        @Override
                        public String getDisplayName(LifeEssence ingredient) {
                            return "Life Essence";
                        }
                    },
                    new LifeEssenceRenderer());
        }

        static RecipeJeiEntry<LifeEssence> createLifeEssence(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            int amount = (int) Math.max(0, Math.min(Integer.MAX_VALUE, cost.amount()));
            return RecipeJeiEntry.simple(
                    req,
                    LifeEssence.class,
                    Collections.singletonList(new LifeEssence(amount, req.perTick)),
                    LayoutLifeEssence::new);
        }

        static RecipeJeiEntry<DemonWill> createWill(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            WayofTime.bloodmagic.soul.EnumDemonWillType willType = WayofTime.bloodmagic.soul.EnumDemonWillType.DEFAULT;
            for (WayofTime.bloodmagic.soul.EnumDemonWillType t : WayofTime.bloodmagic.soul.EnumDemonWillType.values()) {
                if (t.name.equalsIgnoreCase(cost.variant) || t.name().equalsIgnoreCase(cost.variant)) {
                    willType = t;
                    break;
                }
            }
            double amount = cost.amount() / (double) MagicResourceType.of("will").scale;
            return RecipeJeiEntry.simple(
                    req, DemonWill.class, Collections.singletonList(new DemonWill(willType, amount)), LayoutWill::new);
        }
    }

    // --- Thaumcraft ---
    private static final class ThaumcraftBridge {
        static final class AspectRenderer implements IIngredientRenderer<thaumcraft.api.aspects.AspectList> {
            @Override
            public void render(
                    Minecraft minecraft,
                    int xPosition,
                    int yPosition,
                    @Nullable thaumcraft.api.aspects.AspectList ingredient) {
                if (ingredient == null || ingredient.getAspects().length == 0) {
                    return;
                }
                thaumcraft.api.aspects.Aspect aspect = ingredient.getAspects()[0];
                if (aspect == null) {
                    return;
                }
                GlStateManager.pushMatrix();
                GlStateManager.enableBlend();

                Color c = new Color(aspect.getColor());
                GlStateManager.color(c.getRed() / 255.0F, c.getGreen() / 255.0F, c.getBlue() / 255.0F, 1.0F);

                IDrawableBuilder aspectRender = guiHelper().drawableBuilder(aspect.getImage(), 0, 0, 16, 16);
                aspectRender.setTextureSize(16, 16);
                aspectRender.build().draw(minecraft, xPosition, yPosition);

                GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                FontRenderer fr = getFontRenderer(minecraft, ingredient);
                String s = String.valueOf(ingredient.getAmount(aspect));
                fr.drawStringWithShadow(
                        s, (float) (xPosition + 19 - 2 - fr.getStringWidth(s)), (float) (yPosition + 6 + 3), 0xFFFFFF);

                GlStateManager.disableBlend();
                GlStateManager.popMatrix();
            }

            @Override
            public List<String> getTooltip(
                    Minecraft minecraft, thaumcraft.api.aspects.AspectList ingredient, ITooltipFlag tooltipFlag) {
                List<String> tooltip = new ArrayList<>();
                if (ingredient.getAspects().length > 0 && ingredient.getAspects()[0] != null) {
                    tooltip.add(ingredient.getAspects()[0].getName());
                }
                return tooltip;
            }

            @Override
            public FontRenderer getFontRenderer(Minecraft minecraft, thaumcraft.api.aspects.AspectList ingredient) {
                return minecraft.fontRenderer;
            }
        }

        static final class LayoutAspect extends RecipeLayoutPart<thaumcraft.api.aspects.AspectList> {
            LayoutAspect(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 16;
            }

            @Override
            public int getComponentHeight() {
                return 16;
            }

            @Override
            public Class<thaumcraft.api.aspects.AspectList> getLayoutTypeClass() {
                return thaumcraft.api.aspects.AspectList.class;
            }

            @Override
            @SuppressWarnings("deprecation")
            public IIngredientRenderer<thaumcraft.api.aspects.AspectList> provideIngredientRenderer() {
                if (FlowJeiPlugin.ingredientRegistry != null) {
                    IIngredientRenderer<thaumcraft.api.aspects.AspectList> registered =
                            FlowJeiPlugin.ingredientRegistry.getIngredientRenderer(
                                    thaumcraft.api.aspects.AspectList.class);
                    if (registered != null) {
                        return registered;
                    }
                }
                return new AspectRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 4;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 0;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        @SuppressWarnings("deprecation")
        static void register(IModIngredientRegistration registry) {
            registry.register(
                    thaumcraft.api.aspects.AspectList.class,
                    Collections.emptyList(),
                    new SimpleHelper<thaumcraft.api.aspects.AspectList>("aspect") {
                        @Override
                        public String getDisplayName(thaumcraft.api.aspects.AspectList ingredient) {
                            return ingredient.getAspects().length > 0
                                            && ingredient.getAspects()[0] != null
                                    ? ingredient.getAspects()[0].getName()
                                    : "Aspect";
                        }
                    },
                    new AspectRenderer());
        }

        @Nullable
        static RecipeJeiEntry<thaumcraft.api.aspects.AspectList> createEntry(RecipeRequirement<?, ?, ?> req) {
            if (!(req.stack instanceof AspectResourceType.Cost cost)) {
                return null;
            }
            thaumcraft.api.aspects.AspectList list = new thaumcraft.api.aspects.AspectList();
            list.add(cost.aspect, (int) Math.max(1, Math.min(Integer.MAX_VALUE, cost.amount())));
            return RecipeJeiEntry.simple(
                    req, thaumcraft.api.aspects.AspectList.class, Collections.singletonList(list), LayoutAspect::new);
        }
    }

    // --- Astral Sorcery ---
    private static final class AstralBridge {
        static final class Starlight {
            final float amount;

            Starlight(float amount) {
                this.amount = amount;
            }
        }

        static final class Constellation {
            final hellfirepvp.astralsorcery.common.constellation.IConstellation constellation;

            Constellation(hellfirepvp.astralsorcery.common.constellation.IConstellation constellation) {
                this.constellation = constellation;
            }
        }

        static final class StarlightRenderer implements IIngredientRenderer<Starlight> {
            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Starlight ingredient) {
                ItemStack stack = new ItemStack(hellfirepvp.astralsorcery.common.lib.ItemsAS.shiftingStar, 1);
                minecraft.getRenderItem().renderItemIntoGUI(stack, xPosition, yPosition);
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, Starlight ingredient, ITooltipFlag tooltipFlag) {
                List<String> tooltip = new ArrayList<>();
                tooltip.add("Starlight : " + (int) ingredient.amount);
                return tooltip;
            }

            @Override
            public FontRenderer getFontRenderer(Minecraft minecraft, Starlight ingredient) {
                return minecraft.fontRenderer;
            }
        }

        static final class ConstellationRenderer implements IIngredientRenderer<Constellation> {
            private static hellfirepvp.astralsorcery.client.util.resource.BindableResource texBlack;
            private final Random rand = new Random();

            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Constellation ingredient) {
                if (ingredient == null) {
                    return;
                }
                if (texBlack == null) {
                    texBlack = hellfirepvp.astralsorcery.client.util.resource.AssetLibrary.loadTexture(
                            hellfirepvp.astralsorcery.client.util.resource.AssetLoader.TextureLocation.MISC, "black");
                }

                GlStateManager.pushMatrix();
                texBlack.bind();
                drawRect(xPosition, yPosition, 58, 58);

                hellfirepvp.astralsorcery.client.sky.RenderAstralSkybox.TEX_STAR_1.bind();
                rand.setSeed(0x889582997FF29A92L);
                for (int i = 0; i < 16; i++) {
                    int x = rand.nextInt(54);
                    int y = rand.nextInt(54);
                    GlStateManager.pushMatrix();
                    float brightness = 0.3F
                            + (hellfirepvp.astralsorcery.client.util.RenderConstellation.stdFlicker(
                                            hellfirepvp.astralsorcery.client.ClientScheduler.getClientTick(),
                                            minecraft.getRenderPartialTicks(),
                                            10 + rand.nextInt(20)))
                                    * 0.6F;
                    GlStateManager.color(brightness, brightness, brightness, brightness);
                    drawRect(xPosition + x, yPosition + y, 5, 5);
                    GlStateManager.color(1, 1, 1, 1);
                    GlStateManager.popMatrix();
                }

                hellfirepvp.astralsorcery.common.constellation.IConstellation constellation = ingredient.constellation;
                if (constellation != null && canSeeConstellation(constellation)) {
                    rand.setSeed(0x61FF25A5B7C24109L);
                    hellfirepvp.astralsorcery.client.util.RenderConstellation.renderConstellationIntoGUI(
                            constellation,
                            xPosition,
                            yPosition,
                            0,
                            58,
                            58,
                            2,
                            new hellfirepvp.astralsorcery.client.util.RenderConstellation.BrightnessFunction() {
                                @Override
                                public float getBrightness() {
                                    return hellfirepvp.astralsorcery.client.util.RenderConstellation.conCFlicker(
                                            Minecraft.getMinecraft().world.getTotalWorldTime(),
                                            minecraft.getRenderPartialTicks(),
                                            5 + rand.nextInt(5));
                                }
                            },
                            true,
                            false);
                }

                GlStateManager.popMatrix();
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, Constellation ingredient, ITooltipFlag tooltipFlag) {
                List<String> tooltip = new ArrayList<>();
                if (ingredient.constellation != null && canSeeConstellation(ingredient.constellation)) {
                    tooltip.add(I18n.format(ingredient.constellation.getUnlocalizedName()));
                } else {
                    tooltip.add(I18n.format("error.modularmachinery.requirement.constellation.unknown"));
                }
                return tooltip;
            }

            @Override
            public FontRenderer getFontRenderer(Minecraft minecraft, Constellation ingredient) {
                return minecraft.fontRenderer;
            }

            private boolean canSeeConstellation(
                    hellfirepvp.astralsorcery.common.constellation.IConstellation constellation) {
                return hellfirepvp.astralsorcery.common.data.research.ResearchManager.clientProgress
                        .hasConstellationDiscovered(constellation);
            }

            private void drawRect(int offsetX, int offsetY, int width, int height) {
                Tessellator tes = Tessellator.getInstance();
                BufferBuilder vb = tes.getBuffer();
                vb.begin(7, DefaultVertexFormats.POSITION_TEX);
                vb.pos(offsetX, offsetY + height, 0).tex(0, 1).endVertex();
                vb.pos(offsetX + width, offsetY + height, 0).tex(1, 1).endVertex();
                vb.pos(offsetX + width, offsetY, 0).tex(1, 0).endVertex();
                vb.pos(offsetX, offsetY, 0).tex(0, 0).endVertex();
                tes.draw();
            }
        }

        static final class LayoutStarlight extends RecipeLayoutPart<Starlight> {
            LayoutStarlight(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 16;
            }

            @Override
            public int getComponentHeight() {
                return 16;
            }

            @Override
            public Class<Starlight> getLayoutTypeClass() {
                return Starlight.class;
            }

            @Override
            public IIngredientRenderer<Starlight> provideIngredientRenderer() {
                return new StarlightRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 1;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 0;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        static final class LayoutConstellation extends RecipeLayoutPart<Constellation> {
            LayoutConstellation(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 58;
            }

            @Override
            public int getComponentHeight() {
                return 58;
            }

            @Override
            public Class<Constellation> getLayoutTypeClass() {
                return Constellation.class;
            }

            @Override
            public IIngredientRenderer<Constellation> provideIngredientRenderer() {
                return new ConstellationRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 1;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 0;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        @SuppressWarnings("deprecation")
        static void register(IModIngredientRegistration registry) {
            registry.register(
                    Starlight.class,
                    Collections.emptyList(),
                    new SimpleHelper<Starlight>("starlight") {
                        @Override
                        public String getDisplayName(Starlight ingredient) {
                            return "Starlight";
                        }
                    },
                    new StarlightRenderer());
            registry.register(
                    Constellation.class,
                    Collections.emptyList(),
                    new SimpleHelper<Constellation>("constellation") {
                        @Override
                        public String getDisplayName(Constellation ingredient) {
                            return ingredient.constellation == null
                                    ? "Constellation"
                                    : ingredient.constellation.getSimpleName();
                        }
                    },
                    new ConstellationRenderer());
        }

        static RecipeJeiEntry<Starlight> createStarlight(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            float amount = (float) (cost.amount() / (double) MagicResourceType.of("starlight").scale);
            return RecipeJeiEntry.simple(
                    req, Starlight.class, Collections.singletonList(new Starlight(amount)), LayoutStarlight::new);
        }

        static RecipeJeiEntry<Constellation> createConstellation(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            hellfirepvp.astralsorcery.common.constellation.IConstellation resolved =
                    hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry.getConstellationByName(
                            "astralsorcery.constellation." + cost.variant);
            if (resolved == null) {
                for (hellfirepvp.astralsorcery.common.constellation.IConstellation c :
                        hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry.getAllConstellations()) {
                    if (c.getSimpleName().equalsIgnoreCase(cost.variant)
                            || c.getUnlocalizedName().endsWith("." + cost.variant)) {
                        resolved = c;
                        break;
                    }
                }
            }
            return RecipeJeiEntry.simple(
                    req,
                    Constellation.class,
                    Collections.singletonList(new Constellation(resolved)),
                    LayoutConstellation::new);
        }
    }

    // --- Nature's Aura ---
    private static final class NaturesAuraBridge {
        static final class Aura {
            final int amount;
            final de.ellpeck.naturesaura.api.aura.type.IAuraType type;

            Aura(int amount, de.ellpeck.naturesaura.api.aura.type.IAuraType type) {
                this.amount = amount;
                this.type = type;
            }
        }

        static final class AuraRenderer implements IIngredientRenderer<Aura> {
            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Aura ingredient) {
                if (ingredient == null || ingredient.type == null) {
                    return;
                }
                NBTTagCompound nbt = new NBTTagCompound();
                nbt.setString("stored_type", ingredient.type.getName().toString());
                ItemStack bottle = new ItemStack(de.ellpeck.naturesaura.items.ModItems.AURA_BOTTLE, ingredient.amount);
                bottle.setTagCompound(nbt);
                minecraft.getRenderItem().renderItemIntoGUI(bottle, xPosition, yPosition);
                GlStateManager.pushMatrix();
                GlStateManager.translate(0D, 0D, 101D);
                FontRenderer fr = getFontRenderer(minecraft, ingredient);
                String s = String.valueOf(ingredient.amount);
                fr.drawStringWithShadow(
                        s, (float) (xPosition + 19 - 2 - fr.getStringWidth(s)), (float) (yPosition + 6 + 3), 0xFFFFFF);
                GlStateManager.popMatrix();
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, Aura ingredient, ITooltipFlag tooltipFlag) {
                List<String> tooltip = new ArrayList<>();
                String name = ingredient.type.getName().getPath();
                tooltip.add(name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1) + " Aura");
                return tooltip;
            }

            @Override
            public FontRenderer getFontRenderer(Minecraft minecraft, Aura ingredient) {
                return minecraft.fontRenderer;
            }
        }

        static final class LayoutAura extends RecipeLayoutPart<Aura> {
            LayoutAura(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 16;
            }

            @Override
            public int getComponentHeight() {
                return 16;
            }

            @Override
            public Class<Aura> getLayoutTypeClass() {
                return Aura.class;
            }

            @Override
            public IIngredientRenderer<Aura> provideIngredientRenderer() {
                return new AuraRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 1;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 0;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        @SuppressWarnings("deprecation")
        static void register(IModIngredientRegistration registry) {
            registry.register(
                    Aura.class,
                    Collections.emptyList(),
                    new SimpleHelper<Aura>("aura") {
                        @Override
                        public String getDisplayName(Aura ingredient) {
                            return ingredient.type.getName().getPath();
                        }
                    },
                    new AuraRenderer());
        }

        static RecipeJeiEntry<Aura> createAura(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            de.ellpeck.naturesaura.api.aura.type.IAuraType type =
                    de.ellpeck.naturesaura.api.NaturesAuraAPI.TYPE_OVERWORLD;
            for (de.ellpeck.naturesaura.api.aura.type.IAuraType candidate :
                    de.ellpeck.naturesaura.api.NaturesAuraAPI.AURA_TYPES.values()) {
                if (candidate.getName().getPath().equalsIgnoreCase(cost.variant)
                        || candidate.getName().toString().equalsIgnoreCase(cost.variant)) {
                    type = candidate;
                    break;
                }
            }
            int amount = (int) Math.max(0, Math.min(Integer.MAX_VALUE, cost.amount()));
            return RecipeJeiEntry.simple(
                    req, Aura.class, Collections.singletonList(new Aura(amount, type)), LayoutAura::new);
        }
    }

    // --- Botania ---
    private static final class BotaniaBridge {
        static final class Mana {
            final int manaAmount;

            Mana(int manaAmount) {
                this.manaAmount = manaAmount;
            }
        }

        static final class ManaRenderer implements IIngredientRenderer<Mana> {
            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Mana ingredient) {
                if (ingredient == null) {
                    return;
                }
                GlStateManager.enableDepth();
                RenderHelper.enableGUIStandardItemLighting();

                IDrawableBuilder manaBar =
                        guiHelper().drawableBuilder(RecipeLayoutHelper.LOCATION_WIDGETS, 0, 0, 5, 63);
                IDrawableBuilder manaBarFilled =
                        guiHelper().drawableBuilder(RecipeLayoutHelper.LOCATION_WIDGETS, 5, 0, 3, 61);

                GlStateManager.color(1F, 1F, 1F, 1F);
                manaBar.build().draw(minecraft, xPosition, yPosition);

                int manaPercentage = Math.max(0, (int) ((double) ingredient.manaAmount / 10000.0 * 61));
                if (manaPercentage == 0 && ingredient.manaAmount > 0) {
                    manaPercentage = 1;
                }

                manaBarFilled.build().draw(minecraft, xPosition + 1, yPosition + 1);

                GlStateManager.enableAlpha();
                Color color = new Color(Color.HSBtoRGB(
                        0.55F, (float) Math.min(1F, Math.sin(System.currentTimeMillis() / 200D) * 0.5 + 1F), 1F));
                GL11.glColor4ub((byte) color.getRed(), (byte) color.getGreen(), (byte) color.getBlue(), (byte) 255);
                manaBarFilled
                        .build()
                        .draw(
                                minecraft,
                                xPosition + 1,
                                yPosition + 1,
                                MathHelper.clamp(61 - manaPercentage, 0, 61),
                                0,
                                0,
                                0);
                GL11.glColor4ub((byte) 255, (byte) 255, (byte) 255, (byte) 255);

                GlStateManager.disableAlpha();
                GlStateManager.disableBlend();
                RenderHelper.disableStandardItemLighting();
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, Mana ingredient, ITooltipFlag tooltipFlag) {
                return Collections.singletonList("Mana");
            }
        }

        static final class LayoutMana extends RecipeLayoutPart<Mana> {
            LayoutMana(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 5;
            }

            @Override
            public int getComponentHeight() {
                return 63;
            }

            @Override
            public Class<Mana> getLayoutTypeClass() {
                return Mana.class;
            }

            @Override
            public IIngredientRenderer<Mana> provideIngredientRenderer() {
                return new ManaRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 1;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 4;
            }

            @Override
            public int getComponentVerticalGap() {
                return 4;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 900;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        @SuppressWarnings("deprecation")
        static void register(IModIngredientRegistration registry) {
            registry.register(
                    Mana.class,
                    Collections.emptyList(),
                    new SimpleHelper<Mana>("mana") {
                        @Override
                        public String getDisplayName(Mana ingredient) {
                            return "Mana";
                        }
                    },
                    new ManaRenderer());
        }

        static RecipeJeiEntry<Mana> createMana(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            int amount = (int) Math.max(0, Math.min(Integer.MAX_VALUE, cost.amount()));
            return RecipeJeiEntry.simple(req, Mana.class, Collections.singletonList(new Mana(amount)), LayoutMana::new);
        }
    }

    // --- Thaumic Augmentation ---
    private static final class ThaumicAugmentationBridge {
        static final class Impetus {
            final int amount;

            Impetus(int amount) {
                this.amount = amount;
            }
        }

        static final class ImpetusRenderer implements IIngredientRenderer<Impetus> {
            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Impetus ingredient) {
                ItemStack itemStack = new ItemStack(
                        thecodex6824.thaumicaugmentation.api.TAItems.AUGMENT_CASTER_RIFT_ENERGY_STORAGE, 1, 0);
                minecraft.getRenderItem().renderItemIntoGUI(itemStack, xPosition, yPosition);
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, Impetus ingredient, ITooltipFlag tooltipFlag) {
                return Collections.singletonList(I18n.format("info.modularmachinery.impetus", ingredient.amount));
            }
        }

        static final class LayoutImpetus extends RecipeLayoutPart<Impetus> {
            LayoutImpetus(Point offset) {
                super(offset);
            }

            @Override
            public int getComponentWidth() {
                return 16;
            }

            @Override
            public int getComponentHeight() {
                return 16;
            }

            @Override
            public Class<Impetus> getLayoutTypeClass() {
                return Impetus.class;
            }

            @Override
            public IIngredientRenderer<Impetus> provideIngredientRenderer() {
                return new ImpetusRenderer();
            }

            @Override
            public int getRendererPaddingX() {
                return 0;
            }

            @Override
            public int getRendererPaddingY() {
                return 0;
            }

            @Override
            public int getMaxHorizontalCount() {
                return 1;
            }

            @Override
            public int getComponentHorizontalGap() {
                return 0;
            }

            @Override
            public int getComponentVerticalGap() {
                return 0;
            }

            @Override
            public int getComponentHorizontalSortingOrder() {
                return 0;
            }

            @Override
            public void drawBackground(Minecraft mc) {}
        }

        @SuppressWarnings("deprecation")
        static void register(IModIngredientRegistration registry) {
            registry.register(
                    Impetus.class,
                    Collections.emptyList(),
                    new SimpleHelper<Impetus>("impetus") {
                        @Override
                        public String getDisplayName(Impetus ingredient) {
                            return "Impetus";
                        }
                    },
                    new ImpetusRenderer());
        }

        static RecipeJeiEntry<Impetus> createImpetus(RecipeRequirement<?, ?, ?> req) {
            MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
            int amount = (int) Math.max(0, Math.min(Integer.MAX_VALUE, cost.amount()));
            return RecipeJeiEntry.simple(
                    req, Impetus.class, Collections.singletonList(new Impetus(amount)), LayoutImpetus::new);
        }
    }
}
