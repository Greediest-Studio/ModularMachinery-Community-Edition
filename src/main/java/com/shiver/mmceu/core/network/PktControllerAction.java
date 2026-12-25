package com.shiver.mmceu.core.network;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.validation.StructureEventHook;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;

public final class PktControllerAction extends TileRequest<PktControllerAction> {
    public static final int REFRESH = -1, TOGGLE_MODEL = -2;

    public PktControllerAction() {}

    public PktControllerAction(BlockPos pos, int modeOrAction) {
        super(pos, modeOrAction);
    }

    @Override
    protected void apply(EntityPlayerMP player, TileEntity target) {
        if (!(target instanceof TileController tile)) {
            return;
        }
        if (action == REFRESH && tile.structure() == null) {
            tile.requestAutoForm();
        } else if (tile.structure() == null || tile.structure().definition == null) {
            return;
        } else if (action == REFRESH) {
            StructureEventHook.forWorld(player.world).validator().requestRefresh(tile.structure(), true);
        } else if (action == TOGGLE_MODEL) {
            tile.toggleModel();
        } else if (action >= 0 && action < tile.modes().size()) {
            if (tile.selectMode(action)) {
                tile.markDirty();
                net.minecraft.block.state.IBlockState state = player.world.getBlockState(pos);
                player.world.notifyBlockUpdate(pos, state, state, 2);
            }
        }
    }
}
