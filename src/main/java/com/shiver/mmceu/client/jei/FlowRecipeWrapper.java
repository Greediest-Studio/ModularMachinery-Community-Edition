package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.gui.container.UiRect;
import com.shiver.mmceu.client.gui.hatch.PreviewMachineBridge;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IGuiFluidStackGroup;
import mezz.jei.api.gui.IGuiItemStackGroup;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

public final class FlowRecipeWrapper implements IRecipeWrapper, ResourceTypeJeiBridge.Icons {
    private static final ResourceLocation JEI_ICONS =
            new ResourceLocation("mmceu", "textures/gui/jeirecipeicons_ce.png");
    private static final ResourceTypeJeiBridge BRIDGE = new ResourceTypeJeiBridge();
    private static final Gui SPRITES = new Gui();
    private final CompiledRecipe recipe;
    private final Map<ItemRequirementStack, List<ItemStack>> alternatives = new IdentityHashMap<>();
    private FlowRecipeModel model;
    private final Set<Object> bound = Collections.newSetFromMap(new IdentityHashMap<>());
    private final MachineDefinition definition;

    public FlowRecipeWrapper(CompiledRecipe recipe) {
        this(recipe, null);
    }

    FlowRecipeWrapper(CompiledRecipe recipe, MachineDefinition definition) {
        this.recipe = recipe;
        this.definition = definition;
    }

    public CompiledRecipe recipe() {
        return recipe;
    }

    void reset() {
        model = new FlowRecipeModel(recipe, definition == null ? null : definition.meta);
        bound.clear();
    }

    private FlowRecipeModel view() {
        if (model == null) {
            reset();
        }
        return model;
    }

    void bindJeiSlots(IRecipeLayout layout, IDrawable tankOverlay) {
        FlowRecipeModel view = view();
        IGuiItemStackGroup itemGroup = layout.getItemStacks();
        IGuiFluidStackGroup fluidGroup = layout.getFluidStacks();
        if (view.layout.pages == 1) {
            List<RecipeRequirement<?, ?, ?>> items = new ArrayList<>(), fluids = new ArrayList<>();
            itemGroup.addTooltipCallback((index, input, stack, tips) -> {
                tips.addAll(options(items.get(index), FlowRecipeWrapper::translate));
                if (stack.hasTagCompound() && advancedTooltipsEnabled()) {
                    tips.add(stack.getTagCompound().toString());
                }
            });
            fluidGroup.addTooltipCallback((index, input, stack, tips) -> {
                tips.addAll(options(fluids.get(index), FlowRecipeWrapper::translate));
                if (stack.tag != null && advancedTooltipsEnabled()) {
                    tips.add(stack.tag.toString());
                }
            });
            int itemIdx = 0;
            int fluidIdx = 0;
            for (FlowRecipeLayout.Cell cell : view.cells()) {
                RecipeRequirement<?, ?, ?> line = view.line(cell);
                int slotX = cell.bounds.x + (cell.bounds.width - 18) / 2;
                int slotY = cell.bounds.y;
                if (line.stack instanceof ItemRequirementStack stack) {
                    List<ItemStack> list = choices(stack);
                    if (!list.isEmpty()) {
                        items.add(line);
                        bound.add(line);
                        itemGroup.init(itemIdx, cell.input, slotX, slotY);
                        itemGroup.set(itemIdx, list);
                        itemIdx++;
                    }
                } else if (line.stack instanceof FluidRequirementStack stack) {
                    FluidStack fs = fluidStack(stack);
                    fluids.add(line);
                    bound.add(line);
                    fluidGroup.init(
                            fluidIdx,
                            cell.input,
                            slotX + 1,
                            slotY + 1,
                            16,
                            16,
                            Math.max(1, fs.amount),
                            false,
                            tankOverlay);
                    fluidGroup.set(fluidIdx, fs);
                    fluidIdx++;
                }
            }
            NativeJeiResources.bind(layout, view, bound);
            return;
        }
        int idx = 0;
        for (RecipeRequirement<?, ?, ?> line : view.inputs) {
            if (line.stack instanceof ItemRequirementStack stack) {
                List<ItemStack> list = choices(stack);
                if (!list.isEmpty()) {
                    itemGroup.init(idx, true, -10000, -10000);
                    itemGroup.set(idx, list);
                    idx++;
                }
            }
        }
    }

