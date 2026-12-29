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
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IGuiIngredientGroup;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IIngredientType;
import mezz.jei.api.recipe.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class FlowRecipeCategory implements IRecipeCategory<FlowRecipeWrapper> {
    public static final String UID_PREFIX = "modularmachinery.recipes.";
    public static final String FALLBACK_UID = "modularmachinery.recipes.dynamic";

    final List<SlotLayout.Placed> inputSlots = new ArrayList<>();
    final List<SlotLayout.Placed> outputSlots = new ArrayList<>();

    private final String uid;
    private final String title;
    private final ItemStack iconStack;

    @Nullable
    private final ResourceLocation machineId;

    @Nullable
    private final IGuiHelper guiHelper;

    @Nullable
    private final IDrawable iconDrawable;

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
            ItemStack iconStack,
            @Nullable MachineDefinition definition,
            Iterable<CompiledRecipe> recipes) {
        this.uid = Objects.requireNonNull(uid);
        this.title = title == null ? "" : title;
        this.guiHelper = guiHelper;
        this.machineId = machineId;
        this.iconStack = iconStack == null ? ItemStack.EMPTY : iconStack.copy();
        this.iconDrawable = icon != null
                ? icon
                : (!this.iconStack.isEmpty() && guiHelper != null
                        ? guiHelper.createDrawableIngredient(this.iconStack)
                        : null);
        this.definition = definition;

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

    public void reloadCategory(Iterable<CompiledRecipe> recipes, @Nullable MachineDefinition definition) {
        this.definition = definition;
        inputSlots.clear();
        outputSlots.clear();

        Point maxPoint = buildRecipeComponents(recipes, defaultWidthMeasurer());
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
        Map<HatchRole, Map<JeiResourceAdapter<?>, Integer>> componentCounts = new EnumMap<>(HatchRole.class);
        Set<JeiResourceAdapter<?>> adaptersFound = new LinkedHashSet<>();
        int offsetX = 4;
        int offsetY = 0;
        int[] highestY = {0};
        int longestTooltip = 0;
        int widestTooltip = 0;

        if (recipes != null) {
            for (CompiledRecipe recipe : recipes) {
                if (!FlowJeiPlugin.shouldDisplayInJei(recipe)) {
                    continue;
                }
                Map<HatchRole, Object2IntOpenHashMap<JeiResourceAdapter<?>>> tempComp = new EnumMap<>(HatchRole.class);
                collectRecipeEntries(recipe, true, tempComp, adaptersFound);
                collectRecipeEntries(recipe, false, tempComp, adaptersFound);

                for (Map.Entry<HatchRole, Object2IntOpenHashMap<JeiResourceAdapter<?>>> cmpEntry :
                        tempComp.entrySet()) {
                    Map<JeiResourceAdapter<?>, Integer> roleCounts =
                            componentCounts.computeIfAbsent(cmpEntry.getKey(), role -> new HashMap<>());
                    for (Map.Entry<JeiResourceAdapter<?>, Integer> cntEntry :
                            cmpEntry.getValue().entrySet()) {
                        roleCounts.merge(cntEntry.getKey(), cntEntry.getValue(), Math::max);
                    }
                }

                int tipLength = 0;
                for (List<String> tipGroup : RecipeRequirementTips.buildRequirementTipGroups(recipe, definition)) {
                    if (tipGroup.isEmpty()) {
                        continue;
                    }
                    for (String tipString : tipGroup) {
                        widestTooltip = Math.max(widestTooltip, widthOf.applyAsInt(tipString));
                    }
                    tipLength += RecipeRequirementTips.LINE_HEIGHT * tipGroup.size();
                    tipLength += RecipeRequirementTips.SPLIT_HEIGHT;
                }
                for (String tipString : RecipeRequirementTips.formatRecipeTooltips(recipe)) {
                    widestTooltip = Math.max(widestTooltip, widthOf.applyAsInt(tipString));
                    tipLength += RecipeRequirementTips.LINE_HEIGHT;
                }
                longestTooltip = Math.max(longestTooltip, tipLength);
            }
        }

        List<JeiResourceAdapter<?>> ordered = new ArrayList<>(adaptersFound);
        ordered.sort(
                Comparator.comparingInt((JeiResourceAdapter<?> a) -> a.layout().sortOrder())
                        .reversed());
        offsetX = placeSide(ordered, componentCounts.get(HatchRole.INPUT), offsetX, offsetY, inputSlots, highestY);

        offsetX += 4;
        int tempArrowOffsetX = offsetX;
        offsetX += RecipeLayoutHelper.PROCESS_ARROW_WIDTH + 4;

        ordered.sort(Comparator.comparingInt(a -> a.layout().sortOrder()));
        offsetX = placeSide(ordered, componentCounts.get(HatchRole.OUTPUT), offsetX, offsetY, outputSlots, highestY);

        int halfY = highestY[0] / 2;
        offsetProcessArrow = new Point(tempArrowOffsetX, halfY / 2);
        rectangleProcessArrow = new Rectangle(
                offsetProcessArrow.x,
                offsetProcessArrow.y,
                RecipeLayoutHelper.PROCESS_ARROW_WIDTH,
                RecipeLayoutHelper.PROCESS_ARROW_HEIGHT);

        int totalHeight = highestY[0] + longestTooltip;
        int totalWidth = Math.max(offsetX, widestTooltip + 4);
        return new Point(totalWidth, totalHeight);
    }

    private static int placeSide(
            List<JeiResourceAdapter<?>> orderedAdapters,
            @Nullable Map<JeiResourceAdapter<?>, Integer> counts,
            int startX,
            int startY,
            List<SlotLayout.Placed> target,
            int[] highestY) {
        if (counts == null || counts.isEmpty()) {
            return startX;
        }
        int offsetX = startX;
        for (JeiResourceAdapter<?> adapter : orderedAdapters) {
            Integer boxed = counts.get(adapter);
            if (boxed == null || boxed <= 0) {
                continue;
            }
            int amt = boxed;
            SlotLayout layout = adapter.layout();
            int maxCols = layout.maxColumns(amt);
            int partOffsetX = offsetX;
            int originalOffsetX = offsetX;
            int partOffsetY = startY;
            for (int i = 0; i < amt; i++) {
                if (i > 0 && i % maxCols == 0) {
                    partOffsetY += layout.height() + layout.gapY();
                    partOffsetX = originalOffsetX;
                }
                target.add(new SlotLayout.Placed(adapter, partOffsetX, partOffsetY));
                partOffsetX += layout.width() + layout.gapX();
                if (partOffsetX > offsetX) {
                    offsetX = partOffsetX;
                }
                int bottom = partOffsetY + layout.height();
                if (bottom > highestY[0]) {
                    highestY[0] = bottom;
                }
            }
        }
        return offsetX;
    }

    private static void collectRecipeEntries(
            CompiledRecipe recipe,
            boolean input,
            Map<HatchRole, Object2IntOpenHashMap<JeiResourceAdapter<?>>> tempComp,
            Set<JeiResourceAdapter<?>> adaptersFound) {
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> req = bucket.get(j);
                RecipeJeiEntry<?> entry = RecipeJeiEntry.from(req);
                if (entry == null) {
                    continue;
                }
                JeiResourceAdapter<?> adapter = entry.adapter();
                tempComp.computeIfAbsent(req.io, role -> new Object2IntOpenHashMap<>())
                        .addTo(adapter, 1);
                adaptersFound.add(adapter);
            }
        }
    }

    @Nullable
    public ResourceLocation machineId() {
        return machineId;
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
            RecipeLayoutHelper.PART_PROCESS_ARROW.draw(minecraft, offsetProcessArrow.x, offsetProcessArrow.y);
        }
        for (SlotLayout.Placed slot : inputSlots) {
            slot.layout().drawBackground(minecraft, slot.x(), slot.y());
        }
        for (SlotLayout.Placed slot : outputSlots) {
            slot.layout().drawBackground(minecraft, slot.x(), slot.y());
        }
    }

    @Override
    public void setRecipe(
            @Nonnull IRecipeLayout recipeLayout,
            @Nonnull FlowRecipeWrapper recipeWrapper,
            @Nonnull IIngredients ingredients) {
        Map<Object, Class<?>> groups = new LinkedHashMap<>();
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            Map<JeiResourceAdapter<?>, List<RecipeJeiEntry<?>>> map = recipeWrapper.entriesByAdapter.get(role);
            if (map == null) {
                continue;
            }
            for (JeiResourceAdapter<?> adapter : map.keySet()) {
                Class<?> clazz = adapter.ingredientClass();
                if (clazz != null) {
                    groups.putIfAbsent(ingredientGroupKey(adapter), clazz);
                }
            }
        }

        for (Map.Entry<Object, Class<?>> entry : groups.entrySet()) {
            initIngredientGroup(recipeLayout, recipeWrapper, entry.getKey(), entry.getValue());
        }
    }

    @Nullable
    private static Object ingredientGroupKey(JeiResourceAdapter<?> adapter) {
        Class<?> clazz = adapter.ingredientClass();
        if (clazz == null) {
            return null;
        }
        IIngredientType<?> type = FlowRecipeWrapper.resolveIngredientType(clazz);
        return type != null ? type : clazz;
    }

    @SuppressWarnings({"unchecked", "deprecation"})
    private <T> void initIngredientGroup(
            IRecipeLayout recipeLayout, FlowRecipeWrapper recipeWrapper, Object groupKey, Class<T> fallbackClass) {
        IGuiIngredientGroup<T> group = groupKey instanceof IIngredientType<?> type
                ? recipeLayout.getIngredientsGroup((IIngredientType<T>) type)
                : null;
        if (group == null) {
            group = recipeLayout.getIngredientsGroup(fallbackClass);
        }
        if (group == null) {
            return;
        }

        List<RecipeJeiEntry<T>> boundEntries = new ArrayList<>();
        List<Integer> boundLocalIndices = new ArrayList<>();
        initSide(
                group,
                groupKey,
                inputSlots,
                recipeWrapper.entriesByAdapter.getOrDefault(HatchRole.INPUT, Collections.emptyMap()),
                true,
                boundEntries,
                boundLocalIndices);
        initSide(
                group,
                groupKey,
                outputSlots,
                recipeWrapper.entriesByAdapter.getOrDefault(HatchRole.OUTPUT, Collections.emptyMap()),
                false,
                boundEntries,
                boundLocalIndices);

        group.addTooltipCallback((slotIndex, input, ingredient, tooltip) -> {
            if (slotIndex < 0 || slotIndex >= boundEntries.size()) {
                return;
            }
            RecipeJeiEntry<T> entry = boundEntries.get(slotIndex);
            if (entry != null) {
                entry.onJEIHoverTooltip(boundLocalIndices.get(slotIndex), input, ingredient, tooltip);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> void initSide(
            IGuiIngredientGroup<T> group,
            Object groupKey,
            List<SlotLayout.Placed> slots,
            Map<JeiResourceAdapter<?>, List<RecipeJeiEntry<?>>> entriesByAdapter,
            boolean input,
            List<RecipeJeiEntry<T>> boundEntries,
            List<Integer> boundLocalIndices) {
        Map<JeiResourceAdapter<?>, Integer> nextByAdapter = new HashMap<>();
        for (SlotLayout.Placed slot : slots) {
            JeiResourceAdapter<?> rawAdapter = slot.adapter();
            if (!groupKey.equals(ingredientGroupKey(rawAdapter))) {
                continue;
            }
            JeiResourceAdapter<T> adapter = (JeiResourceAdapter<T>) rawAdapter;
            int localIndex = nextByAdapter.merge(adapter, 1, Integer::sum) - 1;
            List<RecipeJeiEntry<?>> adapterEntries = entriesByAdapter.getOrDefault(adapter, Collections.emptyList());
            RecipeJeiEntry<T> entry =
                    localIndex < adapterEntries.size() ? (RecipeJeiEntry<T>) adapterEntries.get(localIndex) : null;
            SlotLayout layout = slot.layout();
            int slotIndex = boundEntries.size();
            group.init(
                    slotIndex,
                    input,
                    adapter.rendererFor(entry),
                    slot.x(),
                    slot.y(),
                    layout.width(),
                    layout.height(),
                    layout.padX(),
                    layout.padY());
            if (entry != null) {
                group.set(slotIndex, entry.getJEIIORequirements());
            }
            boundEntries.add(entry);
            boundLocalIndices.add(localIndex);
        }
    }
}
