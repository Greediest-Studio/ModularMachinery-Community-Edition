package com.shiver.mmceu.client.jei.compat;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.FlowJeiPlugin;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.gui.IDrawableStatic;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class JeiMagicWidgets {
    private JeiMagicWidgets() {}

    public static IGuiHelper guiHelper() {
        return FlowJeiPlugin.jeiHelpers.getGuiHelper();
    }

    public static IDrawableStatic textureDrawable(ResourceLocation texture, int width, int height) {
        return guiHelper()
                .drawableBuilder(texture, 0, 0, width, height)
                .setTextureSize(width, height)
                .build();
    }

    public static void drawCornerAmount(FontRenderer fr, String text, int x, int y) {
        fr.drawStringWithShadow(text, (float) (x + 17 - fr.getStringWidth(text)), (float) (y + 9), 0xFFFFFF);
    }

    public static String capitalize(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
    }

    public static <T> IIngredientHelper<T> simpleHelper(String id, Function<T, String> displayName) {
        return new IIngredientHelper<T>() {
            @Nullable
            @Override
            public T getMatch(Iterable<T> ingredients, T ingredientToMatch) {
                for (T item : ingredients) {
                    return item;
                }
                return null;
            }

            @Override
            public String getDisplayName(T ingredient) {
                return displayName.apply(ingredient);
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
        };
    }

    public static <T> IIngredientRenderer<T> textureRenderer(
            Supplier<ResourceLocation> textureSupplier, Function<T, List<String>> tooltip) {
        return new IIngredientRenderer<T>() {
            private IDrawableStatic cached;

            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable T ingredient) {
                if (cached == null) {
                    cached = textureDrawable(textureSupplier.get(), 16, 16);
                }
                cached.draw(minecraft, xPosition, yPosition);
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, T ingredient, ITooltipFlag tooltipFlag) {
                return tooltip.apply(ingredient);
            }
        };
    }

    public static <T> IIngredientRenderer<T> itemRenderer(
            Supplier<ItemStack> iconSupplier, Function<T, List<String>> tooltip) {
        return new IIngredientRenderer<T>() {
            private ItemStack cached;

            @Override
            public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable T ingredient) {
                if (cached == null) {
                    cached = iconSupplier.get();
                }
                minecraft.getRenderItem().renderItemIntoGUI(cached, xPosition, yPosition);
            }

            @Override
            public List<String> getTooltip(Minecraft minecraft, T ingredient, ITooltipFlag tooltipFlag) {
                return tooltip.apply(ingredient);
            }
        };
    }

    public static <T> JeiResourceAdapter<T> magicAdapter(
            String resourcePath,
            Class<T> ingredientClass,
            SlotLayout layout,
            String helperId,
            Function<T, String> displayName,
            IIngredientRenderer<T> renderer,
            Function<RecipeRequirement<?, ?, ?>, T> factory) {
        ResourceLocation id = new ResourceLocation(MMCEUConstants.MODID, resourcePath);
        return new JeiResourceAdapter<T>() {
            @Override
            public ResourceLocation resourceId() {
                return id;
            }

            @Override
            public Class<T> ingredientClass() {
                return ingredientClass;
            }

            @Override
            public SlotLayout layout() {
                return layout;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<T> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof MagicResourceType.Cost)) {
                    return null;
                }
                T value = factory.apply(req);
                return value == null ? null : RecipeJeiEntry.simple(req, this, Collections.singletonList(value));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration registry) {
                registry.register(
                        ingredientClass, Collections.emptyList(), simpleHelper(helperId, displayName), renderer);
            }

            @Override
            public IIngredientRenderer<T> rendererFor(@Nullable RecipeJeiEntry<T> entry) {
                return renderer;
            }
        };
    }
}
