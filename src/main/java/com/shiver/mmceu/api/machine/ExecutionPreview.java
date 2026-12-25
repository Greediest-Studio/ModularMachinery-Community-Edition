package com.shiver.mmceu.api.machine;

import com.shiver.mmceu.api.recipe.RecipeStack;

@com.github.bsideup.jabel.Desugar
public record ExecutionPreview(RecipeStack<?> stack, long min, long max, boolean perTick) {}
