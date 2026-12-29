package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUConstants;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.gui.IDrawableStatic;
import net.minecraft.util.ResourceLocation;

public final class RecipeLayoutHelper {
    public static final ResourceLocation LOCATION_JEI_ICONS =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jeirecipeicons_ce.png");
    public static final ResourceLocation LOCATION_WIDGETS =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/widgets.png");

    public static final int PROCESS_ARROW_WIDTH = 22;
    public static final int PROCESS_ARROW_HEIGHT = 15;

    public static IDrawableStatic PART_TANK_SHELL;
    public static IDrawableStatic PART_GAS_TANK_SHELL;
    public static IDrawableStatic PART_TANK_SHELL_BACKGROUND;
    public static IDrawableStatic PART_ENERGY_BACKGROUND;
    public static IDrawableStatic PART_ENERGY_FOREGROUND;
    public static IDrawableStatic PART_INVENTORY_CELL;
    public static IDrawableStatic PART_PROCESS_ARROW;
    public static IDrawableStatic PART_PROCESS_ARROW_ACTIVE;

    private RecipeLayoutHelper() {}

    public static void init(IGuiHelper guiHelper) {
        if (guiHelper == null || PART_TANK_SHELL != null) {
            return;
        }
        PART_TANK_SHELL = part(guiHelper, 0, 0, 18, 18);
        PART_GAS_TANK_SHELL = part(guiHelper, 0, 18, 18, 18);
        PART_INVENTORY_CELL = part(guiHelper, 54, 0, 18, 18);
        PART_TANK_SHELL_BACKGROUND = PART_INVENTORY_CELL;
        PART_ENERGY_FOREGROUND = part(guiHelper, 18, 0, 18, 54);
        PART_ENERGY_BACKGROUND = part(guiHelper, 36, 0, 18, 54);
        PART_PROCESS_ARROW = part(guiHelper, 72, 0, PROCESS_ARROW_WIDTH, PROCESS_ARROW_HEIGHT);
        PART_PROCESS_ARROW_ACTIVE = part(guiHelper, 72, 15, PROCESS_ARROW_WIDTH, PROCESS_ARROW_HEIGHT);
    }

    private static IDrawableStatic part(IGuiHelper gui, int u, int v, int w, int h) {
        return gui.drawableBuilder(LOCATION_JEI_ICONS, u, v, w, h).build();
    }
}
