package com.shiver.mmceu.core.network;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.validation.StructureEventHook;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;

public final class PktControllerAction extends TileRequest<PktControllerAction> {
    public static final int REFRESH = -1, TOGGLE_MODEL = -2;

    // Nonnegative action IDs select modes. Reserve -3 through -18 for off through level 15.
    private static final int REDSTONE_OFF = -3;

    public static int redstoneAction(int level) {
        if (level < 0 || level > 15) throw new IllegalArgumentException("Redstone threshold outside 0–15");
        return REDSTONE_OFF - level;
    }

    public PktControllerAction() {}

    public PktControllerAction(BlockPos pos, int modeOrAction) {
        super(pos, modeOrAction);
    }

    @Override
    protected void apply(EntityPlayerMP player, TileEntity target) {
        if (!(target instanceof TileController tile)) {
            return;
        }
        if (action <= REDSTONE_OFF && action >= REDSTONE_OFF - 15) {
            tile.setShutdownThreshold(REDSTONE_OFF - action);
            return;
        }
        if (tile.structure() == null || tile.structure().definition == null) {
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
