package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.preview.ClientClock;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IIngredientType;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.Language;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.model.animation.Animation;
import net.minecraftforge.fluids.FluidStack;

public final class FlowRecipeWrapper implements IRecipeWrapper {
    final Map<HatchRole, Map<JeiResourceAdapter<?>, List<RecipeJeiEntry<?>>>> entriesByAdapter =
            new EnumMap<>(HatchRole.class);

    @Nullable
    private final FlowRecipeCategory recipeCategory;

    private CompiledRecipe recipe;

    @Nullable
    private MachineDefinition definition;

    @Nullable
    private List<List<String>> cachedTooltipGroups;

    @Nullable
    private MMCEUConfig.EnergyUnit cachedEnergyUnit;

    @Nullable
    private String cachedLanguage;

    private int cachedTooltipHeight;

    public FlowRecipeWrapper(CompiledRecipe recipe) {
        this(null, recipe, null);
    }

    FlowRecipeWrapper(
            @Nullable FlowRecipeCategory recipeCategory,
            CompiledRecipe recipe,
            @Nullable MachineDefinition definition) {
        this.recipeCategory = recipeCategory;
        reloadWrapper(recipe, definition);
    }

    public CompiledRecipe recipe() {
        return recipe;
    }

    @Nullable
    private FlowRecipeCategory resolveCategory() {
        return recipeCategory != null ? recipeCategory : FlowJeiPlugin.getCategoryFor(recipe);
    }

    public void reloadWrapper(CompiledRecipe recipe, @Nullable MachineDefinition definition) {
        this.recipe = recipe;
        this.definition = definition;
        this.cachedTooltipGroups = null;
        this.cachedEnergyUnit = null;
        this.cachedLanguage = null;
        this.cachedTooltipHeight = 0;

        entriesByAdapter.clear();
        entriesByAdapter.put(HatchRole.INPUT, new LinkedHashMap<>());
        entriesByAdapter.put(HatchRole.OUTPUT, new LinkedHashMap<>());

        collectEntries(recipe, true);
        collectEntries(recipe, false);
    }

