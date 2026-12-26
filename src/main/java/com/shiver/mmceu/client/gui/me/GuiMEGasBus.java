package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.Collections;
import javax.annotation.Nullable;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasItem;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.MathHelper;

public final class GuiMEGasBus extends GuiMETankBus {
    public GuiMEGasBus(HatchContainer container) {
        super(container);
    }

    public void dropGhostGas(int index, @Nullable Gas gas) {
        if (output || index < 0 || index >= container.filterCount) {
            return;
        }
        container.syncedData().removeTag("GasFilter" + index);
        container.syncedData().removeTag("GasFilterAmt" + index);
        if (gas == null) {
            container.filters.drop(index, null, "", 0);
            MMCEUNetwork.CHANNEL.sendToServer(
                    new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, 0, ItemStack.EMPTY));
            return;
        }
        ItemStack marker = new ItemStack(Items.PAPER);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("GasName", gas.getName());
        marker.setTagCompound(tag);
        int target = Math.min(
                Math.max(1, MMCEUConfig.current.hatches.meGasBusDefaultTarget),
                container.hatch().maxFilterTarget());
        container.filters.drop(index, marker, gas.getName(), target);
        MMCEUNetwork.CHANNEL.sendToServer(
                new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, target, marker));
    }

    @Nullable
    private static Gas gasFromItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        if (stack.getItem() instanceof IGasItem gasItem) {
            GasStack gs = gasItem.getGas(stack);
            return gs == null ? null : gs.getGas();
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && tag.hasKey("GasName")) {
            return GasRegistry.getGas(tag.getString("GasName"));
        }
        return null;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        int idx = configSlotAt(mouseX, mouseY);
        if (idx >= 0) {
            if (mouseButton == 1) {
                dropGhostGas(idx, null);
                return;
            }
            ItemStack carried = mc.player.inventory.getItemStack();
            Gas gas = gasFromItem(carried);
            if (gas != null) {
                dropGhostGas(idx, gas);
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Nullable
    private Gas configuredGas(int index) {
        NBTTagCompound data = container.syncedData();
        String name = data.getString("GasFilter" + index);
        if (!name.isEmpty()) {
            return GasRegistry.getGas(name);
        }
        return gasFromItem(container.filters.template(index));
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (output && flushBtn != null && flushBtn.isMouseOver()) {
            drawHoveringText(
                    Collections.singletonList(I18n.format("gui.mepatternprovider.return_items")), mouseX, mouseY);
            return;
        }
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (rx >= sx && rx < sx + 16 && ry >= tankY && ry < tankY + 68) {
                long amount = data.getLong("Amount" + i);
                long cap = data.getLong("Capacity" + i);
                String name = data.getString("Gas" + i);
                Gas gas = name.isEmpty() ? null : GasRegistry.getGas(name);
                String text = gas != null && amount > 0
                        ? gas.getLocalizedName() + ": " + formatNumber(amount) + " mB"
                        : I18n.format("tooltip.fluidhatch.empty")
                                + (cap > 0 ? " (0 / " + formatNumber(cap) + " mB)" : "");
                drawHoveringText(Collections.singletonList(text), mouseX, mouseY);
                return;
            }
            if (!output && rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                Gas gas = configuredGas(i);
                if (gas != null) {
                    drawHoveringText(
                            Collections.singletonList(
                                    gas.getLocalizedName() + ": " + formatNumber(container.filterTarget(i)) + " mB"),
                            mouseX,
                            mouseY);
                    return;
                }
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawString(
                I18n.format(output ? "gui.megasoutputbus.title" : "gui.megasinputbus.title"),
                8,
                output ? 8 : 6,
                0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, output ? ySize - 104 : ySize - 93, 0x404040);

        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (!output) {
                Gas filter = configuredGas(i);
                if (filter != null) {
                    drawIcon(filter.getSprite(), filter.getTint(), sx, 35, 16);
                    drawTarget(i, sx);
                }
            }
            long amount = data.getLong("Amount" + i);
            long rawCap = data.getLong("Capacity" + i);
            long visualCap = rawCap >= Integer.MAX_VALUE
                    ? (!output && container.filterTarget(i) > 0
                            ? container.filterTarget(i)
                            : Math.max(amount, (long) Math.max(1, MMCEUConfig.current.hatches.meGasBusDefaultTarget)))
                    : Math.max(1L, rawCap);
            String name = data.getString("Gas" + i);
            Gas gas = name.isEmpty() ? null : GasRegistry.getGas(name);
            if (gas != null && amount > 0) {
                int h = Math.max(
                        1, MathHelper.ceil(MathHelper.clamp((float) amount / (float) visualCap, 0F, 1F) * 68F));
                drawIcon(gas.getSprite(), gas.getTint(), sx, tankY + 68 - h, h);
            }
        }
    }
}
