package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceJeiRenderer;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.util.ResourceLocation;

public final class ResourceTypeJeiBridge {
    public interface Icons extends ResourceJeiRenderer.Context {
        void item(ItemRequirementStack stack, int x, int y);

        void fluid(FluidRequirementStack stack, int x, int y);
    }

    private final Map<ResourceLocation, ResourceJeiRenderer<Object>> defaults = new HashMap<>();

    public ResourceTypeJeiBridge() {
        defaults.put(BuiltinResources.ITEM.id(), (v, x, y, c) -> {
            if (c instanceof Icons) {
                ((Icons) c).item((ItemRequirementStack) v, x, y);
            } else {
                c.drawText("I", x, y, 0xffffffff);
            }
        });
        defaults.put(BuiltinResources.FLUID.id(), (v, x, y, c) -> {
            if (c instanceof Icons) {
                ((Icons) c).fluid((FluidRequirementStack) v, x, y);
            } else {
                c.drawText("mB", x, y, 0xff9cd8ff);
            }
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
        if (standard != null) {
            standard.render(line.stack, x, y, context);
        } else {
            String label = description(line);
            context.drawText(label.isEmpty() ? line.type.id().getPath() : label, x, y, 0xffffffff);
        }
    }

    static String magicKey(RecipeRequirement<?, ?, ?> line) {
        String id = line.type.id().getPath();
        return "mmceu".equals(line.type.id().getNamespace()) && MAGIC.containsKey(id) ? "jei.mmceu." + id : "";
    }

    private static final Map<String, Integer> MAGIC = new java.util.LinkedHashMap<>();

    static {
        MAGIC.put("starlight", 0xffc5eaff);
        MAGIC.put("constellation", 0xffafaaff);
        MAGIC.put("life_essence", 0xffff5151);
        MAGIC.put("will", 0xffc370ff);
        MAGIC.put("mana", 0xff40baff);
        MAGIC.put("aspect", 0xffe1b1ff);
        MAGIC.put("aura", 0xff87e363);
        MAGIC.put("grid_power", 0xffffd539);
        MAGIC.put("rainbow", 0xffff93c0);
        MAGIC.put("impetus", 0xffca82ef);
    }

    static int color(RecipeRequirement<?, ?, ?> line) {
        return MAGIC.get(line.type.id().getPath());
    }

    public static String description(RecipeRequirement<?, ?, ?> line) {
        if (line.stack instanceof RecipeStack<?> stack) {
            return stack.displayKey();
        }
        return line.type.id().getPath();
    }

    public static String displayAmount(RecipeRequirement<?, ?, ?> line) {
        if (line.stack instanceof ItemRequirementStack item) {
            if (item.isFuel()) {
                return item.amount() + "t";
            }
            if (item.spec != null && item.spec.randomItemOutput) {
                return "?";
            }
            if (item.minAmount() != item.maxAmount()) {
                return item.minAmount() + "~" + item.maxAmount();
            }
            return Long.toString(item.maxAmount());
        }
        return line.stack instanceof RecipeStack<?> stack ? stack.displayAmount() : "1";
    }

    public static long amount(RecipeRequirement<?, ?, ?> line) {
        return line.stack instanceof RecipeStack ? ((RecipeStack<?>) line.stack).amount() : 1;
    }

    public static String badge(RecipeRequirement<?, ?, ?> line) {
        if (line.stack instanceof ItemRequirementStack s && s.optional()) {
            if (line.chance == 0) {
                return "★ 0%";
            }
            return s.spec.catalystSpec.consumePerParallel ? "★ ×P" : "★ ×1";
        }
        String chance = line.chance < 1
                ? new BigDecimal(Float.toString(line.chance))
                                .movePointRight(2)
                                .stripTrailingZeros()
                                .toPlainString() + "%"
                : "";
        if (amount(line) == 0) {
            chance = "0%";
        }
        boolean tick = line.perTick
                || line.stack instanceof EnergyRequirementStack && ((EnergyRequirementStack) line.stack).perTick();
        return chance + (tick ? "/t" : "");
    }
}