    private void collectEntries(CompiledRecipe recipe, boolean input) {
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> req = bucket.get(j);
                RecipeJeiEntry<?> entry = RecipeJeiEntry.from(req);
                if (entry == null) {
                    continue;
                }
                entriesByAdapter
                        .get(req.io)
                        .computeIfAbsent(entry.adapter(), adapter -> new ArrayList<>())
                        .add(entry);
            }
        }
    }

    List<List<String>> resolveTooltipGroups() {
        MMCEUConfig.EnergyUnit unit = MMCEUConfig.current.client.energyUnit;
        String lang = currentLanguageCode();
        if (cachedTooltipGroups == null || cachedEnergyUnit != unit || !Objects.equals(cachedLanguage, lang)) {
            List<List<String>> groups = RecipeRequirementTips.buildRequirementTipGroups(recipe, definition);
            groups.add(RecipeRequirementTips.formatRecipeTooltips(recipe));
            int totalHeight = 0;
            for (List<String> group : groups) {
                totalHeight += RecipeRequirementTips.LINE_HEIGHT * group.size() + RecipeRequirementTips.SPLIT_HEIGHT;
            }
            cachedTooltipGroups = groups;
            cachedEnergyUnit = unit;
            cachedLanguage = lang;
            cachedTooltipHeight = totalHeight;
        }
        return cachedTooltipGroups;
    }

    @Nullable
    private static String currentLanguageCode() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getLanguageManager() != null) {
                Language lang = mc.getLanguageManager().getCurrentLanguage();
                return lang == null ? null : lang.getLanguageCode();
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return null;
    }

    @Nonnull
    @Override
    public List<String> getTooltipStrings(int mouseX, int mouseY) {
        List<String> tooltips = new ArrayList<>();
        FlowRecipeCategory cat = resolveCategory();
        if (cat != null && cat.rectangleProcessArrow != null && cat.rectangleProcessArrow.contains(mouseX, mouseY)) {
            tooltips.add(
                    JeiNumberFormat.translate("tooltip.machinery.duration.seconds", (float) recipe.durationTicks / 20F)
                            + JeiNumberFormat.translate("tooltip.machinery.duration.tick", recipe.durationTicks));
        }
        return tooltips;
    }

    @Override
    public void drawInfo(Minecraft minecraft, int recipeWidth, int recipeHeight, int mouseX, int mouseY) {
        FlowRecipeCategory cat = resolveCategory();
        if (cat == null || cat.rectangleProcessArrow == null) {
            return;
        }

        int totalDur = Math.max(1, this.recipe.durationTicks);
        int tick = (int) (ClientClock.ticks() % totalDur);
        int pxPart = MathHelper.clamp(
                MathHelper.ceil(((float) tick + Animation.getPartialTickTime())
                        / ((float) totalDur)
                        * RecipeLayoutHelper.PROCESS_ARROW_WIDTH),
                0,
                RecipeLayoutHelper.PROCESS_ARROW_WIDTH);
        if (pxPart > 0 && RecipeLayoutHelper.PART_PROCESS_ARROW_ACTIVE != null) {
            RecipeLayoutHelper.PART_PROCESS_ARROW_ACTIVE.draw(
                    minecraft,
                    cat.rectangleProcessArrow.x,
                    cat.rectangleProcessArrow.y,
                    0,
                    0,
                    0,
                    RecipeLayoutHelper.PROCESS_ARROW_WIDTH - pxPart);
        }

        List<List<String>> tooltips = resolveTooltipGroups();
        int lineHeight = RecipeRequirementTips.LINE_HEIGHT;
        int splitHeight = RecipeRequirementTips.SPLIT_HEIGHT;
        int offsetY = cat.realHeight - cachedTooltipHeight + splitHeight;

        FontRenderer fr = minecraft.fontRenderer;
        GlStateManager.color(1F, 1F, 1F, 1F);
        for (List<String> tTip : tooltips) {
            for (String tip : tTip) {
                fr.drawStringWithShadow(tip, 4, offsetY, 0xFFFFFF);
                offsetY += lineHeight;
            }
            offsetY += splitHeight;
        }
        GlStateManager.color(1F, 1F, 1F, 1F);

        for (SlotLayout.Placed slot : cat.inputSlots) {
            slot.adapter().drawDynamic(minecraft, slot, this.recipe, HatchRole.INPUT);
        }
        for (SlotLayout.Placed slot : cat.outputSlots) {
            slot.adapter().drawDynamic(minecraft, slot, this.recipe, HatchRole.OUTPUT);
        }
        GlStateManager.color(1F, 1F, 1F, 1F);
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void getIngredients(@Nonnull IIngredients ingredients) {
        Map<IIngredientType, Map<HatchRole, List<RecipeJeiEntry<?>>>> componentMap = new LinkedHashMap<>();

        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            Map<JeiResourceAdapter<?>, List<RecipeJeiEntry<?>>> byAdapter = entriesByAdapter.get(role);
            if (byAdapter == null) {
                continue;
            }
            for (Map.Entry<JeiResourceAdapter<?>, List<RecipeJeiEntry<?>>> pair : byAdapter.entrySet()) {
                Class<?> ingredientClass = pair.getKey().ingredientClass();
                if (ingredientClass == null) {
                    continue;
                }
                IIngredientType type = resolveIngredientType(ingredientClass);
                if (type == null) {
                    continue;
                }
                componentMap
                        .computeIfAbsent(type, t -> new EnumMap<>(HatchRole.class))
                        .computeIfAbsent(role, r -> new ArrayList<>())
                        .addAll(pair.getValue());
            }
        }

        componentMap.forEach((type, ioGroup) -> ioGroup.forEach((role, components) -> {
            List<List<Object>> componentObjects = new ArrayList<>(components.size());
            for (RecipeJeiEntry<?> entry : components) {
                componentObjects.add(new ArrayList<>(entry.getJEIIORequirements()));
            }
            if (role == HatchRole.INPUT) {
                ingredients.setInputLists(type, componentObjects);
            } else if (role == HatchRole.OUTPUT) {
                ingredients.setOutputLists(type, componentObjects);
            }
        }));
    }

    @Nullable
    @SuppressWarnings("deprecation")
    static IIngredientType<?> resolveIngredientType(Class<?> clazz) {
        if (FlowJeiPlugin.ingredientRegistry != null) {
            return FlowJeiPlugin.ingredientRegistry.getIngredientType(clazz);
        }
        if (clazz == ItemStack.class) {
            return VanillaTypes.ITEM;
        }
        if (clazz == FluidStack.class) {
            return VanillaTypes.FLUID;
        }
        return null;
    }
}
