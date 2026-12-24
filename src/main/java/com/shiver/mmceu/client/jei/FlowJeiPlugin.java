package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.gui.HatchGui;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ReloadListener;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.IJeiRuntime;
import mezz.jei.api.JEIPlugin;
import mezz.jei.api.recipe.IRecipeCategoryRegistration;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

@JEIPlugin
public final class FlowJeiPlugin implements IModPlugin, ReloadListener {
    public static IJeiRuntime jeiRuntime;
    public static mezz.jei.api.IRecipeRegistry recipeRegistry;

    public static void addItemStackToBookmarkList(net.minecraft.item.ItemStack stack) {
        if (jeiRuntime == null || stack.isEmpty()) return;
        try {
            java.lang.reflect.Field handler = mezz.jei.Internal.class.getDeclaredField("inputHandler");
            java.lang.reflect.Field list = mezz.jei.input.InputHandler.class.getDeclaredField("bookmarkList");
            handler.setAccessible(true);
            list.setAccessible(true);
            Object input = handler.get(null);
            if (input == null) return;
            if (!mezz.jei.config.Config.isBookmarkOverlayEnabled()) mezz.jei.config.Config.toggleBookmarkEnabled();
            ((mezz.jei.bookmarks.BookmarkList) list.get(input)).add(stack);
        } catch (ReflectiveOperationException | LinkageError e) {
            com.shiver.mmceu.MMCEUMod.LOG.warn("JEI bookmark support unavailable", e);
        }
    }
    private final List<FlowRecipeWrapper> wrappers = new ArrayList<>();
    private final List<StructurePreviewWrapper> previews = new ArrayList<>();
    // RegistryHolder uses weak listeners. Retain only the current JEI runtime's listener.
    private static FlowJeiPlugin active;
    private IJeiRuntime runtime;
    private long generation;

    @Override public void registerItemSubtypes(mezz.jei.api.ISubtypeRegistry registry) {
        net.minecraft.item.Item item = com.shiver.mmceu.core.block.ModContent.blueprint();
        if (item instanceof com.shiver.mmceu.core.item.ItemBlueprint)
            registry.registerSubtypeInterpreter(item, stack -> {
                net.minecraft.util.ResourceLocation key = com.shiver.mmceu.core.item.ItemBlueprint.getAssociatedMachineKey(stack);
                return key == null ? mezz.jei.api.ISubtypeRegistry.ISubtypeInterpreter.NONE : key.toString();
            });
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registry) {
        mezz.jei.api.IGuiHelper gui = registry.getJeiHelpers().getGuiHelper();
        registry.addRecipeCategories(new FlowRecipeCategory(gui.createBlankDrawable(FlowRecipeLayout.WIDTH, FlowRecipeLayout.HEIGHT)),
                new StructurePreviewCategory(gui.createBlankDrawable(184, 220)));
    }
    @Override public void register(IModRegistry registry) {
        registry.addGhostIngredientHandler(HatchGui.class, new HatchGhostHandler());
        wrappers.clear();
        previews.clear();
        RegistrySnapshot current = RegistryHolder.GLOBAL.current();
        if (current != null) populate(current);
        registry.addRecipes(wrappers, FlowRecipeCategory.UID);
        registry.addRecipes(previews, StructurePreviewCategory.UID);
    }
    private void populate(RegistrySnapshot current) {
        generation = current.snapshotVersion;
        current.machines.values().forEach(machine -> previews.add(new StructurePreviewWrapper(machine)));
        for (CompiledRecipeBook book : current.books.values()) {
            for (int i = 0; i < book.size(); i++) wrappers.add(new FlowRecipeWrapper(book.at(i)));
        }
    }
    @Override public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (active != null) RegistryHolder.GLOBAL.unregister(active);
        active = this;
        this.runtime = jeiRuntime = runtime;
        recipeRegistry = runtime.getRecipeRegistry();
        RegistryHolder.GLOBAL.register(this);
        if (RegistryHolder.GLOBAL.current() != null) onRegistryReloaded(RegistryHolder.GLOBAL.current());
    }
    @Override public void onRegistryReloaded(RegistrySnapshot next) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            if (active != this || next.snapshotVersion <= generation || next != RegistryHolder.GLOBAL.current()) return;
            for (FlowRecipeWrapper wrapper : wrappers) runtime.getRecipeRegistry().removeRecipe(wrapper, FlowRecipeCategory.UID);
            for (StructurePreviewWrapper preview : previews)
                runtime.getRecipeRegistry().removeRecipe(preview, StructurePreviewCategory.UID);
            wrappers.clear();
            previews.clear();
            populate(next);
            for (StructurePreviewWrapper preview : previews)
                runtime.getRecipeRegistry().addRecipe(preview, StructurePreviewCategory.UID);
            for (FlowRecipeWrapper wrapper : wrappers) runtime.getRecipeRegistry().addRecipe(wrapper, FlowRecipeCategory.UID);
        });
    }
}