    private static final class Fuels {
        static final List<ItemStack> COMMON = new ArrayList<>();

        static {
            for (ItemStack item : new ItemStack[] {
                new ItemStack(Items.COAL),
                new ItemStack(Items.COAL, 1, 1),
                new ItemStack(Blocks.COAL_BLOCK),
                new ItemStack(Items.BLAZE_ROD),
                new ItemStack(Blocks.PLANKS)
            }) {
                if (ItemRequirementStack.burnTime(item) > 0) {
                    COMMON.add(item);
                }
            }
        }
    }

    List<ItemStack> choices(ItemRequirementStack stack) {
        List<ItemStack> cached = alternatives.get(stack);
        if (cached != null) {
            return cached;
        }
        List<ItemStack> result = new ArrayList<>();
        if (stack.isFuel()) {
            for (ItemStack fuel : Fuels.COMMON) {
                result.add(fuel.copy());
            }
        } else if (stack.item() != null) {
            ItemStack item =
                    new ItemStack(stack.item(), 1, stack.meta() == OreDictionary.WILDCARD_VALUE ? 0 : stack.meta());
            item.setTagCompound(stack.tag());
            result.add(item);
        } else if (stack.oreName() != null) {
            for (ItemStack item : OreDictionary.getOres(stack.oreName(), false)) {
                result.add(item.copy());
            }
        } else {
            for (ItemRequirementStack choice : stack.alternatives()) {
                for (ItemStack item : choices(choice)) {
                    result.add(item.copy());
                }
            }
        }
        var preview = stack.spec == null ? null : stack.spec.previewTag();
        for (ItemStack item : result) {
            if (preview != null) {
                item.setTagCompound(preview.copy());
            }
            if (!stack.isFuel() && (stack.spec == null || !stack.spec.ingredientArray)) {
                item.setCount((int) Math.max(1, Math.min(Integer.MAX_VALUE, stack.maxAmount())));
            }
        }
        alternatives.put(stack, result);
        return result;
    }

    private static FluidStack fluidStack(FluidRequirementStack f) {
        return new FluidStack(f.fluid(), (int) Math.max(1, Math.min(Integer.MAX_VALUE, f.amount())), f.tag());
    }

    @Override
    public void getIngredients(IIngredients ingredients) {
        index(ingredients, view().inputs, true);
        index(ingredients, view().outputs, false);
    }

    private void index(IIngredients ingredients, List<RecipeRequirement<?, ?, ?>> lines, boolean input) {
        List<List<ItemStack>> items = new ArrayList<>();
        List<FluidStack> fluids = new ArrayList<>();
        for (RecipeRequirement<?, ?, ?> r : lines) {
            if (r.stack instanceof ItemRequirementStack) {
                List<ItemStack> list = choices((ItemRequirementStack) r.stack);
                if (!list.isEmpty()) {
                    items.add(list);
                }
            }
            if (r.stack instanceof FluidRequirementStack) {
                fluids.add(fluidStack((FluidRequirementStack) r.stack));
            }
        }
        NativeJeiResources.index(ingredients, lines, input);
        if (input) {
            ingredients.setInputLists(VanillaTypes.ITEM, items);
            ingredients.setInputs(VanillaTypes.FLUID, fluids);
        } else {
            ingredients.setOutputLists(VanillaTypes.ITEM, items);
            ingredients.setOutputs(VanillaTypes.FLUID, fluids);
        }
    }

