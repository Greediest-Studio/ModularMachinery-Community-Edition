package com.shiver.mmceu.client.jei;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.compat.JeiMagicWidgets;
import com.shiver.mmceu.hatch.resource.BiomeResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.DimensionResourceType;
import com.shiver.mmceu.hatch.resource.EnvironmentRequirementStack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.common.DimensionManager;

public final class EnvironmentJeiAdapters {
    private static final ResourceLocation TEX_BIOME =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/jei_biome.png");
    private static final ResourceLocation TEX_DIMENSION =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/jei_dimension.png");
    private static final ResourceLocation TEX_RECIPES_UI =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/recipes_ui.png");
    private static final ResourceLocation TEX_PORTAL = new ResourceLocation("minecraft", "textures/blocks/portal.png");

    private static final SlotLayout SIMPLE_ICON = SlotLayout.simple(16, 8, 0);
    private static final SlotLayout ENV_LAYOUT = SlotLayout.simple(16, 3, 50);

    @Desugar
    public record BiomeIngredient(String registryName) {}

    @Desugar
    public record DimensionIngredient(int dimensionId) {}

    private EnvironmentJeiAdapters() {}

    static void register(JeiResourceRegistry registry) {
        IIngredientRenderer<BiomeIngredient> biomeRenderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_BIOME,
                ing -> {
                    Biome biome = Biome.REGISTRY.getObject(new ResourceLocation(ing.registryName()));
                    String display = biome != null && biome.getBiomeName() != null && !biome.getBiomeName().isEmpty()
                            ? biome.getBiomeName()
                            : ing.registryName();
                    return Collections.singletonList(formatPair(I18n.format("jei.tooltip.mmceu.biome"), display));
                });
        registry.register(new JeiResourceAdapter<BiomeIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return BuiltinResources.BIOME.id();
            }

