package com.shiver.mmceu.api.machine;

import com.shiver.mmceu.api.recipe.RecipeStack;

/** A frozen output template and the total range for this slot, including its parallelism. */
@com.github.bsideup.jabel.Desugar
public record ExecutionPreview(RecipeStack<?> stack, long min, long max, boolean perTick) {}
