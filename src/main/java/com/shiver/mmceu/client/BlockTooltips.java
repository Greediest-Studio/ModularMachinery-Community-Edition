package com.shiver.mmceu.client;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.machine.BlockController;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;

public final class BlockTooltips {
    private BlockTooltips() {}

    public static void append(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (!(stack.getItem() instanceof ItemBlock item)) {
            return;
        }
        if (item.getBlock() instanceof BlockHatch hatch) {
            if (stack.hasTagCompound() && stack.getTagCompound().hasKey(BlockHatch.DROP_NBT_KEY, 10)) {
                String path = hatch.spec().id().getPath();
                if ("me_item_input".equals(path) || "me_item_output".equals(path)) {
                    event.getToolTip().add(TextFormatting.GRAY + I18n.format("gui.meitembus.nbt_stored"));
                } else if ("me_pattern_provider".equals(path)) {
                    event.getToolTip().add(TextFormatting.GRAY + I18n.format("gui.mepatternprovider.nbt_stored"));
                }
            }
            for (HatchSpec.Tooltip line : hatch.spec().tooltips()) {
                String key = line.key;
                Object[] values = line.values.toArray();
                if (key.startsWith("tooltip.energyhatch.")) {
                    var config = com.shiver.mmceu.core.config.MMCEUConfig.current.client;
                    var unit = config.energyUnit;
                    if (!config.showEnergy(unit)) continue;
                    NumberFormat numbers = NumberFormat.getIntegerInstance(Locale.ROOT);
                    values = new Object[] {
                        numbers.format(unit.display(((Number) values[0]).longValue())) + " " + unit.label()
                    };
                }
                event.getToolTip().add(TextFormatting.GRAY + I18n.format(key, values));
            }
        } else if (item.getBlock() instanceof BlockController && event.getEntityPlayer() != null) {
            UUID owner = BlockController.stackOwner(stack);
            if (owner != null) {
                event.getToolTip()
                        .add(I18n.format(
                                owner.equals(event.getEntityPlayer().getUniqueID())
                                        ? "tooltip.item.controller.owner.self"
                                        : "tooltip.item.controller.owner.not_self"));
            }
        }
    }
}
