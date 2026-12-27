package com.shiver.mmceu.client.jei;

import java.awt.Point;
import java.util.Collections;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.plugins.vanilla.ingredients.fluid.FluidStackRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public abstract class RecipeLayoutPart<T> {
    private final Point offset;

    protected RecipeLayoutPart(Point offset) {
        this.offset = offset;
    }

    public abstract int getComponentWidth();

    public abstract int getComponentHeight();

    public final Point getOffset() {
        return offset;
    }

    public abstract Class<T> getLayoutTypeClass();

    @SuppressWarnings("deprecation")
    public IIngredientRenderer<T> provideIngredientRenderer() {
        return FlowJeiPlugin.ingredientRegistry.getIngredientRenderer(getLayoutTypeClass());
    }

    public IIngredientRenderer<T> provideIngredientRenderer(final RecipeJeiEntry<?> entry) {
        return provideIngredientRenderer();
    }

    public abstract int getRendererPaddingX();

    public abstract int getRendererPaddingY();

    public abstract int getMaxHorizontalCount();

    public int getMaxHorizontalCount(int partAmount) {
        return getMaxHorizontalCount();
    }

    public abstract int getComponentHorizontalGap();

    public abstract int getComponentVerticalGap();

    // Higher number = further LEFT for inputs and further RIGHT for outputs.
    // Defaults: 1000 Energy, 900 Mana, 100 Fluid/Gas, 10 Item/DemonWill, 0 other magic
    public abstract int getComponentHorizontalSortingOrder();

    public abstract void drawBackground(Minecraft mc);

    public static class FluidTank extends RecipeLayoutPart<FluidStack> {
        public FluidTank(Point offset) {
            super(offset);
        }

        @Override
        public int getComponentHeight() {
            return 18;
        }

        @Override
        public int getComponentWidth() {
            return 18;
        }

        @Override
        public Class<FluidStack> getLayoutTypeClass() {
            return FluidStack.class;
        }

        @Override
        public int getComponentHorizontalGap() {
            return 0;
        }

        @Override
        public int getComponentVerticalGap() {
            return 0;
        }

        @Override
        public int getMaxHorizontalCount() {
            return 1;
        }

        @Override
        public int getMaxHorizontalCount(final int partAmount) {
            return Math.max((int) Math.ceil((double) partAmount / 4), 1);
        }

        @Override
        public int getComponentHorizontalSortingOrder() {
            return 100;
        }

        @Override
        public IIngredientRenderer<FluidStack> provideIngredientRenderer() {
            return new FluidStackRenderer(
                    1,
                    false,
                    getComponentWidth(),
                    getComponentHeight(),
                    RecipeLayoutHelper.PART_TANK_SHELL == null ? null : RecipeLayoutHelper.PART_TANK_SHELL.drawable);
        }

        @Override
        public int getRendererPaddingX() {
            return 0;
        }

        @Override
        public int getRendererPaddingY() {
            return 0;
        }

        @Override
        public void drawBackground(Minecraft mc) {
            if (RecipeLayoutHelper.PART_TANK_SHELL_BACKGROUND != null) {
                RecipeLayoutHelper.PART_TANK_SHELL_BACKGROUND.drawable.draw(mc, getOffset().x, getOffset().y);
            }
        }
    }

    public static class GasTank extends RecipeLayoutPart<mekanism.api.gas.GasStack> {
        public GasTank(Point offset) {
            super(offset);
        }

        @Override
        public int getComponentHeight() {
            return 18;
        }

        @Override
        public int getComponentWidth() {
            return 18;
        }

        @Override
        public IIngredientRenderer<mekanism.api.gas.GasStack> provideIngredientRenderer() {
            return new mekanism.client.jei.gas.GasStackRenderer(
                    1,
                    false,
                    getComponentWidth(),
                    getComponentHeight(),
                    RecipeLayoutHelper.PART_GAS_TANK_SHELL == null
                            ? null
                            : RecipeLayoutHelper.PART_GAS_TANK_SHELL.drawable);
        }

        @Override
        public Class<mekanism.api.gas.GasStack> getLayoutTypeClass() {
            return mekanism.api.gas.GasStack.class;
        }

        @Override
        public int getComponentHorizontalGap() {
            return 0;
        }

        @Override
        public int getComponentVerticalGap() {
            return 0;
        }

        @Override
        public int getMaxHorizontalCount() {
            return 1;
        }

        @Override
        public int getMaxHorizontalCount(final int partAmount) {
            return Math.max((int) Math.ceil((double) partAmount / 4), 1);
        }

        @Override
        public int getComponentHorizontalSortingOrder() {
            return 100;
        }

        @Override
        public int getRendererPaddingX() {
            return 0;
        }

        @Override
        public int getRendererPaddingY() {
            return 0;
        }

        @Override
        public void drawBackground(Minecraft mc) {
            if (RecipeLayoutHelper.PART_TANK_SHELL_BACKGROUND != null) {
                RecipeLayoutHelper.PART_TANK_SHELL_BACKGROUND.drawable.draw(mc, getOffset().x, getOffset().y);
            }
        }
    }

    public static class Energy extends RecipeLayoutPart<Long> {
        public Energy(Point offset) {
            super(offset);
        }

        @Override
        public int getComponentWidth() {
            return 18;
        }

        @Override
        public int getComponentHeight() {
            return 63;
        }

        @Override
        public Class<Long> getLayoutTypeClass() {
            return Long.class;
        }

        @Override
        public int getMaxHorizontalCount() {
            return 1;
        }

        @Override
        public int getComponentHorizontalGap() {
            return 0;
        }

        @Override
        public int getComponentVerticalGap() {
            return 0;
        }

        @Override
        public int getComponentHorizontalSortingOrder() {
            return 1000;
        }

        @Override
        public IIngredientRenderer<Long> provideIngredientRenderer() {
            throw new UnsupportedOperationException(
                    "Cannot provide Energy ingredientrenderer as this is no ingredient!");
        }

        @Override
        public int getRendererPaddingX() {
            return 0;
        }

        @Override
        public int getRendererPaddingY() {
            return 0;
        }

        @Override
        public void drawBackground(Minecraft mc) {
            if (RecipeLayoutHelper.PART_ENERGY_BACKGROUND != null) {
                RecipeLayoutHelper.PART_ENERGY_BACKGROUND.drawable.draw(mc, getOffset().x, getOffset().y);
            }
        }

        public void drawEnergy(Minecraft mc, long energy) {
            if (energy > 0 && RecipeLayoutHelper.PART_ENERGY_FOREGROUND != null) {
                RecipeLayoutHelper.PART_ENERGY_FOREGROUND.drawable.draw(mc, getOffset().x, getOffset().y);
            }
        }
    }

    public static class Item extends RecipeLayoutPart<ItemStack> {
        public Item(Point offset) {
            super(offset);
        }

        @Override
        public int getComponentHeight() {
            return 18;
        }

        @Override
        public int getComponentWidth() {
            return 18;
        }

        @Override
        public Class<ItemStack> getLayoutTypeClass() {
            return ItemStack.class;
        }

        @Override
        public int getMaxHorizontalCount() {
            return 4;
        }

        @Override
        public int getMaxHorizontalCount(final int partAmount) {
            if (partAmount <= 3) {
                return 1;
            }
            if (partAmount == 4) {
                return 2;
            }
            if (partAmount <= 9) {
                return 3;
            }
            if (partAmount == 12) {
                return 4;
            }
            int sqrt = (int) Math.round(Math.sqrt(partAmount));
            if (partAmount % sqrt == 0) {
                return sqrt;
            }
            int range = sqrt <= 3 ? sqrt : sqrt / 2;
            for (int i = 1; i < range; i++) {
                if (partAmount % (sqrt + i) == 0) {
                    return sqrt + i;
                }
                if (partAmount % (sqrt - i) == 0) {
                    return sqrt - i;
                }
            }
            return sqrt;
        }

        @Override
        public int getComponentVerticalGap() {
            return 0;
        }

        @Override
        public int getComponentHorizontalGap() {
            return 0;
        }

        @Override
        public int getComponentHorizontalSortingOrder() {
            return 10;
        }

        @Override
        public IIngredientRenderer<ItemStack> provideIngredientRenderer() {
            return new IngredientItemStackRenderer(Collections.emptyList());
        }

        @Override
        public IIngredientRenderer<ItemStack> provideIngredientRenderer(final RecipeJeiEntry<?> entry) {
            if (entry != null && !entry.itemOverlays().isEmpty()) {
                return new IngredientItemStackRenderer(entry.itemOverlays());
            }
            return provideIngredientRenderer();
        }

        @Override
        public int getRendererPaddingX() {
            return 1;
        }

        @Override
        public int getRendererPaddingY() {
            return 1;
        }

        @Override
        public void drawBackground(Minecraft mc) {
            if (RecipeLayoutHelper.PART_INVENTORY_CELL != null) {
                RecipeLayoutHelper.PART_INVENTORY_CELL.drawable.draw(mc, getOffset().x, getOffset().y);
            }
        }
    }
}
