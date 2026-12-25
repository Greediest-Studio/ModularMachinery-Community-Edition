package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiFunction;

public final class FlowRecipeModel {
    public final CompiledRecipe recipe;
    public final FlowRecipeLayout layout;
    public final List<RecipeRequirement<?, ?, ?>> inputs, outputs;
    public final List<String> conditions;
    private final MachineMeta meta;
    public final Energy inputEnergy = new Energy(), outputEnergy = new Energy();

    public static final class Energy {
        private BigInteger rate = BigInteger.ZERO, fixed = BigInteger.ZERO;
        private boolean present;

        void add(EnergyRequirementStack stack, boolean perTick) {
            present = true;
            BigInteger value = BigInteger.valueOf(stack.amount());
            if (perTick || stack.perTick()) {
                rate = rate.add(value);
            } else {
                fixed = fixed.add(value);
            }
        }

        public BigInteger perTick() {
            return rate;
        }

        public BigInteger total(int ticks) {
            return fixed.add(rate.multiply(BigInteger.valueOf(ticks)));
        }
    }

    private int page;
    private List<FlowRecipeLayout.Cell> cells;

    public FlowRecipeModel(CompiledRecipe recipe) {
        this(recipe, null);
    }

    public FlowRecipeModel(CompiledRecipe recipe, MachineMeta meta) {
        this.meta = meta;
        this.recipe = recipe;
        inputs = flatten(recipe, true, inputEnergy);
        outputs = flatten(recipe, false, outputEnergy);
        layout = new FlowRecipeLayout(
                FlowRecipeLayout.WIDTH,
                FlowRecipeLayout.HEIGHT,
                inputs.size(),
                outputs.size(),
                inputEnergy.present,
                outputEnergy.present);
        cells = layout.page(0);
        List<String> details = new ArrayList<>();
        for (RecipeCondition condition : recipe.conditions()) {
            String key = condition.failureKey().replace("mmceu.condition.", "");
            details.add(key + (condition.parameters().isEmpty() ? "" : " " + condition.parameters()));
        }
        conditions = Collections.unmodifiableList(details);
    }

    private String modeLabel(String id, BiFunction<String, Object[], String> tr) {
        int split = id.lastIndexOf('=');
        String label = meta == null ? null : meta.modeLabels.get(id);
        if (label == null || label.isEmpty()) {
            label = id.substring(split + 1);
        }
        String value = tr.apply(label, new Object[0]);
        return split < 0 ? value : tr.apply(id.substring(0, split), new Object[0]) + " · " + value;
    }

    public String formatHeader(BiFunction<String, Object[], String> tr) {
        List<String> modes = new ArrayList<>();
        if (!recipe.modeSelections.isEmpty()) {
            recipe.modeSelections.forEach((name, value) -> modes.add(modeLabel(name + "=" + value, tr)));
        } else if (recipe.requiredModeMask != -1) {
            for (int i = 0; i < 32; i++) {
                if ((recipe.requiredModeMask & (1 << i)) != 0) {
                    modes.add(
                            meta != null && i < meta.modes.size()
                                    ? modeLabel(meta.modes.get(i), tr)
                                    : tr.apply("jei.mmceu.mode_index", new Object[] {i + 1}));
                }
            }
        } else {
            modes.add(tr.apply("jei.mmceu.recipe.mode_any", new Object[0]));
        }
        String parallel = recipe.maxParallel == Integer.MAX_VALUE ? "∞" : Integer.toString(recipe.maxParallel);
        return tr.apply("jei.mmceu.card", new Object[] {parallel, String.join(" / ", modes)});
    }

    public String time() {
        return time(net.minecraft.util.text.translation.I18n::translateToLocalFormatted);
    }

    public String time(BiFunction<String, Object[], String> tr) {
        return tr.apply("jei.mmceu.recipe.time", new Object[] {recipe.durationTicks / 20.0, recipe.durationTicks});
    }

    public List<String> details(BiFunction<String, Object[], String> tr) {
        List<String> lines = new ArrayList<>();
        lines.add(time(tr));
        lines.addAll(formatCustomTooltips(s -> tr.apply(s, new Object[0])));
        for (var smart : recipe.smartInterfaces) {
            lines.add(tr.apply(
                    "jei.mmceu.smart",
                    new Object[] {tr.apply(smart.type, new Object[0]), smart.minValue, smart.maxValue}));
        }
        if (!recipe.threadName.isEmpty()) {
            lines.add(tr.apply("jei.mmceu.thread", new Object[] {recipe.threadName}));
        }
        if (recipe.maxThreads != Integer.MAX_VALUE) {
            lines.add(tr.apply("jei.mmceu.threads", new Object[] {recipe.maxThreads}));
        }
        if (!recipe.parallelized) {
            lines.add(tr.apply("jei.mmceu.serial", new Object[0]));
        }
        return lines;
    }

    public List<String> formatCustomTooltips(java.util.function.Function<String, String> localizer) {
        if (recipe.tooltips.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>(recipe.tooltips.size());
        for (String tip : recipe.tooltips) {
            out.add(localizer.apply(tip));
        }
        return Collections.unmodifiableList(out);
    }

    private static List<RecipeRequirement<?, ?, ?>> flatten(CompiledRecipe recipe, boolean input, Energy energy) {
        List<RecipeRequirement<?, ?, ?>> list = new ArrayList<>();
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> line = bucket.get(j);
                if (line.stack instanceof EnergyRequirementStack amount) {
                    energy.add(amount, line.perTick);
                } else {
                    list.add(line);
                }
            }
        }
        return Collections.unmodifiableList(list);
    }

    public int page() {
        return page;
    }

    public List<FlowRecipeLayout.Cell> cells() {
        return cells;
    }

    public RecipeRequirement<?, ?, ?> line(FlowRecipeLayout.Cell cell) {
        return (cell.input ? inputs : outputs).get(cell.index);
    }

    public boolean click(int x, int y, Runnable preview, Runnable project) {
        if (layout.preview.contains(x, y)) {
            preview.run();
        } else if (layout.project.contains(x, y)) {
            project.run();
        } else if (layout.next.contains(x, y) && page + 1 < layout.pages) {
            cells = layout.page(++page);
        } else if (layout.previous.contains(x, y) && page > 0) {
            cells = layout.page(--page);
        } else {
            return false;
        }
        return true;
    }
}
