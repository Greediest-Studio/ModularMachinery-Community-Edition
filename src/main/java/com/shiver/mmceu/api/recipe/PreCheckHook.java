package com.shiver.mmceu.api.recipe;

@FunctionalInterface
public interface PreCheckHook {
    void check(PreCheckContext context);
}