    @Override
    public void drawInfo(Minecraft mc, int width, int height, int mouseX, int mouseY) {
        FlowRecipeModel view = view();
        FlowRecipeLayout layout = view.layout;
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        String title = definition == null ? recipe.machineId.getPath() : definition.meta.localizedName();
        String header = view.formatHeader(FlowRecipeWrapper::translate);
        mc.fontRenderer.drawString(
                mc.fontRenderer.trimStringToWidth(header + " · " + title, layout.header.width),
                layout.header.x,
                layout.header.y + 1,
                0x404040);
        List<String> summary = view.details(FlowRecipeWrapper::translate);
        summary.addAll(view.conditions);
        int first = layout.pages == 1 ? 1 : 0;
        if (summary.size() > first) {
            int offset = first + (int) ((System.currentTimeMillis() / 3200) % (summary.size() - first));
            String hint = String.join(" · ", summary.subList(offset, summary.size()));
            mc.fontRenderer.drawString(
                    mc.fontRenderer.trimStringToWidth(hint, layout.conditions.width),
                    layout.conditions.x,
                    layout.conditions.y + 1,
                    0x605080);
        }
        if (layout.pages == 1) {
            tiny(mc, summary.get(0), layout.details.x, layout.details.y + 5, layout.details.width, 0xff404040);
        }
        mc.getTextureManager().bindTexture(JEI_ICONS);
        energy(layout.energyIn);
        energy(layout.energyOut);

        mc.getTextureManager().bindTexture(JEI_ICONS);
        int arrowX = layout.arrow.x + (layout.arrow.width - 22) / 2;
        int arrowY = layout.arrow.y + (layout.arrow.height - 15) / 2;
        SPRITES.drawTexturedModalRect(arrowX, arrowY, 72, 0, 22, 15);
        int progress = (int) ((Minecraft.getSystemTime() / 50 % Math.max(1, recipe.durationTicks) + 1)
                * 22
                / Math.max(1, recipe.durationTicks));
        SPRITES.drawTexturedModalRect(arrowX, arrowY, 72, 15, progress, 15);

        for (FlowRecipeLayout.Cell cell : view.cells()) {
            UiRect r = cell.bounds;
            RecipeRequirement<?, ?, ?> line = view.line(cell);
            int slotX = r.x + (r.width - 18) / 2;
            int slotY = r.y;
            mc.getTextureManager().bindTexture(JEI_ICONS);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            SPRITES.drawTexturedModalRect(slotX, slotY, 54, 0, 18, 18);

            if (!bound.contains(line)) {
                String magic = ResourceTypeJeiBridge.magicKey(line);
                if (!magic.isEmpty()) {
                    Gui.drawRect(slotX + 1, slotY + 1, slotX + 17, slotY + 17, 0xff292536);
                    String glyph = translate(magic + ".icon");
                    mc.fontRenderer.drawString(
                            glyph,
                            slotX + 9 - mc.fontRenderer.getStringWidth(glyph) / 2,
                            slotY + 5,
                            ResourceTypeJeiBridge.color(line));
                } else {
                    BRIDGE.render(line, slotX + 1, slotY + 1, this);
                }
                if (line.stack instanceof FluidRequirementStack) {
                    mc.getTextureManager().bindTexture(JEI_ICONS);
                    GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                    SPRITES.drawTexturedModalRect(slotX, slotY, 0, 0, 18, 18);
                }
            }
            String badge = ResourceTypeJeiBridge.badge(line);
            String amount = ResourceTypeJeiBridge.displayAmount(line);
            tiny(mc, amount + (badge.isEmpty() ? "" : " " + badge), r.x, r.y + 18, r.width, 0xFF404040);
        }

        if (layout.pages > 1) {
            drawVanillaBtn(mc, layout.previous, "<", view.page() > 0, mouseX, mouseY);
            drawVanillaBtn(mc, layout.next, ">", view.page() + 1 < layout.pages, mouseX, mouseY);
            String pg = (view.page() + 1) + "/" + layout.pages;
            mc.fontRenderer.drawString(
                    pg,
                    layout.number.x + (layout.number.width - mc.fontRenderer.getStringWidth(pg)) / 2,
                    layout.number.y + 3,
                    0x404040);
        }
        drawVanillaBtn(mc, layout.preview, I18n.format("gui.preview.tab.materials"), true, mouseX, mouseY);
        drawVanillaBtn(mc, layout.project, I18n.format("gui.preview.button.project"), true, mouseX, mouseY);
    }

