package com.shiver.mmceu.compat.ae2.network;

import com.shiver.mmceu.compat.ae2.bus.MEFlushable;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternBlockingStateMachine;
import com.shiver.mmceu.core.network.TileRequest;
import com.shiver.mmceu.hatch.TileHatch;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;

public final class PktPatternAction extends TileRequest<PktPatternAction> {
    public static final int RETURN_RESIDUAL = -1;

    public PktPatternAction() {}

    public PktPatternAction(BlockPos pos, int modeOrAction) {
        super(pos, modeOrAction);
    }

    @Override
    protected void apply(EntityPlayerMP player, TileEntity target) {
        if (!(target instanceof TileHatch hatch)) {
            return;
        }
        MEPatternProviderBehavior provider = hatch.behavior(MEPatternProviderBehavior.class);
        if (provider != null) {
            if (action == RETURN_RESIDUAL) {
                provider.flushResidualsToNetwork();
            } else if (action >= 0 && action < PatternBlockingStateMachine.Mode.values().length) {
                provider.setMode(PatternBlockingStateMachine.Mode.values()[action]);
            }
            return;
        }
        if (action == RETURN_RESIDUAL) {
            MEFlushable transfer = hatch.behavior(MEFlushable.class);
            if (transfer != null) {
                transfer.flushResidualsToNetwork();
            }
        }
    }
}
