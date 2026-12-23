/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.client.gui;

import github.kasuminova.mmce.client.preview.ui.GuiBlueprintInspector;
import hellfirepvp.modularmachinery.ModularMachinery;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/**
 * This class is part of the Modular Machinery Mod
 * The complete source code for this mod can be found on github.
 * Class: GuiScreenBlueprint
 * Created by HellFirePvP
 * Date: 09.07.2017 / 21:08
 */
public class GuiScreenBlueprint extends GuiBlueprintInspector {
    public static final ResourceLocation GUI_TEXTURE =
        new ResourceLocation(ModularMachinery.MODID, "textures/gui/guiblueprint_new.png");

    public static final int X_SIZE = 184;
    public static final int Y_SIZE = 220;

    public GuiScreenBlueprint(DynamicMachine machine) {
        super(machine, null);
    }

    public GuiScreenBlueprint(DynamicMachine machine, @Nullable GuiScreen parentScreen) {
        super(machine, parentScreen);
    }
}
