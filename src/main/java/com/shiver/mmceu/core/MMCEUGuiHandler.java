package com.shiver.mmceu.core;

import com.shiver.mmceu.client.gui.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.IGuiHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class MMCEUGuiHandler implements IGuiHandler {
    @Override public PanelContainer getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id != PanelContainer.ID) return null;
        PanelContainer panel = PanelContainer.create(player, world, new BlockPos(x, y, z));
        return panel != null && panel.canInteractWith(player) ? panel : null;
    }

    @Override @SideOnly(Side.CLIENT)
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        PanelContainer panel = getServerGuiElement(id, player, world, x, y, z);
        if (panel == null) return null;
        return panel instanceof HatchContainer ? new HatchGui((HatchContainer) panel) : new ControllerDiagnosticGui(panel);
    }
}
