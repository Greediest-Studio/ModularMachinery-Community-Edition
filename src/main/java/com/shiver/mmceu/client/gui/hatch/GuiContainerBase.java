package com.shiver.mmceu.client.gui.hatch;

import java.text.DecimalFormat;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.util.ResourceLocation;

public abstract class GuiContainerBase<T extends Container> extends GuiContainer {
    public static final ResourceLocation TEXTURES_EMPTY_GUI =
            new ResourceLocation("mmceu", "textures/gui/guismartinterface.png");
    private static final DecimalFormat NUMBER_FMT = new DecimalFormat("#,###");

    protected final T container;

    protected GuiContainerBase(T container) {
        super(container);
        this.container = container;
    }

    public T getContainer() {
        return container;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
        this.renderHoveredToolTip(mouseX, mouseY);
    }

    protected static String boundMachineName(String id, String fallback) {
        if (id.isEmpty()) {
            return fallback;
        }
        var machine = PreviewMachineBridge.resolve(new ResourceLocation(id));
        return machine == null ? fallback : machine.meta.localizedName();
    }

    protected static String formatNumber(long value) {
        return NUMBER_FMT.format(value);
    }
}
