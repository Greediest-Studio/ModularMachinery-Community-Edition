package com.shiver.mmceu.core;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.client.gui.HatchGuiRegistry;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.gui.container.PanelContainer;
import com.shiver.mmceu.client.gui.controller.GuiFactoryController;
import com.shiver.mmceu.client.gui.controller.GuiMachineController;
import com.shiver.mmceu.client.gui.hatch.GuiContainerEnergyHatch;
import com.shiver.mmceu.client.gui.hatch.GuiContainerFluidHatch;
import com.shiver.mmceu.client.gui.hatch.GuiContainerGroupInputConfig;
import com.shiver.mmceu.client.gui.hatch.GuiContainerItemBus;
import com.shiver.mmceu.client.gui.hatch.GuiContainerParallelController;
import com.shiver.mmceu.client.gui.hatch.GuiContainerSmartInterface;
import com.shiver.mmceu.client.gui.hatch.GuiContainerUpgradeBus;
import com.shiver.mmceu.client.gui.hatch.GuiMufflerHatch;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.IGuiHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class MMCEUGuiHandler implements IGuiHandler {
    @Override
    public PanelContainer getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id != PanelContainer.ID && id != PanelContainer.GROUP_CONFIG_ID) {
            return null;
        }
        PanelContainer panel = PanelContainer.create(player, world, new BlockPos(x, y, z));
        return panel != null && panel.canInteractWith(player) ? panel : null;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        PanelContainer panel = getServerGuiElement(id, player, world, x, y, z);
        if (panel == null) {
            return null;
        }
        if (id == PanelContainer.GROUP_CONFIG_ID && panel instanceof HatchContainer hatch) {
            return new GuiContainerGroupInputConfig(hatch);
        }
        if (panel instanceof ControllerContainer ctrl) {
            return ctrl.isFactory() ? new GuiFactoryController(ctrl) : new GuiMachineController(ctrl);
        }
        if (panel instanceof HatchContainer hatch) {
            return openOriginalHatchGui(hatch);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static Object openOriginalHatchGui(HatchContainer hatch) {
        Object custom = HatchGuiRegistry.create(hatch);
        if (custom != null) {
            return custom;
        }
        if (hatch.hatch().behavior(MufflerBehavior.class) != null) {
            return new GuiMufflerHatch(hatch);
        }
        HatchGuiSchema.Kind kind = hatch.schema().kind();
        return switch (kind) {
            case PARALLEL -> new GuiContainerParallelController(hatch);
            case SMART -> new GuiContainerSmartInterface(hatch);
            case UPGRADES -> new GuiContainerUpgradeBus(hatch);
            case FLUID_TANKS -> new GuiContainerFluidHatch(hatch);
            case ENERGY_BAR, HEADER_BAR -> new GuiContainerEnergyHatch(hatch);
            case ITEM_GRID, NONE -> new GuiContainerItemBus(hatch);
        };
    }
}
