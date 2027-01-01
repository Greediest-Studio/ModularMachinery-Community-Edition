package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.SlotState;
import java.util.Locale;

public final class EnergySection implements ITopSectionProvider {
    public int priority() {
        return 25;
    }

    @Override
    public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        if (tile.state() == MachineState.REDSTONE_DISABLED) {
            return;
        }
        long input = 0, output = 0;
        for (int slotIndex = tile.nextActiveSlot(0); slotIndex >= 0; slotIndex = tile.nextActiveSlot(slotIndex + 1)) {
            var slot = tile.slots().get(slotIndex);
            if (!slot.active() || slot.state() == SlotState.OUTPUT_BLOCKED) {
                continue;
            }
            input = ResourceAmounts.add(input, slot.energyPerTick(true));
            output = ResourceAmounts.add(output, slot.energyPerTick(false));
        }
        if (input == 0 && output == 0) {
            return;
        }
        TopLineSink box = out.box();
        if (input > 0) {
            box.line("§b" + loc("top.energy.input") + "§c" + format(input, ctx.sneaking) + " FE/t");
        }
        if (output > 0) {
            box.line("§b" + loc("top.energy.output") + "§c" + format(output, ctx.sneaking) + " FE/t");
        }
    }

    public static String format(long amount, boolean full) {
        if (full) {
            return String.format(Locale.ROOT, "%,d", amount);
        }
        if (amount < 1000) {
            return Long.toString(amount);
        }
        double value = amount;
        int unit = 0;
        while (value >= 999.95 && unit < 6) {
            value /= 1000;
            unit++;
        }
        String number = String.format(Locale.ROOT, "%.1f", value);
        if (number.endsWith(".0")) {
            number = number.substring(0, number.length() - 2);
        }
        return number + " kMGTPE".charAt(unit);
    }
}
