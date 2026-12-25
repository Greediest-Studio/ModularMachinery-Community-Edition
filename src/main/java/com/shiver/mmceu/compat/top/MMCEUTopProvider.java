package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.TileController;
import mcjty.theoneprobe.api.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import java.util.function.Function;

public final class MMCEUTopProvider implements IProbeInfoProvider, Function<ITheOneProbe, Void> {
    private final TopSectionChain sections = TopSectionChain.defaults();
    @Override public Void apply(ITheOneProbe api) { api.registerProvider(this); return null; }
    public TopSectionChain sections() { return sections; }
    @Override public String getID() { return "mmceu:info_provider"; }
    @Override public void addProbeInfo(ProbeMode mode, IProbeInfo info, EntityPlayer player, World world,
                                       IBlockState state, IProbeHitData hit) {
        if (!world.isBlockLoaded(hit.getPos())) return;
        TileEntity tile = world.getTileEntity(hit.getPos());
        if (!(tile instanceof TileController || tile instanceof TileHatch)) return;
        TopContext ctx = new TopContext(mode != ProbeMode.NORMAL, player.isSneaking(), world.isRemote);
        TopLineSink out = new TopLineSink() {
            public void line(String text) { info.text(text); }
            public void item(net.minecraft.item.ItemStack stack) {
                info.horizontal().item(stack).itemLabel(stack).text(" ×" + stack.getCount());
            }
            public void progress(long value, long total) { info.progress(value, total); }
        };
        if (tile instanceof TileController controller && controller.structure() != null)
            sections.appendController(controller, ctx, out);
        if (tile instanceof TileHatch hatch) sections.appendHatch(hatch, ctx, out);
    }
}
