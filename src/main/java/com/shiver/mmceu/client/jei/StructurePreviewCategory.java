package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.Objects;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IRecipeCategory;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

final class StructurePreviewCategory implements IRecipeCategory<StructurePreviewWrapper> {
    static final String UID = "modularmachinery.preview";
    static final String UID_PREFIX = "modularmachinery.preview.";

    private final String uid;
    private final String title;
    private final IDrawable background;

    @Nullable
    private final IDrawable icon;

    @Nullable
    private final ResourceLocation machineId;

    StructurePreviewCategory(IDrawable background) {
        this(UID, "", background, null, null);
    }

    StructurePreviewCategory(
            String uid,
            String title,
            IDrawable background,
            @Nullable IDrawable icon,
            @Nullable ResourceLocation machineId) {
        this.uid = Objects.requireNonNull(uid);
        this.title = title == null ? "" : title;
        this.background = Objects.requireNonNull(background);
        this.icon = icon;
        this.machineId = machineId;
    }

    static String uidFor(ResourceLocation machineId) {
        ResourceLocation norm = NamespaceAliases.normalize(machineId);
        return UID_PREFIX + norm.getPath();
    }

    @Nullable
    ResourceLocation machineId() {
        return machineId;
    }

    @Override
    public String getUid() {
        return uid;
    }

    @Override
    public String getTitle() {
        return title.isEmpty() ? I18n.format("jei.category.mmceu.preview") : title;
    }

    @Override
    public String getModName() {
        return "MMCEU";
    }

    @Override
    public IDrawable getBackground() {
        return background;
    }

    @Nullable
    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayout layout, StructurePreviewWrapper wrapper, IIngredients ingredients) {}
}
