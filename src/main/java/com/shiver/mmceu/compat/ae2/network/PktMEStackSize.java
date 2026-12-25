package com.shiver.mmceu.compat.ae2.network;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior;
import com.shiver.mmceu.core.network.TileRequest;
import com.shiver.mmceu.hatch.TileHatch;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;

public final class PktMEStackSize extends TileRequest<PktMEStackSize> {
    public PktMEStackSize() {}

    public PktMEStackSize(BlockPos pos, int maxStackSize) {
        super(pos, Math.max(1, maxStackSize));
    }

    @Override
    protected void apply(EntityPlayerMP player, TileEntity target) {
        if (!(target instanceof TileHatch hatch) || hatch.spec().role() != HatchRole.OUTPUT) {
            return;
        }
        MEHatchTransferBehavior transfer = hatch.behavior(MEHatchTransferBehavior.class);
        if (transfer != null && action >= 1) {
            transfer.setOutputMaxStackSize(action);
        }
    }
}
