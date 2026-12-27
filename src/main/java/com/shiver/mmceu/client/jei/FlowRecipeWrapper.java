package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.preview.ClientClock;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IIngredientType;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.model.animation.Animation;
import net.minecraftforge.fluids.FluidStack;

public final class FlowRecipeWrapper implements IRecipeWrapper {
    public final Map<HatchRole, Map<Class<?>, List<RecipeJeiEntry<?>>>> finalOrderedComponents =
            new EnumMap<>(HatchRole.class);

    @Nullable
    private final FlowRecipeCategory recipeCategory;

    private CompiledRecipe recipe;

    @Nullable
    private MachineDefinition definition;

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
        if (recipeCategory != null) {
            return recipeCategory;
        }
        return FlowJeiPlugin.getCategoryFor(recipe);
    }

    public void reloadWrapper(CompiledRecipe recipe, @Nullable MachineDefinition definition) {
        this.recipe = recipe;
        this.definition = definition;
        finalOrderedComponents.clear();
        finalOrderedComponents.put(HatchRole.INPUT, new HashMap<>());
        finalOrderedComponents.put(HatchRole.OUTPUT, new HashMap<>());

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
                finalOrderedComponents
                        .get(req.io)
                        .computeIfAbsent(entry.getJEIRequirementClass(), clazz -> new LinkedList<>())
                        .add(entry);
            }
        }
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
        if (pxPart > 0 && FlowJeiPlugin.jeiHelpers != null) {
            FlowJeiPlugin.jeiHelpers
                    .getGuiHelper()
                    .createDrawable(
                            RecipeLayoutHelper.LOCATION_JEI_ICONS,
                            72,
                            15,
                            pxPart,
                            RecipeLayoutHelper.PROCESS_ARROW_HEIGHT)
                    .draw(minecraft, cat.rectangleProcessArrow.x, cat.rectangleProcessArrow.y);
        }

        int offsetY = cat.realHeight;
        int lineHeight = RecipeRequirementTips.LINE_HEIGHT;
        int splitHeight = RecipeRequirementTips.SPLIT_HEIGHT;

        List<List<String>> tooltips = RecipeRequirementTips.buildRequirementTipGroups(this.recipe, this.definition);
        tooltips.add(RecipeRequirementTips.formatRecipeTooltips(this.recipe));

        for (List<String> tTip : tooltips) {
            offsetY -= lineHeight * tTip.size();
            offsetY -= splitHeight;
        }
        offsetY += splitHeight;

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

        long totalEnergyIn = RecipeRequirementTips.hasAnyEnergy(this.recipe, true) ? 1L : 0L;
        long totalEnergyOut = RecipeRequirementTips.hasAnyEnergy(this.recipe, false) ? 1L : 0L;

        for (RecipeLayoutPart<?> part : cat.inputComponents) {
            if (part instanceof RecipeLayoutPart.Energy energyPart) {
                energyPart.drawEnergy(minecraft, totalEnergyIn);
            }
        }
        for (RecipeLayoutPart<?> part : cat.outputComponents) {
            if (part instanceof RecipeLayoutPart.Energy energyPart) {
                energyPart.drawEnergy(minecraft, totalEnergyOut);
            }
        }
        GlStateManager.color(1F, 1F, 1F, 1F);
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked", "deprecation"})
    public void getIngredients(@Nonnull IIngredients ingredients) {
        Map<IIngredientType, Map<HatchRole, List<RecipeJeiEntry<?>>>> componentMap = new HashMap<>();

        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            Map<Class<?>, List<RecipeJeiEntry<?>>> byClass = finalOrderedComponents.get(role);
            if (byClass == null) {
                continue;
            }
            for (List<RecipeJeiEntry<?>> entries : byClass.values()) {
                for (RecipeJeiEntry<?> entry : entries) {
                    if (entry.requirement.stack instanceof EnergyRequirementStack) {
                        continue;
                    }
                    IIngredientType type = resolveIngredientType(entry.getJEIRequirementClass());
                    if (type == null) {
                        continue;
                    }
                    componentMap
                            .computeIfAbsent(type, t -> new EnumMap<>(HatchRole.class))
                            .computeIfAbsent(role, r -> new LinkedList<>())
                            .add(entry);
                }
            }
        }

        componentMap.forEach((type, ioGroup) -> ioGroup.forEach((role, components) -> {
            List<List<Object>> componentObjects = new ArrayList<>();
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
    private static IIngredientType<?> resolveIngredientType(Class<?> clazz) {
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
