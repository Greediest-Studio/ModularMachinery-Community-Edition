package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUConstants;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.gui.IDrawable;
import net.minecraft.util.ResourceLocation;

public final class RecipeLayoutHelper {
    public static final ResourceLocation LOCATION_JEI_ICONS =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jeirecipeicons_ce.png");
    public static final ResourceLocation LOCATION_WIDGETS =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/widgets.png");

    public static final int PROCESS_ARROW_WIDTH = 22;
    public static final int PROCESS_ARROW_HEIGHT = 15;

    static RecipePart PART_TANK_SHELL;
    static RecipePart PART_GAS_TANK_SHELL;
    static RecipePart PART_TANK_SHELL_BACKGROUND;
    static RecipePart PART_ENERGY_BACKGROUND;
    static RecipePart PART_ENERGY_FOREGROUND;
    static RecipePart PART_INVENTORY_CELL;
    static RecipePart PART_PROCESS_ARROW;
    static RecipePart PART_PROCESS_ARROW_ACTIVE;

    private RecipeLayoutHelper() {}

    public static void init(IGuiHelper guiHelper) {
        if (guiHelper == null || PART_TANK_SHELL != null) {
            return;
        }
        PART_TANK_SHELL = new RecipePart(guiHelper, LOCATION_JEI_ICONS, 0, 0, 18, 18);
        PART_GAS_TANK_SHELL = new RecipePart(guiHelper, LOCATION_JEI_ICONS, 0, 18, 18, 18);
        PART_TANK_SHELL_BACKGROUND = new RecipePart(guiHelper, LOCATION_JEI_ICONS, 54, 0, 18, 18);
        PART_ENERGY_FOREGROUND = new RecipePart(guiHelper, LOCATION_JEI_ICONS, 18, 0, 18, 54);
        PART_ENERGY_BACKGROUND = new RecipePart(guiHelper, LOCATION_JEI_ICONS, 36, 0, 18, 54);
        PART_INVENTORY_CELL = new RecipePart(guiHelper, LOCATION_JEI_ICONS, 54, 0, 18, 18);
        PART_PROCESS_ARROW =
                new RecipePart(guiHelper, LOCATION_JEI_ICONS, 72, 0, PROCESS_ARROW_WIDTH, PROCESS_ARROW_HEIGHT);
        PART_PROCESS_ARROW_ACTIVE =
                new RecipePart(guiHelper, LOCATION_JEI_ICONS, 72, 15, PROCESS_ARROW_WIDTH, PROCESS_ARROW_HEIGHT);
    }

    public static final class RecipePart {
        public final IDrawable drawable;
        public final int xSize, zSize;

        public RecipePart(
                IGuiHelper guiHelper, ResourceLocation location, int textureX, int textureZ, int xSize, int zSize) {
            this.drawable = guiHelper.createDrawable(location, textureX, textureZ, xSize, zSize);
            this.xSize = xSize;
            this.zSize = zSize;
        }
    }
}
