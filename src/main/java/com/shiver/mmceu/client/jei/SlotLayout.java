package com.shiver.mmceu.client.jei;

import com.github.bsideup.jabel.Desugar;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import mezz.jei.api.gui.IDrawable;
import net.minecraft.client.Minecraft;

@Desugar
public record SlotLayout(
        int width,
        int height,
        int padX,
        int padY,
        int gapX,
        int gapY,
        int sortOrder,
        IntUnaryOperator columnsForCount,
        @Nullable Supplier<IDrawable> background) {

    @Desugar
    public record Placed(JeiResourceAdapter<?> adapter, int x, int y) {
        public SlotLayout layout() {
            return adapter.layout();
        }
    }

    public static SlotLayout simple(int size, int maxColumns, int sortOrder) {
        return new SlotLayout(size, size, 0, 0, 0, 0, sortOrder, count -> maxColumns, null);
    }

    public static SlotLayout of(int width, int height, int gapX, int gapY, int maxColumns, int sortOrder) {
        return new SlotLayout(width, height, 0, 0, gapX, gapY, sortOrder, count -> maxColumns, null);
    }

    public int maxColumns(int count) {
        return columnsForCount.applyAsInt(count);
    }

    public void drawBackground(Minecraft mc, int x, int y) {
        if (background != null) {
            IDrawable drawable = background.get();
            if (drawable != null) {
                drawable.draw(mc, x, y);
            }
        }
    }
}