    private static void energy(UiRect bar) {
        if (bar == null) {
            return;
        }
        SPRITES.drawTexturedModalRect(bar.x, bar.y, 36, 0, 18, 54);
        SPRITES.drawTexturedModalRect(bar.x, bar.y, 18, 0, 18, 54);
    }

    private static void drawVanillaBtn(Minecraft mc, UiRect r, String label, boolean enabled, int mx, int my) {
        boolean hovered = enabled && r.contains(mx, my);
        int bg = !enabled ? 0xFFA0A0A0 : hovered ? 0xFFD8D8D8 : 0xFFC6C6C6;
        Gui.drawRect(r.x, r.y, r.right(), r.bottom(), 0xFF373737);
        Gui.drawRect(r.x, r.y, r.right() - 1, r.bottom() - 1, 0xFFFFFFFF);
        Gui.drawRect(r.x + 1, r.y + 1, r.right() - 1, r.bottom() - 1, bg);
        String trimmed = mc.fontRenderer.trimStringToWidth(label, Math.max(4, r.width - 4));
        int tx = r.x + (r.width - mc.fontRenderer.getStringWidth(trimmed)) / 2;
        int ty = r.y + (r.height - mc.fontRenderer.FONT_HEIGHT) / 2;
        mc.fontRenderer.drawString(trimmed, tx, ty, enabled ? 0x202020 : 0x707070);
    }

    private static void tiny(Minecraft mc, String text, int x, int y, int width, int color) {
        int length = mc.fontRenderer.getStringWidth(text);
        float scale = Math.min(0.6f, (float) width / Math.max(1, length));
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x + (width - length * scale) / 2, y, 0);
            GlStateManager.scale(scale, scale, 1);
            mc.fontRenderer.drawString(text, 0, 0, color);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    @Override
    public void drawText(String text, int x, int y, int color) {
        tiny(Minecraft.getMinecraft(), text, x, y + 5, 16, color);
    }

    private ItemStack current(ItemRequirementStack stack) {
        List<ItemStack> choices = choices(stack);
        return choices.isEmpty()
                ? ItemStack.EMPTY
                : choices.get((int) (System.currentTimeMillis() / 1000 % choices.size()));
    }

    @Override
    public void item(ItemRequirementStack stack, int x, int y) {
        ItemStack item = current(stack);
        if (item.isEmpty()) {
            drawText("?", x, y, 0xFF404040);
            return;
        }
        RenderHelper.enableGUIStandardItemLighting();
        try {
            Minecraft.getMinecraft().getRenderItem().renderItemAndEffectIntoGUI(item, x, y);
        } finally {
            RenderHelper.disableStandardItemLighting();
        }
    }

