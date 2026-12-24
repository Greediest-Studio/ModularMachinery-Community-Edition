package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.gui.HatchGui;
import com.shiver.mmceu.client.gui.HatchGuiLayout;
import com.shiver.mmceu.client.gui.UiRect;
import mezz.jei.api.gui.IGhostIngredientHandler;
import net.minecraft.item.ItemStack;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

public final class HatchGhostHandler implements IGhostIngredientHandler<HatchGui> {
    @Override public <I> List<Target<I>> getTargets(HatchGui gui, I ingredient, boolean start) {
        List<Target<I>> targets = new ArrayList<>();
        if (!(ingredient instanceof ItemStack) || ((ItemStack) ingredient).isEmpty()) return targets;
        HatchGuiLayout layout = gui.layout();
        for (int i = 0; i < layout.filterSlots().size(); i++) {
            int index = layout.first + i;
            UiRect rect = gui.screen(layout.filterSlots().get(i));
            targets.add(new Target<I>() {
                @Override public Rectangle getArea() { return new Rectangle(rect.x, rect.y, rect.width, rect.height); }
                @Override public void accept(I value) {
                    if (gui.layout() == layout && value instanceof ItemStack) gui.drop(index, (ItemStack) value);
                }
            });
        }
        return targets;
    }
    @Override public void onComplete() {}
}