            @Override
            public Class<BiomeIngredient> ingredientClass() {
                return BiomeIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return SIMPLE_ICON;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<BiomeIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof BiomeResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new BiomeIngredient(cost.biomeRegistryName)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        BiomeIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("biome", BiomeIngredient::registryName),
                        biomeRenderer);
            }

            @Override
            public IIngredientRenderer<BiomeIngredient> rendererFor(@Nullable RecipeJeiEntry<BiomeIngredient> entry) {
                return biomeRenderer;
            }
        });

        IIngredientRenderer<DimensionIngredient> dimRenderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_DIMENSION,
                ing -> {
                    String display = resolveDimensionName(ing.dimensionId());
                    return Collections.singletonList(formatPair(I18n.format("jei.tooltip.mmceu.dimension"), display));
                });
        registry.register(new JeiResourceAdapter<DimensionIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return BuiltinResources.DIMENSION.id();
            }

            @Override
            public Class<DimensionIngredient> ingredientClass() {
                return DimensionIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return SIMPLE_ICON;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<DimensionIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof DimensionResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new DimensionIngredient(cost.dimensionId)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        DimensionIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("dimension", d -> Integer.toString(d.dimensionId())),
                        dimRenderer);
            }

            @Override
            public IIngredientRenderer<DimensionIngredient> rendererFor(
                    @Nullable RecipeJeiEntry<DimensionIngredient> entry) {
                return dimRenderer;
            }
        });

        EnvironmentRenderer envRenderer = new EnvironmentRenderer();
        registry.register(new JeiResourceAdapter<EnvironmentRequirementStack>() {
            @Override
            public ResourceLocation resourceId() {
                return BuiltinResources.ENVIRONMENT.id();
            }

            @Override
            public Class<EnvironmentRequirementStack> ingredientClass() {
                return EnvironmentRequirementStack.class;
            }

            @Override
            public SlotLayout layout() {
                return ENV_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<EnvironmentRequirementStack> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof EnvironmentRequirementStack stack)) {
                    return null;
                }
                return RecipeJeiEntry.simple(req, this, Collections.singletonList(stack));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        EnvironmentRequirementStack.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("environment", EnvironmentRequirementStack::displayKey),
                        envRenderer);
            }

            @Override
            public IIngredientRenderer<EnvironmentRequirementStack> rendererFor(
                    @Nullable RecipeJeiEntry<EnvironmentRequirementStack> entry) {
                return envRenderer;
            }
        });
    }

    public static String formatPair(String key, String value) {
        return TextFormatting.DARK_GRAY + key + " " + TextFormatting.GRAY + ": " + TextFormatting.DARK_GRAY + value;
    }

    private static String resolveDimensionName(int id) {
        try {
            if (DimensionManager.isDimensionRegistered(id)) {
                String name = DimensionManager.getProviderType(id).getName();
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return Integer.toString(id);
    }

    private static String formatWorldTime(int ticks) {
        int normalized = Math.floorMod(ticks, 24000);
        int hour = ((normalized / 1000) + 6) % 24;
        int minute = (int) ((normalized % 1000) * 60.0D / 1000.0D);
        return String.format(Locale.ROOT, "%d:%02d", hour, minute);
    }

    private static final class EnvironmentRenderer implements IIngredientRenderer<EnvironmentRequirementStack> {
        private final ItemStack clockStack = new ItemStack(Items.CLOCK);

        @Override
        public void render(
                Minecraft mc, int x, int y, @Nullable EnvironmentRequirementStack ingredient) {
            if (ingredient == null) {
                return;
            }
            if (ingredient.kind == EnvironmentRequirementStack.Kind.TIME) {
                mc.getRenderItem().renderItemIntoGUI(clockStack, x, y);
                return;
            }
            long worldTime = mc.world != null ? mc.world.getWorldTime() : System.currentTimeMillis() / 50L;
            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();
            GlStateManager.enableAlpha();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 0.85F);
            switch (ingredient.kind) {
                case DIMENSION -> {
                    mc.getTextureManager().bindTexture(TEX_PORTAL);
                    int frame = (int) Math.floorMod(worldTime, 32L);
                    Gui.drawScaledCustomSizeModalRect(x, y, 0, frame * 16, 16, 16, 16, 16, 16.0F, 512.0F);
                }
                case MOON_PHASE -> {
                    mc.getTextureManager().bindTexture(TEX_RECIPES_UI);
                    int phase = ingredient.intValues.length == 0
                            ? 0
                            : ingredient.intValues[
                                    (int) Math.floorMod(worldTime / 30L, ingredient.intValues.length)];
                    int clamped = Math.max(0, Math.min(7, phase));
                    Gui.drawModalRectWithCustomSizedTexture(x, y, 106 + clamped * 16, 0, 16, 16, 256.0F, 256.0F);
                }
                case WEATHER -> {
                    mc.getTextureManager().bindTexture(TEX_RECIPES_UI);
                    int u = switch (ingredient.weather) {
                        case SUNNY -> 106;
                        case RAINING -> 122;
                        case SNOWING -> 138;
                        case THUNDERING -> 154;
                    };
                    Gui.drawModalRectWithCustomSizedTexture(x, y, u, 16, 16, 16, 256.0F, 256.0F);
                }
                case ALTITUDE -> {
                    mc.getTextureManager().bindTexture(TEX_RECIPES_UI);
                    Gui.drawModalRectWithCustomSizedTexture(x, y, 170, 16, 16, 16, 256.0F, 256.0F);
                }
                case BIOME -> {
                    mc.getTextureManager().bindTexture(TEX_RECIPES_UI);
                    Gui.drawModalRectWithCustomSizedTexture(x, y, 186, 16, 16, 16, 256.0F, 256.0F);
                }
                default -> {}
            }
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(
                Minecraft mc, EnvironmentRequirementStack ing, ITooltipFlag tooltipFlag) {
            List<String> lines = new ArrayList<>();
            switch (ing.kind) {
                case ALTITUDE -> lines.add(I18n.format("tooltips.mmceu.environment.altitude", ing.begin, ing.end));
                case TIME -> lines.add(I18n.format(
                        "tooltips.mmceu.environment.time", formatWorldTime(ing.begin), formatWorldTime(ing.end)));
                case WEATHER -> lines.add(I18n.format(
                        "tooltips.mmceu.environment.weather." + ing.weather.name().toLowerCase(Locale.ROOT)));
                case DIMENSION -> {
                    lines.add(I18n.format("tooltips.mmceu.environment.dimension"));
                    for (int dim : ing.intValues) {
                        lines.add(" - " + resolveDimensionName(dim));
                    }
                }
                case MOON_PHASE -> {
                    lines.add(I18n.format("tooltips.mmceu.environment.moonphase.desc"));
                    for (int p : ing.intValues) {
                        lines.add(" - " + I18n.format("tooltips.mmceu.environment.moonphase." + p));
                    }
                }
                case BIOME -> {
                    lines.add(I18n.format("tooltips.mmceu.environment.biome"));
                    if (ing.biomeType != null) {
                        lines.add(I18n.format("tooltips.mmceu.environment.biome.type", ing.biomeType));
                    }
                    for (String id : ing.biomes) {
                        Biome b = Biome.REGISTRY.getObject(new ResourceLocation(id));
                        lines.add(" - " + (b != null && b.getBiomeName() != null ? b.getBiomeName() : id));
                    }
                }
            }
            return lines;
        }
    }
}
