package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Flatten each compiled bucket once. Pagination never changes the recipe registered with JEI. */
public final class FlowRecipeModel {
    public final CompiledRecipe recipe;
    public final FlowRecipeLayout layout;
    public final List<RecipeRequirement<?, ?, ?>> inputs, outputs;
    public final List<String> conditions;
    public final String header;
    private int page;
    private List<FlowRecipeLayout.Cell> cells;

    public FlowRecipeModel(CompiledRecipe recipe) {
        this.recipe = recipe;
        inputs = flatten(recipe, true);
        outputs = flatten(recipe, false);
        layout = new FlowRecipeLayout(inputs.size(), outputs.size());
        cells = layout.page(0);
        List<String> details = new ArrayList<>();
        for (RecipeCondition condition : recipe.conditions()) {
            String key = condition.failureKey().replace("mmceu.condition.", "");
            details.add(key + (condition.parameters().isEmpty() ? "" : " " + condition.parameters()));
        }
        conditions = Collections.unmodifiableList(details);
        header = "并行 " + (recipe.maxParallel == Integer.MAX_VALUE ? "∞" : recipe.maxParallel)
                + "  模式 " + (recipe.requiredModeMask == -1 ? "任意" : "0x" + Integer.toHexString(recipe.requiredModeMask))
                + "  " + recipe.durationTicks + "t";
    }

    private static List<RecipeRequirement<?, ?, ?>> flatten(CompiledRecipe recipe, boolean input) {
        List<RecipeRequirement<?, ?, ?>> list = new ArrayList<>();
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) list.add(bucket.get(j));
        }
        return Collections.unmodifiableList(list);
    }
    public int page() { return page; }
    public List<FlowRecipeLayout.Cell> cells() { return cells; }
    public RecipeRequirement<?, ?, ?> line(FlowRecipeLayout.Cell cell) {
        return (cell.input ? inputs : outputs).get(cell.index);
    }
    public boolean click(int x, int y, Runnable preview, Runnable project) {
        if (layout.preview.contains(x, y)) preview.run();
        else if (layout.project.contains(x, y)) project.run();
        else if (layout.next.contains(x, y) && page + 1 < layout.pages) cells = layout.page(++page);
        else if (layout.previous.contains(x, y) && page > 0) cells = layout.page(--page);
        else return false;
        return true;
    }
}
