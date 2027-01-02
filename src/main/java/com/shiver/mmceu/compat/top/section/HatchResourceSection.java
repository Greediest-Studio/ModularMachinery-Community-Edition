package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.ArrayList;
import java.util.List;

public final class HatchResourceSection implements ITopSectionProvider {
    public int priority() {
        return 40;
    }

    @Override
    public void appendHatch(TileHatch tile, TopContext ctx, TopLineSink out) {
        if (ctx.loaded.test("appliedenergistics2") && Grid.append(tile, out)) {
            if (tile.ioRole() == com.shiver.mmceu.api.hatch.HatchRole.OUTPUT) {
                for (ResourceType<?, ?, ?> type : tile.spec().resources()) {
                    if ("mmceu".equals(type.id().getNamespace())
                            && "aspect".equals(type.id().getPath())) {
                        append(tile, type, out);
                    }
                }
            }
            return;
        }
        ParallelBehavior parallel = tile.behavior(ParallelBehavior.class);
        if (parallel != null && MMCEUConfig.current.top.showParallelControllerInfo) {
            ParallelSpeedSection.parallel(out, parallel.parallel(), parallel.maxParallel(), "");
        }
        for (ResourceType<?, ?, ?> type : tile.spec().resources()) {
            if (type == BuiltinResources.ITEM || type == BuiltinResources.FLUID) {
                continue;
            }
            if (type == BuiltinResources.ENERGY) {
                for (var handler : handlers(tile, BuiltinResources.ENERGY)) {
                    if (handler instanceof LongEnergyStorage energy && energy.getCapacityLong() > Integer.MAX_VALUE) {
                        out.line("§b" + EnergySection.format(energy.getEnergyLong(), true) + " / "
                                + EnergySection.format(energy.getCapacityLong(), true) + " FE");
                    }
                }
            } else if ("mmceu".equals(type.id().getNamespace())
                    && "gas".equals(type.id().getPath())) {
                if (ctx.loaded.test("mekanism")) {
                    Gas.append(tile, type, out);
                }
            } else if ("mmceu".equals(type.id().getNamespace())
                    && "dragon_breath".equals(type.id().getPath())) {
                if (ctx.loaded.test("iceandfire")) {
                    DragonBreath.append(tile, out);
                }
            } else {
                append(tile, type, out);
            }
        }
    }

    private static final class Grid {
        static boolean append(TileHatch tile, TopLineSink out) {
            var node = tile.behavior(com.shiver.mmceu.compat.ae2.MEGridNodeBehavior.class);
            if (node == null || !node.connection().requiresChannel) {
                return false;
            }
            out.line(
                    node.online()
                            ? "§a" + loc("top.mmceu.me.online")
                            : node.powered()
                                    ? "§e" + loc("top.mmceu.me.missing_channel")
                                    : "§c" + loc("top.mmceu.me.offline"));
            return true;
        }
    }

    private static final class Gas {
        static void append(TileHatch tile, ResourceType<?, ?, ?> type, TopLineSink out) {
            if (!(type instanceof com.shiver.mmceu.compat.mekanism.GasResourceType gasType)) {
                return;
            }
            for (var storage : handlers(tile, gasType)) {
                for (int slot = 0; slot < storage.getTankCount(); slot++) {
                    var stack = storage.getTank(slot);
                    if (stack == null || stack.amount <= 0) {
                        continue;
                    }
                    var gas = stack.getGas();
                    out.material(
                            gas.getIcon(),
                            gas.getTint(),
                            loc(gas.getTranslationKey()),
                            stack.amount + "/" + storage.getCapacity() + " mB");
                }
            }
        }
    }

    private static final class DragonBreath {
        static void append(TileHatch tile, TopLineSink out) {
            var behavior =
                    tile.behavior(com.shiver.mmceu.compat.iceandfire.IceAndFirePlugin.DragonBreathBehavior.class);
            if (behavior == null) {
                return;
            }
            out.line(loc(
                    behavior.isTypeLocked()
                            ? "top.mmceu.dragon_breath.locked.true"
                            : "top.mmceu.dragon_breath.locked.false"));
            out.line(loc("top.mmceu.dragon_breath.type") + " "
                    + loc("dragon.type." + behavior.type().getName()));
            out.line(loc("top.mmceu.dragon_breath.quantity") + " " + behavior.charges());
            out.line(loc("top.mmceu.next_refresh") + " " + behavior.secondsUntilNextRefresh());
        }
    }

    private static <H> List<H> handlers(TileHatch tile, ResourceType<?, ?, H> type) {
        List<H> handlers = new ArrayList<>();
        tile.collectResourceHandlers(type, handlers);
        return handlers;
    }

    private static <H> void append(TileHatch tile, ResourceType<?, ?, H> type, TopLineSink out) {
        ResourceTopFormatter<H> formatter = type.topFormatter();
        if (formatter == null) {
            out.line(type.id().toString());
            return;
        }
        for (H handler : handlers(tile, type)) {
            formatter.format(handler, out::line);
        }
    }
}
