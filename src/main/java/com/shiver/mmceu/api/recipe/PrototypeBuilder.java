package com.shiver.mmceu.api.recipe;

import java.util.function.Consumer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public interface PrototypeBuilder {
    PrototypeBuilder recipeId(ResourceLocation id);

    PrototypeBuilder sourceMod(String mod);

    /** Zero-based position among accepted recipes in this source. */
    default int rowIndex() {
        return 0;
    }

    default void priority(int priority) {}

    /** Override the generated recipe name prefix, retaining the source namespace and row index. */
    default void adaptedPrefix(String prefix) {}

    PrototypeBuilder duration(int ticks);

    PrototypeBuilder energyTotal(long amount);

    PrototypeBuilder energyPerTick(long amount);

    PrototypeBuilder add(RecipeRequirement<?, ?, ?> requirement);

    /** 控制 RecipeAdapterBuilder.addModifier 允许修改哪些源配方字段。 */
    enum ModifierMode {
        STANDARD,
        DURATION_ONLY,
        REQUIRE_POSITIVE_INPUT,
        REQUIRE_POSITIVE_INPUT_AND_OUTPUT
    }

    default void modifierMode(ModifierMode mode) {}

    /** 在应用适配器修改器时保持该源需求项原样不变。 */
    default void unmodified(RecipeRequirement<?, ?, ?> requirement) {
        add(requirement);
    }

    default void secondary(RecipeRequirement<?, ?, ?> requirement, double chance) {
        add(requirement);
    }

    /** Pure data initializer for a new execution. It cannot change the match or supply inputs. */
    default void initialData(Consumer<NBTTagCompound> initializer) {
        throw new UnsupportedOperationException();
    }

    /** 在服务端提交输入前执行源配方的自定义前置校验。 */
    default void preCheck(PreCheckHook hook, String... tooltips) {
        throw new UnsupportedOperationException();
    }

    void skip();
}
