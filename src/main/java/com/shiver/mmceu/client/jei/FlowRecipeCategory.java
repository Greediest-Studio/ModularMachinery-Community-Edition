package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IGuiIngredientGroup;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class FlowRecipeCategory implements IRecipeCategory<FlowRecipeWrapper> {
    public static final String UID_PREFIX = "modularmachinery.recipes.";
    public static final String FALLBACK_UID = "modularmachinery.recipes.dynamic";

    final LinkedList<RecipeLayoutPart<?>> inputComponents = new LinkedList<>();
    final LinkedList<RecipeLayoutPart<?>> outputComponents = new LinkedList<>();

    private final String uid;
    private final String title;
    private final String subKey;
    private final ItemStack iconStack;

    @Nullable
    private final ResourceLocation machineId;

    @Nullable
    private final IGuiHelper guiHelper;

    @Nullable
    private IDrawable iconDrawable;

    @Nullable
    private MachineDefinition definition;

    int realHeight;
    int realWidth;
    Rectangle rectangleProcessArrow;
    Point offsetProcessArrow;
    private IDrawable sizeEmptyDrawable;

    public FlowRecipeCategory(
            String uid,
            String title,
            @Nullable IGuiHelper guiHelper,
            @Nullable IDrawable icon,
            @Nullable ResourceLocation machineId,
            String subKey,
            ItemStack iconStack,
            @Nullable MachineDefinition definition,
            Iterable<CompiledRecipe> recipes) {
        this.uid = Objects.requireNonNull(uid);
        this.title = title == null ? "" : title;
        this.guiHelper = guiHelper;
        this.iconDrawable = icon;
        this.machineId = machineId;
        this.subKey = subKey == null ? "" : subKey;
        this.iconStack = iconStack == null ? ItemStack.EMPTY : iconStack.copy();
        this.definition = definition;

        updateIconDrawable();
        reloadCategory(recipes, definition);
    }

    public static String uidFor(ResourceLocation machineId, @Nullable String subKey) {
        ResourceLocation norm = NamespaceAliases.normalize(machineId);
        String base = norm.getPath();
        return subKey == null || subKey.isEmpty() ? UID_PREFIX + base : UID_PREFIX + base + "." + subKey;
    }

    public static boolean isMachineRecipeCategory(@Nullable String uid) {
        return uid != null && uid.startsWith(UID_PREFIX);
    }

    private void updateIconDrawable() {
        if (this.iconDrawable == null && !this.iconStack.isEmpty() && this.guiHelper != null) {
            this.iconDrawable = this.guiHelper.createDrawableIngredient(this.iconStack);
        }
    }

    public void reloadCategory(Iterable<CompiledRecipe> recipes, @Nullable MachineDefinition definition) {
        reloadCategory(recipes, definition, defaultWidthMeasurer());
    }

    void reloadCategory(
            Iterable<CompiledRecipe> recipes,
            @Nullable MachineDefinition definition,
            ToIntFunction<String> widthMeasurer) {
        this.definition = definition;
        inputComponents.clear();
        outputComponents.clear();
        updateIconDrawable();

        Point maxPoint = buildRecipeComponents(recipes, widthMeasurer);
        this.realHeight = Math.max(maxPoint.y, 30);
        this.realWidth = Math.max(maxPoint.x, 100);
        this.sizeEmptyDrawable =
                guiHelper != null ? guiHelper.createBlankDrawable(this.realWidth, this.realHeight) : null;
    }

    private static ToIntFunction<String> defaultWidthMeasurer() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            FontRenderer fr = mc == null ? null : mc.fontRenderer;
            if (fr != null) {
                return fr::getStringWidth;
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return s -> s == null ? 0 : s.length() * 6;
    }

    private Point buildRecipeComponents(Iterable<CompiledRecipe> recipes, ToIntFunction<String> widthOf) {
        Map<HatchRole, Map<Class<?>, Integer>> componentCounts = new EnumMap<>(HatchRole.class);
        Map<Class<?>, RecipeJeiEntry<?>> componentsFound = new HashMap<>();
        int offsetX = 4;
        int offsetY = 0;
        int highestY = 0;
        int longestTooltip = 0;
        int widestTooltip = 0;

        if (recipes != null) {
            for (CompiledRecipe recipe : recipes) {
                if (!FlowJeiPlugin.shouldDisplayInJei(recipe)) {
                    continue;
                }
                Map<HatchRole, Object2IntOpenHashMap<Class<?>>> tempComp = new EnumMap<>(HatchRole.class);
                collectRecipeEntries(recipe, true, tempComp, componentsFound);
                collectRecipeEntries(recipe, false, tempComp, componentsFound);

                for (Map.Entry<HatchRole, Object2IntOpenHashMap<Class<?>>> cmpEntry : tempComp.entrySet()) {
                    for (Map.Entry<Class<?>, Integer> cntEntry :
                            cmpEntry.getValue().entrySet()) {
                        int current = componentCounts
                                .computeIfAbsent(cmpEntry.getKey(), role -> new HashMap<>())
                                .computeIfAbsent(cntEntry.getKey(), clazz -> 0);
                        if (cntEntry.getValue() > current) {
                            componentCounts.get(cmpEntry.getKey()).put(cntEntry.getKey(), cntEntry.getValue());
                        }
                    }
                }

                int tipLength = 0;
                for (List<String> tipGroup : RecipeRequirementTips.buildRequirementTipGroups(recipe, definition)) {
                    if (tipGroup.isEmpty()) {
                        continue;
                    }
                    for (String tipString : tipGroup) {
                        int length = widthOf.applyAsInt(tipString);
                        if (length > widestTooltip) {
                            widestTooltip = length;
                        }
                    }
                    tipLength += RecipeRequirementTips.LINE_HEIGHT * tipGroup.size();
                    tipLength += RecipeRequirementTips.SPLIT_HEIGHT;
                }
                for (String tipString : RecipeRequirementTips.formatRecipeTooltips(recipe)) {
                    int length = widthOf.applyAsInt(tipString);
                    if (length > widestTooltip) {
                        widestTooltip = length;
                    }
                    tipLength += RecipeRequirementTips.LINE_HEIGHT;
                }
                if (tipLength > longestTooltip) {
                    longestTooltip = tipLength;
                }
            }
        }

        List<Class<?>> classes = new LinkedList<>(componentsFound.keySet());
        classes.sort((o1, o2) -> {
            RecipeLayoutPart<?> part1 = componentsFound.get(o1).getTemplateLayout();
            RecipeLayoutPart<?> part2 = componentsFound.get(o2).getTemplateLayout();
            return part2.getComponentHorizontalSortingOrder() - part1.getComponentHorizontalSortingOrder();
        });

        for (Class<?> clazz : classes) {
            Map<Class<?>, Integer> compMap = componentCounts.get(HatchRole.INPUT);
            if (compMap != null && compMap.containsKey(clazz)) {
                RecipeJeiEntry<?> component = componentsFound.get(clazz);
                RecipeLayoutPart<?> layoutHelper = component.getTemplateLayout();
                int amt = compMap.get(clazz);

                int partOffsetX = offsetX;
                int originalOffsetX = offsetX;
                int partOffsetY = offsetY;
                for (int i = 0; i < amt; i++) {
                    if (i > 0 && i % layoutHelper.getMaxHorizontalCount(amt) == 0) {
                        partOffsetY += layoutHelper.getComponentHeight() + layoutHelper.getComponentVerticalGap();
                        partOffsetX = originalOffsetX;
                    }
                    inputComponents.add(component.getLayoutPart(new Point(partOffsetX, partOffsetY)));
                    partOffsetX += layoutHelper.getComponentWidth() + layoutHelper.getComponentHorizontalGap();
                    if (partOffsetX > offsetX) {
                        offsetX = partOffsetX;
                    }
                    if (partOffsetY + layoutHelper.getComponentHeight() > highestY) {
                        highestY = partOffsetY + layoutHelper.getComponentHeight();
                    }
                }
            }
        }

        offsetX += 4;
        int tempArrowOffsetX = offsetX;
        offsetX += RecipeLayoutHelper.PROCESS_ARROW_WIDTH;
        offsetX += 4;

        classes = new LinkedList<>(componentsFound.keySet());
        classes.sort((o1, o2) -> {
            RecipeLayoutPart<?> part1 = componentsFound.get(o1).getTemplateLayout();
            RecipeLayoutPart<?> part2 = componentsFound.get(o2).getTemplateLayout();
            return part1.getComponentHorizontalSortingOrder() - part2.getComponentHorizontalSortingOrder();
        });

        for (Class<?> clazz : classes) {
            Map<Class<?>, Integer> compMap = componentCounts.get(HatchRole.OUTPUT);
            if (compMap != null && compMap.containsKey(clazz)) {
                RecipeJeiEntry<?> component = componentsFound.get(clazz);
                RecipeLayoutPart<?> layoutHelper = component.getTemplateLayout();
                int amt = compMap.get(clazz);

                int partOffsetX = offsetX;
                int originalOffsetX = offsetX;
                int partOffsetY = offsetY;
                for (int i = 0; i < amt; i++) {
                    if (i > 0 && i % layoutHelper.getMaxHorizontalCount(amt) == 0) {
                        partOffsetY += layoutHelper.getComponentHeight() + layoutHelper.getComponentVerticalGap();
                        partOffsetX = originalOffsetX;
                    }
                    outputComponents.add(component.getLayoutPart(new Point(partOffsetX, partOffsetY)));
                    partOffsetX += layoutHelper.getComponentWidth() + layoutHelper.getComponentHorizontalGap();
                    if (partOffsetX > offsetX) {
                        offsetX = partOffsetX;
                    }
                    if (partOffsetY + layoutHelper.getComponentHeight() > highestY) {
                        highestY = partOffsetY + layoutHelper.getComponentHeight();
                    }
                }
            }
        }

        int halfY = highestY / 2;
        offsetProcessArrow = new Point(tempArrowOffsetX, halfY / 2);
        rectangleProcessArrow = new Rectangle(
                offsetProcessArrow.x,
                offsetProcessArrow.y,
                RecipeLayoutHelper.PROCESS_ARROW_WIDTH,
                RecipeLayoutHelper.PROCESS_ARROW_HEIGHT);

        highestY += longestTooltip;

        widestTooltip += 4;
        if (widestTooltip > offsetX) {
            offsetX = widestTooltip;
        }

        return new Point(offsetX, highestY);
    }

    private static void collectRecipeEntries(
            CompiledRecipe recipe,
            boolean input,
            Map<HatchRole, Object2IntOpenHashMap<Class<?>>> tempComp,
            Map<Class<?>, RecipeJeiEntry<?>> componentsFound) {
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> req = bucket.get(j);
                RecipeJeiEntry<?> entry = RecipeJeiEntry.from(req);
                if (entry == null) {
                    continue;
                }
                Class<?> requirementClass = entry.getJEIRequirementClass();
                tempComp.computeIfAbsent(req.io, role -> new Object2IntOpenHashMap<>())
                        .addTo(requirementClass, 1);
                componentsFound.putIfAbsent(requirementClass, entry);
            }
        }
    }

    @Nullable
    public ResourceLocation machineId() {
        return machineId;
    }

    public String subKey() {
        return subKey;
    }

    public ItemStack iconStack() {
        return iconStack;
    }

    @Nonnull
    @Override
    public String getUid() {
        return uid;
    }

    @Nonnull
    @Override
    public String getTitle() {
        return title.isEmpty() ? I18n.format("jei.category.mmceu.recipes") : title;
    }

    @Nonnull
    @Override
    public String getModName() {
        return MMCEUConstants.NAME;
    }

    @Nonnull
    @Override
    public IDrawable getBackground() {
        return sizeEmptyDrawable;
    }

    @Nullable
    @Override
    public IDrawable getIcon() {
        return iconDrawable;
    }

    @Override
    public void drawExtras(@Nonnull Minecraft minecraft) {
        if (RecipeLayoutHelper.PART_PROCESS_ARROW != null && offsetProcessArrow != null) {
            RecipeLayoutHelper.PART_PROCESS_ARROW.drawable.draw(minecraft, offsetProcessArrow.x, offsetProcessArrow.y);
        }
        inputComponents.forEach(slot -> slot.drawBackground(minecraft));
        outputComponents.forEach(slot -> slot.drawBackground(minecraft));
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked", "deprecation"})
    public void setRecipe(
            @Nonnull IRecipeLayout recipeLayout,
            @Nonnull FlowRecipeWrapper recipeWrapper,
            @Nonnull IIngredients ingredients) {
        List<Class<?>> foundClasses = new LinkedList<>();

        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            Map<Class<?>, List<RecipeJeiEntry<?>>> map = recipeWrapper.finalOrderedComponents.get(role);
            if (map == null) {
                continue;
            }
            for (Class<?> clazz : map.keySet()) {
                if (clazz.equals(Long.class)) {
                    continue;
                }
                if (!foundClasses.contains(clazz)) {
                    foundClasses.add(clazz);
                }
            }
        }

        for (Class<?> clazz : foundClasses) {
            int amtCompInputs = 0;
            IGuiIngredientGroup clazzGroup = recipeLayout.getIngredientsGroup(clazz);
            int compSlotIndex = 0;

            List<RecipeJeiEntry<?>> inputReqList = recipeWrapper
                    .finalOrderedComponents
                    .getOrDefault(HatchRole.INPUT, Collections.emptyMap())
                    .getOrDefault(clazz, Collections.emptyList());
            for (RecipeLayoutPart slot : this.inputComponents) {
                if (clazz.isAssignableFrom(slot.getLayoutTypeClass())) {
                    int index = compSlotIndex;
                    clazzGroup.init(
                            index,
                            true,
                            index < inputReqList.size()
                                    ? slot.provideIngredientRenderer(inputReqList.get(index))
                                    : slot.provideIngredientRenderer(),
                            slot.getOffset().x,
                            slot.getOffset().y,
                            slot.getComponentWidth(),
                            slot.getComponentHeight(),
                            slot.getRendererPaddingX(),
                            slot.getRendererPaddingY());
                    compSlotIndex++;
                    amtCompInputs++;
                }
            }

            List<RecipeJeiEntry<?>> outputReqList = recipeWrapper
                    .finalOrderedComponents
                    .getOrDefault(HatchRole.OUTPUT, Collections.emptyMap())
                    .getOrDefault(clazz, Collections.emptyList());
            for (RecipeLayoutPart slot : this.outputComponents) {
                if (clazz.isAssignableFrom(slot.getLayoutTypeClass())) {
                    int index = compSlotIndex - amtCompInputs;
                    clazzGroup.init(
                            compSlotIndex,
                            false,
                            index < outputReqList.size()
                                    ? slot.provideIngredientRenderer(outputReqList.get(index))
                                    : slot.provideIngredientRenderer(),
                            slot.getOffset().x,
                            slot.getOffset().y,
                            slot.getComponentWidth(),
                            slot.getComponentHeight(),
                            slot.getRendererPaddingX(),
                            slot.getRendererPaddingY());
                    compSlotIndex++;
                }
            }

            clazzGroup.set(ingredients);
            int finalAmtInputs = amtCompInputs;

            clazzGroup.addTooltipCallback((slotIndex, input, ingredient, tooltip) -> {
                Map<Class<?>, List<RecipeJeiEntry<?>>> components =
                        recipeWrapper.finalOrderedComponents.get(input ? HatchRole.INPUT : HatchRole.OUTPUT);
                if (components == null) {
                    return;
                }
                List<RecipeJeiEntry<?>> compList = components.get(clazz);
                if (compList == null) {
                    return;
                }
                int index = input ? slotIndex : slotIndex - finalAmtInputs;
                if (index < 0 || index >= compList.size()) {
                    return;
                }
                RecipeJeiEntry entry = compList.get(index);
                entry.onJEIHoverTooltip(index, input, ingredient, tooltip);
            });
        }
    }
}
