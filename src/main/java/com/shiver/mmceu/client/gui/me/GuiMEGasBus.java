package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.config.MMCEUConfig;
import javax.annotation.Nullable;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasItem;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

public final class GuiMEGasBus extends GuiMETankBus<Gas> {
    public GuiMEGasBus(HatchContainer container) {
        super(container);
    }

    public void dropGhostGas(int index, @Nullable Gas gas) {
        if (output || index < 0 || index >= container.filterCount) {
            return;
        }
        if (gas == null) {
            sendGhostTemplate(index, "GasFilter", ItemStack.EMPTY, "", 0);
            return;
        }
        ItemStack marker = new ItemStack(Items.PAPER);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("GasName", gas.getName());
        marker.setTagCompound(tag);
        int target = Math.min(Math.max(1, defaultTarget()), container.hatch().maxFilterTarget());
        sendGhostTemplate(index, "GasFilter", marker, gas.getName(), target);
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
    protected String titleKey() {
        return output ? "gui.megasoutputbus.title" : "gui.megasinputbus.title";
    }

    @Override
    protected int defaultTarget() {
        return MMCEUConfig.current.hatches.meGasBusDefaultTarget;
    }

    @Override
    @Nullable
    protected Gas configuredResource(int index) {
        String name = container.syncedData().getString("GasFilter" + index);
        if (!name.isEmpty()) {
            return GasRegistry.getGas(name);
        }
        return gasFromItem(container.filters.template(index));
    }

    @Override
    @Nullable
    protected Gas tankResource(NBTTagCompound data, int index, long amount) {
        String name = data.getString("Gas" + index);
        return name.isEmpty() || amount <= 0 ? null : GasRegistry.getGas(name);
    }

    @Override
    protected String localizedName(Gas resource) {
        return resource.getLocalizedName();
    }

    @Override
    protected void drawResourceIcon(Gas gas, int x, int y, int height) {
        drawIcon(gas.getSprite(), gas.getTint(), x, y, height);
    }

    @Override
    protected void clearConfigSlot(int index) {
        dropGhostGas(index, null);
    }

    @Override
    protected boolean tryDropCarriedItem(int index, ItemStack carried) {
        Gas gas = gasFromItem(carried);
        if (gas != null) {
            dropGhostGas(index, gas);
            return true;
        }
        return false;
    }
}
