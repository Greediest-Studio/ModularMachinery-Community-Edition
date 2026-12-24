package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.core.block.ModContent;

import com.shiver.mmceu.core.item.ItemBlueprint;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.gui.PixelCanvas;
import com.shiver.mmceu.client.gui.PixelTheme;
import com.shiver.mmceu.client.gui.UiRect;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.client.gui.PreviewMachineBridge;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** JEI indexing, rendering and clicks share one set of compiled requirements. */
public final class FlowRecipeWrapper implements IRecipeWrapper, ResourceTypeJeiBridge.Icons {
    private static final ResourceTypeJeiBridge BRIDGE = new ResourceTypeJeiBridge();
    private static final Gui SPRITES = new Gui();
    private final CompiledRecipe recipe;
    private final Map<ItemRequirementStack, List<ItemStack>> alternatives = new IdentityHashMap<>();
    private FlowRecipeModel model;

    public FlowRecipeWrapper(CompiledRecipe recipe) { this.recipe = recipe; }
    void reset() { model = new FlowRecipeModel(recipe); }
    private FlowRecipeModel view() {
        if (model == null) reset();
        return model;
    }

    private List<ItemStack> choices(ItemRequirementStack stack) {
        List<ItemStack> cached = alternatives.get(stack);
        if (cached != null) return cached;
        List<ItemStack> result = new ArrayList<>();
        if (stack.item() != null) {
            ItemStack item = new ItemStack(stack.item(), 1, stack.meta() == OreDictionary.WILDCARD_VALUE ? 0 : stack.meta());
            item.setTagCompound(stack.tag());
            result.add(item);
        } else if (stack.oreName() != null) {
            for (ItemStack item : OreDictionary.getOres(stack.oreName(), false)) result.add(item.copy());
        } else {
            for (ItemRequirementStack choice : stack.alternatives()) {
                for (ItemStack item : choices(choice)) result.add(item.copy());
            }
        }
        for (ItemStack item : result) item.setCount((int) Math.max(1, Math.min(Integer.MAX_VALUE, stack.amount())));
        alternatives.put(stack, result);
        return result;
    }
    private static FluidStack fluidStack(FluidRequirementStack f) {
        return new FluidStack(f.fluid(), (int) Math.max(1, Math.min(Integer.MAX_VALUE, f.amount())), f.tag());
    }
    @Override public void getIngredients(IIngredients ingredients) {
        index(ingredients, view().inputs, true);
        index(ingredients, view().outputs, false);
    }
    private void index(IIngredients ingredients, List<RecipeRequirement<?, ?, ?>> lines, boolean input) {
        List<List<ItemStack>> items = new ArrayList<>();
        List<FluidStack> fluids = new ArrayList<>();
        for (RecipeRequirement<?, ?, ?> r : lines) {
            if (r.stack instanceof ItemRequirementStack) {
                List<ItemStack> list = choices((ItemRequirementStack) r.stack);
                if (!list.isEmpty()) items.add(list);
            }
            if (r.stack instanceof FluidRequirementStack) fluids.add(fluidStack((FluidRequirementStack) r.stack));
        }
        if (input) {
            ingredients.setInputLists(VanillaTypes.ITEM, items);
            ingredients.setInputs(VanillaTypes.FLUID, fluids);
        } else {
            ingredients.setOutputLists(VanillaTypes.ITEM, items);
            ingredients.setOutputs(VanillaTypes.FLUID, fluids);
        }
    }