    @Override
    public void fluid(FluidRequirementStack stack, int x, int y) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        FluidStack f = fluidStack(stack);
        int rgb = stack.fluid().getColor(f);
        GlStateManager.color(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, 1);
        try {
            SPRITES.drawTexturedModalRect(
                    x,
                    y,
                    mc.getTextureMapBlocks()
                            .getAtlasSprite(stack.fluid().getStill(f).toString()),
                    16,
                    16);
        } finally {
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    static boolean advancedTooltipsEnabled() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            return mc != null && mc.gameSettings != null && mc.gameSettings.advancedItemTooltips;
        } catch (LinkageError | RuntimeException headless) {
            return false;
        }
    }

    static String translate(String key, Object... values) {
        try {
            return I18n.hasKey(key) ? I18n.format(key, values) : key;
        } catch (NullPointerException headless) {
            return key;
        }
    }

    private static String range(ItemRequirementStack stack) {
        return (stack.minAmount() == stack.maxAmount() ? "" : stack.minAmount() + "~") + stack.maxAmount();
    }

    private static String percent(float value) {
        return new BigDecimal(Float.toString(value))
                        .movePointRight(2)
                        .stripTrailingZeros()
                        .toPlainString() + "%";
    }

    static List<String> options(RecipeRequirement<?, ?, ?> line, BiFunction<String, Object[], String> tr) {
        List<String> tips = new ArrayList<>();
        final String io = tr.apply(
                "craftcheck.item." + (line.io == com.shiver.mmceu.api.hatch.HatchRole.INPUT ? "input" : "output"),
                new Object[0]);
        String unit =
                "gas".equals(line.type.id().getPath()) || line.stack instanceof FluidRequirementStack ? " mB" : "";
        tips.add(io + " " + ResourceTypeJeiBridge.displayAmount(line) + unit + (line.perTick ? "/t" : ""));
        if (!line.selectorTag.isEmpty()) {
            tips.add("#" + line.selectorTag);
        }
        if (line.chance < 1) {
            tips.add(tr.apply("jei.mmceu.chance", new Object[] {percent(line.chance)}));
        }
        if (line.stack instanceof MagicResourceType.Cost c) {
            if (!c.variant.isEmpty()) {
                tips.add(tr.apply(c.variant, new Object[0]));
            }
            if (c.min > Integer.MIN_VALUE || c.max < Integer.MAX_VALUE) {
                tips.add(tr.apply("jei.mmceu.bounds", new Object[] {c.min, c.max}));
            }
        }
        if (!(line.stack instanceof ItemRequirementStack s)) {
            return tips;
        }
        if (s.isFuel()) {
            tips.add(tr.apply("jei.mmceu.burn", new Object[] {s.amount()}));
        }
        ItemSpec spec = s.spec;
        if (spec == null) {
            return tips;
        }
        if (spec.previewTag() != null && s.tag() != null && !spec.previewTag().equals(s.tag())) {
            tips.add("NBT " + s.tag());
        }
        if (spec.consumeDurability > 0) {
            tips.add(tr.apply("jei.mmceu.wear", new Object[] {spec.consumeDurability}));
        }
        if (spec.catalystSpec != null) {
            var cat = spec.catalystSpec;
            tips.add(tr.apply("jei.mmceu.catalyst", new Object[0]));
            tips.add(tr.apply(
                    "jei.mmceu." + (line.chance == 0 ? "reuse" : cat.consumePerParallel ? "each" : "once"),
                    new Object[0]));
            for (String tip : cat.tooltips) {
                tips.add(tr.apply(tip, new Object[0]));
            }
            for (var mod : cat.modifiers) {
                String key = mod.target().getPath();
                String target = tr.apply("jei.mmceu." + key, new Object[0]);
                if (target.equals("jei.mmceu." + key)) {
                    target = key;
                }
                String effect = (mod.multiply() ? "×" : mod.value() >= 0 ? "+" : "") + (float) mod.value();
                String detail = target + " " + effect;
                if (mod.chance()) {
                    detail = tr.apply("jei.mmceu.chance", new Object[] {detail});
                }
                tips.add(tr.apply("craftcheck.item." + (mod.input() ? "input" : "output"), new Object[0]) + " "
                        + detail);
            }
        }
        if (spec.ingredientArray) {
            tips.add(tr.apply("jei.mmceu." + (spec.randomItemOutput ? "pool" : "alternatives"), new Object[0]));
            for (ItemRequirementStack member : s.alternatives()) {
                String name = member.oreName();
                if (name == null) {
                    ItemStack item = new ItemStack(
                            member.item(), 1, member.meta() == OreDictionary.WILDCARD_VALUE ? 0 : member.meta());
                    item.setTagCompound(member.spec.previewTag() == null ? member.tag() : member.spec.previewTag());
                    name = item.getDisplayName();
                }
                String weight = spec.randomItemOutput
                        ? tr.apply("jei.mmceu.weight", new Object[] {member.spec.chance})
                        : percent(member.spec.chance);
                tips.add("  " + name + " ×" + range(member) + "  " + weight);
            }
        }
        return tips;
    }

    @Override
    public List<String> getTooltipStrings(int x, int y) {
        FlowRecipeModel view = view();
        FlowRecipeLayout layout = view.layout;
        boolean input = layout.energyIn != null && layout.energyIn.contains(x, y);
        if (input || layout.energyOut != null && layout.energyOut.contains(x, y)) {
            FlowRecipeModel.Energy cost = input ? view.inputEnergy : view.outputEnergy;
            var energy = com.shiver.mmceu.core.config.MMCEUConfig.current.client.energyUnit;
            if (!com.shiver.mmceu.core.config.MMCEUConfig.current.client.showEnergy(energy))
                return java.util.Collections.emptyList();
            return java.util.Arrays.asList(
                    translate(input ? "craftcheck.item.input" : "craftcheck.item.output") + " "
                            + energy.display(cost.perTick()) + " " + energy.label() + "/t",
                    translate("jei.mmceu.total", energy.display(cost.total(recipe.durationTicks)), energy.label()));
        }
        if (layout.header.contains(x, y)
                || layout.conditions.contains(x, y)
                || layout.arrow.contains(x, y)
                || layout.pages == 1 && layout.details.contains(x, y)) {
            List<String> tips = view.details(FlowRecipeWrapper::translate);
            tips.add(view.formatHeader(FlowRecipeWrapper::translate));
            tips.addAll(view.conditions);
            tips.add(recipe.id.toString());
            return tips;
        }
        for (FlowRecipeLayout.Cell cell : view.cells()) {
            if (!cell.bounds.contains(x, y)) {
                continue;
            }
            var line = view.line(cell);
            if (bound.contains(line) && y < cell.bounds.y + 18) {
                return Collections.emptyList();
            }
            return tooltip(line, FlowRecipeWrapper::translate);
        }
        return Collections.emptyList();
    }

    List<String> tooltip(RecipeRequirement<?, ?, ?> line, BiFunction<String, Object[], String> tr) {
        List<String> tips = new ArrayList<>();
        if (line.stack instanceof ItemRequirementStack s) {
            ItemStack item = current(s);
            tips.add(
                    item.isEmpty()
                            ? (s.oreName() == null ? line.type.id().getPath() : s.oreName())
                            : item.getDisplayName() + " ×" + item.getCount());
            if (item.hasTagCompound()) {
                tips.add(item.getTagCompound().toString());
            }
        } else if (line.stack instanceof FluidRequirementStack s) {
            FluidStack fluid = fluidStack(s);
            tips.add(fluid.getLocalizedName() + " " + s.amount() + " mB");
            if (fluid.tag != null) {
                tips.add(fluid.tag.toString());
            }
        } else {
            String key = ResourceTypeJeiBridge.magicKey(line);
            String detail = ResourceTypeJeiBridge.description(line);
            if (!key.isEmpty()) {
                tips.add(tr.apply(key, new Object[0]));
                if (!(line.stack instanceof MagicResourceType.Cost)) {
                    tips.add(detail);
                }
            } else {
                tips.add(detail.isEmpty() ? line.type.id().toString() : detail);
            }
        }
        tips.addAll(options(line, tr));
        return tips;
    }

    @Override
    public boolean handleClick(Minecraft mc, int x, int y, int button) {
        if (button != 0) {
            return false;
        }
        return view().click(
                        x,
                        y,
                        () -> {
                            ItemStack blueprint = new ItemStack(ModContent.blueprint());
                            ItemBlueprint.setAssociatedMachine(blueprint, recipe.machineId);
                            FlowJeiPlugin.jeiRuntime
                                    .getRecipesGui()
                                    .show(FlowJeiPlugin.recipeRegistry.createFocus(IFocus.Mode.OUTPUT, blueprint));
                        },
                        () -> {
                            MachineDefinition machine = PreviewMachineBridge.resolve(recipe.machineId);
                            if (machine != null
                                    && mc.world != null
                                    && WorldPreviewManager.INSTANCE.startPreview(
                                            machine, 1, mc.world.getTotalWorldTime())) {
                                mc.player.closeScreen();
                            }
                        });
    }
}
