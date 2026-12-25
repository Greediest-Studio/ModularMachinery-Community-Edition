package com.shiver.mmceu.core;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.gui.container.PanelContainer;
import com.shiver.mmceu.client.gui.controller.GuiFactoryController;
import com.shiver.mmceu.client.gui.controller.GuiMachineController;
import com.shiver.mmceu.client.gui.hatch.GuiContainerEnergyHatch;
import com.shiver.mmceu.client.gui.hatch.GuiContainerFluidHatch;
import com.shiver.mmceu.client.gui.hatch.GuiContainerGroupInputConfig;
import com.shiver.mmceu.client.gui.hatch.GuiContainerItemBus;
import com.shiver.mmceu.client.gui.hatch.GuiContainerLifeEssence;
import com.shiver.mmceu.client.gui.hatch.GuiContainerParallelController;
import com.shiver.mmceu.client.gui.hatch.GuiContainerSmartInterface;
import com.shiver.mmceu.client.gui.hatch.GuiContainerUpgradeBus;
import com.shiver.mmceu.client.gui.me.GuiMEFluidBus;
import com.shiver.mmceu.client.gui.me.GuiMEGasBus;
import com.shiver.mmceu.client.gui.me.GuiMEItemBus;
import com.shiver.mmceu.client.gui.me.GuiMEPatternProvider;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.Locale;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Loader;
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
            String path = NamespaceAliases.normalize(hatch.hatch().spec().id())
                    .getPath()
                    .toLowerCase(Locale.ROOT);
            return new GuiContainerGroupInputConfig(hatch, "group_input".equals(path));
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
        String path =
                NamespaceAliases.normalize(hatch.hatch().spec().id()).getPath().toLowerCase(Locale.ROOT);
        if (Loader.isModLoaded("appliedenergistics2")) {
            if ("me_pattern_provider".equals(path)) {
                return new GuiMEPatternProvider(hatch);
            }
            if ("me_item_input".equals(path) || "me_item_output".equals(path)) {
                return new GuiMEItemBus(hatch);
            }
            if ("me_fluid_input".equals(path) || "me_fluid_output".equals(path)) {
                return new GuiMEFluidBus(hatch);
            }
            if (Loader.isModLoaded("mekanism") && ("me_gas_input".equals(path) || "me_gas_output".equals(path))) {
                return new GuiMEGasBus(hatch);
            }
        }
        if (path.startsWith("life_essence_")) {
            return new GuiContainerLifeEssence(hatch);
        }
        HatchGuiSchema.Kind kind = hatch.schema().kind();
        return switch (kind) {
            case PARALLEL -> new GuiContainerParallelController(hatch);
            case SMART -> new GuiContainerSmartInterface(hatch);
            case UPGRADES -> new GuiContainerUpgradeBus(hatch);
            case GROUP -> new GuiContainerGroupInputConfig(hatch);
            case FLUID_TANKS -> new GuiContainerFluidHatch(hatch);
            case ENERGY_BAR, HEADER_BAR -> path.startsWith("gas_")
                    ? new GuiContainerFluidHatch(hatch)
                    : new GuiContainerEnergyHatch(hatch);
            case ITEM_GRID, NONE -> new GuiContainerItemBus(hatch);
        };
    }
}