    @Override public void drawInfo(Minecraft mc, int width, int height, int mouseX, int mouseY) {
        FlowRecipeModel view = view();
        FlowRecipeLayout layout = view.layout;
        PixelCanvas canvas = new PixelCanvas(mc.fontRenderer, 0, 0);
        canvas.bevel(layout.canvas, false, PixelTheme.PANEL);
        canvas.text(layout.header, view.header, PixelTheme.INK);
        String summary = view.conditions.isEmpty() ? recipe.machineId.toString() : String.join(" · ", view.conditions);
        if (!view.conditions.isEmpty() && mc.fontRenderer.getStringWidth(summary) > layout.conditions.width - 4) {
            summary = "条件 ×" + view.conditions.size() + "  " + summary;
        }
        canvas.text(layout.conditions, summary, PixelTheme.SHADOW);
        canvas.bevel(layout.arrow, true, PixelTheme.WELL);
        int progress = (int) ((Minecraft.getSystemTime() / 50 % recipe.durationTicks + 1) * 18 / recipe.durationTicks);
        canvas.fill(new UiRect(layout.arrow.x + 1, layout.arrow.y + 1, progress, 10), PixelTheme.ACCENT);
        canvas.text(layout.arrow, "→", PixelTheme.INK);
        for (FlowRecipeLayout.Cell cell : view.cells()) {
            UiRect r = cell.bounds;
            RecipeRequirement<?, ?, ?> line = view.line(cell);
            canvas.bevel(r, true, r.contains(mouseX, mouseY) ? PixelTheme.ACCENT : PixelTheme.WELL);
            BRIDGE.render(line, r.x + 4, r.y + 1, this);
            String badge = ResourceTypeJeiBridge.badge(line);
            String amount = ResourceTypeJeiBridge.displayAmount(line);
            tiny(mc, amount + (badge.isEmpty() ? "" : " " + badge), r.x + 1, r.y + 17, 22, 0xffffffff);
        }
        button(canvas, layout.previous, "<", view.page() > 0, mouseX, mouseY);
        button(canvas, layout.next, ">", view.page() + 1 < layout.pages, mouseX, mouseY);
        canvas.text(layout.number, (view.page() + 1) + "/" + layout.pages, PixelTheme.INK);
        button(canvas, layout.preview, "结构预览", true, mouseX, mouseY);
        button(canvas, layout.project, "世界投影", true, mouseX, mouseY);
    }
    private static void button(PixelCanvas canvas, UiRect r, String label, boolean enabled, int x, int y) {
        canvas.bevel(r, false, enabled && r.contains(x, y) ? PixelTheme.ACCENT : PixelTheme.PANEL);
        canvas.text(r, label, enabled ? PixelTheme.INK : PixelTheme.WELL);
    }
    private static void tiny(Minecraft mc, String text, int x, int y, int width, int color) {
        int length = mc.fontRenderer.getStringWidth(text);
        float scale = Math.min(.6f, (float) width / Math.max(1, length));
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x + (width - length * scale) / 2, y, 0);
            GlStateManager.scale(scale, scale, 1);
            mc.fontRenderer.drawStringWithShadow(text, 0, 0, color);
        } finally { GlStateManager.popMatrix(); }
    }
    @Override public void drawText(String text, int x, int y, int color) {
        tiny(Minecraft.getMinecraft(), text, x, y + 5, 16, color);
    }
    private ItemStack current(ItemRequirementStack stack) {
        List<ItemStack> choices = choices(stack);
        return choices.isEmpty() ? ItemStack.EMPTY : choices.get((int) (Minecraft.getSystemTime() / 1000 % choices.size()));
    }
    @Override public void item(ItemRequirementStack stack, int x, int y) {
        ItemStack item = current(stack);
        if (item.isEmpty()) { drawText("?", x, y, 0xffffeeee); return; }
        RenderHelper.enableGUIStandardItemLighting();
        try { Minecraft.getMinecraft().getRenderItem().renderItemAndEffectIntoGUI(item, x, y); }
        finally { RenderHelper.disableStandardItemLighting(); }
    }
    @Override public void fluid(FluidRequirementStack stack, int x, int y) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        FluidStack f = fluidStack(stack);
        int rgb = stack.fluid().getColor(f);
        GlStateManager.color(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, 1);
        try {
            SPRITES.drawTexturedModalRect(x, y, mc.getTextureMapBlocks().getAtlasSprite(stack.fluid().getStill(f).toString()), 16, 16);
        } finally { GlStateManager.color(1, 1, 1, 1); }
    }

    @Override public List<String> getTooltipStrings(int x, int y) {
        FlowRecipeModel view = view();
        if (view.layout.header.contains(x, y)) return Arrays.asList(recipe.machineId.toString(), view.header, recipe.id.toString());
        if (view.layout.conditions.contains(x, y)) return view.conditions.isEmpty()
                ? Collections.singletonList(recipe.machineId.toString()) : view.conditions;
        for (FlowRecipeLayout.Cell cell : view.cells()) {
            if (!cell.bounds.contains(x, y)) continue;
            RecipeRequirement<?, ?, ?> line = view.line(cell);
            String name = ResourceTypeJeiBridge.description(line);
            if (name.isEmpty()) name = line.type.id().toString();
            if (line.stack instanceof ItemRequirementStack) {
                ItemRequirementStack stack = (ItemRequirementStack) line.stack;
                name = stack.oreName() == null ? current(stack).getDisplayName() : stack.oreName();
            } else if (line.stack instanceof FluidRequirementStack) name = fluidStack((FluidRequirementStack) line.stack).getLocalizedName();
            return Arrays.asList(name, (cell.input ? "输入 " : "输出 ") + ResourceTypeJeiBridge.displayAmount(line)
                    + " " + ResourceTypeJeiBridge.badge(line), line.type.id().toString());
        }
        return Collections.emptyList();
    }

    @Override public boolean handleClick(Minecraft mc, int x, int y, int button) {
        if (button != 0) return false;
        return view().click(x, y, () -> {
            ItemStack blueprint = new ItemStack(ModContent.blueprint());
            ItemBlueprint.setAssociatedMachine(blueprint, recipe.machineId);
            FlowJeiPlugin.jeiRuntime.getRecipesGui().show(FlowJeiPlugin.recipeRegistry.createFocus(IFocus.Mode.OUTPUT, blueprint));
        }, () -> {
            MachineDefinition machine = PreviewMachineBridge.resolve(recipe.machineId);
            if (machine != null && mc.world != null
                    && WorldPreviewManager.INSTANCE.startPreview(machine, 1, mc.world.getTotalWorldTime())) {
                mc.player.closeScreen();
            }
        });
    }
}
