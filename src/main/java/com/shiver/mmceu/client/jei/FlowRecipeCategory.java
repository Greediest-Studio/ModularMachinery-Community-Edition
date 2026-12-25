package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IRecipeCategory;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Per-machine (and optional {@code MachineJEICategory} sub-category) JEI recipe category.
 * Uses {@code mmceu.recipes.<machine>} and {@code mmceu.recipes.<machine>.<subKey>} UIDs.
 */
public final class FlowRecipeCategory implements IRecipeCategory<FlowRecipeWrapper> {
    public static final String UID_PREFIX = "mmceu.recipes.";
    public static final String FALLBACK_UID = "mmceu.recipes.dynamic";

    private final String uid;
    private final String title;
    private final IDrawable background;
    @Nullable private final IDrawable icon;
    @Nullable private final IDrawable tankOverlay;
    @Nullable private final ResourceLocation machineId;
    private final String subKey;
    private final ItemStack iconStack;

    public FlowRecipeCategory(String uid, String title, IDrawable background,
                              @Nullable IDrawable icon, @Nullable IDrawable tankOverlay,
                              @Nullable ResourceLocation machineId, String subKey, ItemStack iconStack) {
        this.uid = Objects.requireNonNull(uid);
        this.title = title == null ? "" : title;
        this.background = Objects.requireNonNull(background);
        this.icon = icon;
        this.tankOverlay = tankOverlay;
        this.machineId = machineId;
        this.subKey = subKey == null ? "" : subKey;
        this.iconStack = iconStack == null ? ItemStack.EMPTY : iconStack.copy();
    }

    public static String uidFor(ResourceLocation machineId, @Nullable String subKey) {
        ResourceLocation norm = NamespaceAliases.normalize(machineId);
        String base = "mmceu".equals(norm.getNamespace())
                ? norm.getPath()
                : norm.getNamespace() + "." + norm.getPath();
        return subKey == null || subKey.isEmpty() ? UID_PREFIX + base : UID_PREFIX + base + "." + subKey;
    }

    public static boolean isMachineRecipeCategory(@Nullable String uid) {
        return uid != null && (uid.startsWith(UID_PREFIX) || uid.contains("modularmachinery.recipe"));
    }

    @Nullable public ResourceLocation machineId() { return machineId; }
    public String subKey() { return subKey; }
    public ItemStack iconStack() { return iconStack; }

    @Override public String getUid() { return uid; }
    @Override public String getTitle() {
        return title.isEmpty() ? I18n.format("jei.category.mmceu.recipes") : title;
    }
    @Override public String getModName() { return "MMCEU"; }
    @Override public IDrawable getBackground() { return background; }
    @Nullable @Override public IDrawable getIcon() { return icon; }

    @Override public void setRecipe(IRecipeLayout layout, FlowRecipeWrapper wrapper, IIngredients ingredients) {
        wrapper.reset();
        wrapper.bindJeiSlots(layout, tankOverlay);
    }
}
