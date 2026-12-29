package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.text.TextFormatting;

public abstract class RecipeJeiEntry<T> {
    public final RecipeRequirement<?, ?, ?> requirement;
    private final JeiResourceAdapter<T> adapter;

    protected RecipeJeiEntry(RecipeRequirement<?, ?, ?> requirement, JeiResourceAdapter<T> adapter) {
        this.requirement = requirement;
        this.adapter = adapter;
    }

    public JeiResourceAdapter<T> adapter() {
        return adapter;
    }

    public abstract List<T> getJEIIORequirements();

    public List<IngredientItemStack> itemOverlays() {
        return Collections.emptyList();
    }

    public void onJEIHoverTooltip(int slotIndex, boolean input, T ingredient, List<String> tooltip) {}

    @Nullable
    public static RecipeJeiEntry<?> from(RecipeRequirement<?, ?, ?> req) {
        return JeiResourceRegistry.createEntry(req);
    }

    public static <T> RecipeJeiEntry<T> simple(
            RecipeRequirement<?, ?, ?> req, JeiResourceAdapter<T> adapter, List<T> items) {
        return new RecipeJeiEntry<T>(req, adapter) {
            @Override
            public List<T> getJEIIORequirements() {
                return items;
            }
        };
    }

    public static RecipeJeiEntry<Void> marker(RecipeRequirement<?, ?, ?> req, JeiResourceAdapter<Void> adapter) {
        return simple(req, adapter, Collections.emptyList());
    }

    public static void addFuelTooltip(final ItemStack ingredient, final List<String> tooltip) {
        int burn = TileEntityFurnace.getItemBurnTime(ingredient);
        if (burn > 0) {
            tooltip.add(TextFormatting.GRAY + JeiNumberFormat.translate("tooltip.machinery.fuel.item", burn));
        }
        tooltip.add(JeiNumberFormat.translate("tooltip.machinery.fuel"));
    }

    public static void addChanceTooltip(final boolean input, final List<String> tooltip, final float chance) {
        if (chance < 1F && chance >= 0F) {
            String keyNever = input ? "tooltip.machinery.chance.in.never" : "tooltip.machinery.chance.out.never";
            String keyChance = input ? "tooltip.machinery.chance.in" : "tooltip.machinery.chance.out";

            if (chance == 0F) {
                tooltip.add(JeiNumberFormat.translate(keyNever));
            } else {
                String chanceStr = chance < 0.0001F ? "< 0.01%" : JeiNumberFormat.formatFloat(chance * 100F, 2) + "%";
                tooltip.add(JeiNumberFormat.translate(keyChance, chanceStr));
            }
        }
    }

    public static void addPerTickOrChanceTooltip(
            RecipeRequirement<?, ?, ?> requirement, boolean input, int amount, List<String> tooltip) {
        if (requirement.perTick) {
            String key = requirement.io == HatchRole.INPUT ? "tooltip.fluid_pertick.in" : "tooltip.fluid_pertick.out";
            tooltip.add(JeiNumberFormat.translate(key, amount));
        } else {
            addChanceTooltip(input, tooltip, requirement.chance);
        }
    }

    public static int clampCount(long value) {
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, value));
    }

    public static int clampInt(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }
}
