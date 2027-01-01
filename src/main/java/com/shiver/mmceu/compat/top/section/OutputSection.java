package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.machine.ExecutionPreview;
import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import com.shiver.mmceu.machine.TileController;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

public final class OutputSection implements ITopSectionProvider {
    public int priority() {
        return 60;
    }

    @com.github.bsideup.jabel.Desugar
    private record Key(Object material, int meta, NBTTagCompound tag, boolean tick) {}

    @Override
    public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        if (tile.state() == com.shiver.mmceu.api.machine.MachineState.REDSTONE_DISABLED) {
            return;
        }
        Map<Key, ExecutionPreview> products = new LinkedHashMap<>();
        for (int slotIndex = tile.nextActiveSlot(0); slotIndex >= 0; slotIndex = tile.nextActiveSlot(slotIndex + 1)) {
            var slot = tile.slots().get(slotIndex);
            if (!slot.active()) {
                continue;
            }
            for (var product : slot.outputPreview()) {
                Key key;
                if (product.stack() instanceof ItemRequirementStack item && item.isExact()) {
                    key = new Key(item.item(), item.meta(), item.tag(), product.perTick());
                } else if (product.stack() instanceof FluidRequirementStack fluid) {
                    key = new Key(fluid.fluid(), 0, fluid.tag(), product.perTick());
                } else if (ctx.loaded.test("mekanism")) {
                    key = GasBridge.key(product);
                    if (key == null) {
                        continue;
                    }
                } else {
                    continue;
                }
                products.merge(
                        key,
                        product,
                        (a, b) -> new ExecutionPreview(
                                a.stack(),
                                ResourceAmounts.add(a.min(), b.min()),
                                ResourceAmounts.add(a.max(), b.max()),
                                a.perTick()));
            }
        }
        if (products.isEmpty()) {
            return;
        }
        out.line("§b" + loc("top.recipe.outputs"));
        for (var product : products.values()) {
            String amount =
                    product.min() == product.max() ? Long.toString(product.max()) : product.min() + "–" + product.max();
            if (product.stack() instanceof ItemRequirementStack item) {
                out.item(item.output(1), amount + (product.perTick() ? "/t" : ""));
            } else {
                String volume = amount + (product.perTick() ? " mB/t" : " mB");
                if (product.stack() instanceof FluidRequirementStack fluid) {
                    FluidStack stack = new FluidStack(fluid.fluid(), 1, fluid.tag());
                    out.material(
                            fluid.fluid().getStill(stack),
                            fluid.fluid().getColor(stack),
                            loc(stack.getUnlocalizedName()),
                            volume);
                } else {
                    GasBridge.draw(product, out, volume);
                }
            }
        }
    }

    private static final class GasBridge {
        static Key key(ExecutionPreview product) {
            return product.stack() instanceof com.shiver.mmceu.compat.mekanism.GasRequirementStack gas
                    ? new Key(gas.gas(), 0, null, product.perTick())
                    : null;
        }

        static void draw(ExecutionPreview product, TopLineSink out, String volume) {
            var gas = ((com.shiver.mmceu.compat.mekanism.GasRequirementStack) product.stack()).gas();
            out.material(gas.getIcon(), gas.getTint(), loc(gas.getTranslationKey()), volume);
        }
    }
}
