package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceJeiRenderer;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import net.minecraft.util.ResourceLocation;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/** SPI takes precedence over client defaults. The API remains usable without JEI or a graphics context. */
public final class ResourceTypeJeiBridge {
    public interface Icons extends ResourceJeiRenderer.Context {
        void item(ItemRequirementStack stack, int x, int y);
        void fluid(FluidRequirementStack stack, int x, int y);
    }
    private final Map<ResourceLocation, ResourceJeiRenderer<Object>> defaults = new HashMap<>();

    public ResourceTypeJeiBridge() {
        defaults.put(BuiltinResources.ITEM.id(), (v, x, y, c) -> {
            if (c instanceof Icons) ((Icons) c).item((ItemRequirementStack) v, x, y);
            else c.drawText("I", x, y, 0xffffffff);
        });
        defaults.put(BuiltinResources.FLUID.id(), (v, x, y, c) -> {
            if (c instanceof Icons) ((Icons) c).fluid((FluidRequirementStack) v, x, y);
            else c.drawText("mB", x, y, 0xff9cd8ff);
        });
        defaults.put(BuiltinResources.ENERGY.id(), (v, x, y, c) -> c.drawText("FE", x, y, 0xffffc46a));
        defaults.put(new ResourceLocation("mmceu", "gas"), (v, x, y, c) -> {
            String key = v instanceof RecipeStack<?> stack ? stack.displayKey() : "";
            c.drawText(key.isEmpty() ? "Gas" : key, x, y, 0xffbef2bc);
        });
    }

    public <K, S, H> void render(RecipeRequirement<K, S, H> line, int x, int y, ResourceJeiRenderer.Context context) {
        ResourceJeiRenderer<S> custom = line.type.jeiRenderer();
        if (custom != null) {
            custom.render(line.stack, x, y, context);
            return;
        }
        ResourceJeiRenderer<Object> standard = defaults.get(line.type.id());
        if (standard != null) standard.render(line.stack, x, y, context);
        else {
            String label = description(line);
            context.drawText(label.isEmpty() ? line.type.id().getPath() : label, x, y, 0xffffffff);
        }
    }

    public static String description(RecipeRequirement<?, ?, ?> line) {
        if (line.stack instanceof RecipeStack<?> stack) return stack.displayKey();
        return line.type.id().getPath();
    }

    public static String displayAmount(RecipeRequirement<?, ?, ?> line) {
        return line.stack instanceof RecipeStack<?> stack ? stack.displayAmount() : "1";
    }

    public static long amount(RecipeRequirement<?, ?, ?> line) {
        return line.stack instanceof RecipeStack ? ((RecipeStack<?>) line.stack).amount() : 1;
    }

    public static String badge(RecipeRequirement<?, ?, ?> line) {
        String chance = line.chance < 1 ? new BigDecimal(Float.toString(line.chance))
                .movePointRight(2).stripTrailingZeros().toPlainString() + "%" : "";
        if (amount(line) == 0) chance = "0%";
        boolean tick = line.perTick || line.stack instanceof EnergyRequirementStack
                && ((EnergyRequirementStack) line.stack).perTick();
        return chance + (tick ? "/t" : "");
    }
}
