package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.TileController;
import java.util.function.Function;
import mcjty.theoneprobe.api.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Loader;

public final class MMCEUTopProvider implements IProbeInfoProvider, Function<ITheOneProbe, Void> {
    private final TopSectionChain sections = TopSectionChain.defaults();

    @Override
    public Void apply(ITheOneProbe api) {
        ElementOutputIcon.ID = api.registerElementFactory(ElementOutputIcon::new);
        api.registerProvider(this);
        return null;
    }

    public TopSectionChain sections() {
        return sections;
    }

    @Override
    public String getID() {
        return "mmceu:info_provider";
    }

    @Override
    public void addProbeInfo(
            ProbeMode mode, IProbeInfo info, EntityPlayer player, World world, IBlockState state, IProbeHitData hit) {
        if (world.isRemote || !world.isBlockLoaded(hit.getPos())) {
            return;
        }
        TileEntity tile = world.getTileEntity(hit.getPos());
        if (!(tile instanceof TileController || tile instanceof TileHatch)) {
            return;
        }
        boolean factory = false, requiresBlueprint = false;
        if (state.getBlock() instanceof BlockController block) {
            factory = block.isFactory();
            if (tile instanceof TileController controller
                    && controller.structure() == null
                    && block.boundMachineId() != null) {
                var registry = RegistryHolder.GLOBAL.current();
                var definition = registry == null ? null : registry.machines.get(block.boundMachineId());
                requiresBlueprint = definition != null && definition.meta.requiresBlueprint;
            }
        }
        TopContext context = new TopContext(
                mode != ProbeMode.NORMAL,
                player.isSneaking(),
                false,
                player.getUniqueID(),
                factory,
                requiresBlueprint,
                Loader::isModLoaded);
        Sink out = new Sink(info);
        if (tile instanceof TileController controller) {
            sections.appendController(controller, context, out);
        } else {
            sections.appendHatch((TileHatch) tile, context, out);
        }
    }

    static final class Sink implements TopLineSink {
        private final IProbeInfo info;

        Sink(IProbeInfo info) {
            this.info = info;
        }

        @Override
        public TopLineSink box() {
            return new Sink(info.vertical(info.defaultLayoutStyle().spacing(0).borderColor(0x801E90FF)));
        }

        @Override
        public void line(String text) {
            info.text(text);
        }

        private IProbeInfo row() {
            return info.horizontal(info.defaultLayoutStyle()
                    .alignment(ElementAlignment.ALIGN_CENTER)
                    .borderColor(null));
        }

        @Override
        public void item(ItemStack icon, String amount) {
            row().item(icon).itemLabel(icon).text(" ×" + amount);
        }

        @Override
        public void material(ResourceLocation texture, int tint, String label, String amount) {
            IProbeInfo line = row();
            if (texture != null) {
                line.element(new ElementOutputIcon(texture, tint));
            }
            line.text(label).text(" ×" + amount);
        }

        @Override
        public void progress(long elapsed, long total) {
            info.progress(elapsed, total);
        }

        @Override
        public void progress(long elapsed, long total, String label, boolean failed) {
            MMCEUConfig.TopConfig config = MMCEUConfig.current.top;
            row().text("§b" + TopLang.loc("top.recipe.progress") + ":  ")
                    .progress(
                            (int) (100.0 * elapsed / total),
                            100,
                            info.defaultProgressStyle()
                                    .prefix(label)
                                    .numberFormat(NumberFormat.NONE)
                                    .filledColor(
                                            failed
                                                    ? config.failureProgressBarFilledColor
                                                    : config.recipeProgressBarFilledColor)
                                    .alternateFilledColor(
                                            failed
                                                    ? config.failureProgressBarAlternateFilledColor
                                                    : config.recipeProgressBarAlternateFilledColor)
                                    .borderColor(
                                            failed
                                                    ? config.failureProgressBarBorderColor
                                                    : config.recipeProgressBarBorderColor)
                                    .backgroundColor(config.recipeProgressBarBackgroundColor));
        }
    }
}
