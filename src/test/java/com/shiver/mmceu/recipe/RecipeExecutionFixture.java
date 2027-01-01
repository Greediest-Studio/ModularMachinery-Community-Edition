package com.shiver.mmceu.recipe;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import net.minecraft.nbt.NBTTagCompound;

public final class RecipeExecutionFixture {
    private RecipeExecutionFixture() {}

    public static com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason tick(
            RecipeExecution execution, RecipeInventory inventory) {
        return execution.bind(inventory).debit();
    }

    public static RecipeExecution reload(RecipeExecution execution, ResourceTypeRegistry types) {
        NBTTagCompound data = new NBTTagCompound();
        data.setLong("Duration", execution.duration);
        execution.save(data);
        return new RecipeExecution(execution.recipe, execution.parallel, data, types);
    }

    public static RecipeDiagnosticProbe.Result diagnose(
            RecipeInventory inventory,
            ResourceTypeRegistry types,
            com.shiver.mmceu.api.recipe.CompiledRecipe recipe,
            com.shiver.mmceu.machine.component.ModifierLedger modifiers) {
        var query = new RecipeQuery(
                inventory, 0, 0, modifiers.resolved(), 1, false, com.shiver.mmceu.api.recipe.ConditionContext.EMPTY);
        var book = new CompiledRecipeBook(
                types,
                new net.minecraft.util.ResourceLocation("mmceu:machine"),
                java.util.Collections.singletonList(recipe));
        return new RecipeDiagnosticProbe().inspect(book, query, null, false, null);
    }

    public static boolean sharesItemSnapshot(RecipeInventory inventory, ResourceTypeRegistry types) {
        inventory.refresh();
        var snapshot = inventory.snapshot();
        int item = types.ordinalOf(com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM);
        var a = (com.shiver.mmceu.hatch.resource.ItemLedger) snapshot[0][item];
        var b = (com.shiver.mmceu.hatch.resource.ItemLedger) snapshot[1][item];
        return a.sharedInputs() != null && a.sharedInputs() == b.sharedInputs();
    }
}
