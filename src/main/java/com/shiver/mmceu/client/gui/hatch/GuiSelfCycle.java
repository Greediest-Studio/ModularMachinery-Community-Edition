package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.Arrays;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

public final class GuiSelfCycle extends GuiContainerBase<HatchContainer> {
    private static final String KEY = "gui.mmceu.self_cycle_assembly_hatch.";
    private static final ResourceLocation BACKGROUND =
            new ResourceLocation("mmceu", "textures/gui/container/input_assembly_huge.png");

    public GuiSelfCycle(HatchContainer container) {
        super(container);
        xSize = 256;
        ySize = 220;
        int[][] slots = new int[20][2];
        for (int i = 0; i < slots.length; i++) {
            slots[i][0] = 27 + i % 5 * 18;
            slots[i][1] = 46 + i / 5 * 18;
        }
        container.positionOriginal(slots, 0, 47, ySize - 82);
    }

    private FluidStack fluidAt(int i) {
        var data = container.syncedData();
        var fluid = FluidRegistry.getFluid(data.getString("Fluid" + i));
        if (fluid == null) return null;
        return new FluidStack(
                fluid,
                data.getInteger("Amount" + i),
                data.hasKey("FluidTag" + i) ? data.getCompoundTag("FluidTag" + i) : null);
    }

    private int tankX(int i) {
        return guiLeft + 169 + i % 2 * 29;
    }

    private int tankY(int i) {
        return guiTop + 45 + i / 2 * 20;
    }

    private int tankAt(int x, int y) {
        for (int i = 0; i < 6; i++) {
            if (x >= tankX(i) && x < tankX(i) + 25 && y >= tankY(i) && y < tankY(i) + 16) return i;
        }
        return -1;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        int tank = tankAt(x, y);
        if (tank < 0) super.mouseClicked(x, y, button);
        else
            MMCEUNetwork.CHANNEL.sendToServer(
                    new HatchAction(container.windowId, HatchAction.Kind.TANK_INTERACT, tank, 0, null));
    }

    @Override
    protected void renderHoveredToolTip(int x, int y) {
        int i = tankAt(x, y);
        if (i < 0) {
            super.renderHoveredToolTip(x, y);
            return;
        }
        var data = container.syncedData();
        String gas = data.getString("Gas" + i);
        var fluid = fluidAt(i);
        String name = !gas.isEmpty()
                ? GasView.name(gas)
                : fluid == null ? I18n.format(KEY + "empty") : fluid.getLocalizedName();
        drawHoveringText(
                Arrays.asList(
                        name,
                        I18n.format(
                                KEY + (gas.isEmpty() ? "amount.fluid" : "amount.gas"),
                                data.getLong("Amount" + i),
                                data.getLong("Capacity" + i))),
                x,
                y);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        fontRenderer.drawString(I18n.format(KEY + "title"), 8, 6, 0x404040);
        String items = I18n.format(KEY + "items"), fluids = I18n.format(KEY + "fluids");
        fontRenderer.drawString(items, 71 - fontRenderer.getStringWidth(items) / 2, 27, 0x404040);
        fontRenderer.drawString(fluids, 195 - fontRenderer.getStringWidth(fluids) / 2, 27, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 47, ySize - 94, 0x404040);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(BACKGROUND);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);
        var data = container.syncedData();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        for (int i = 0; i < 6; i++) {
            int amount = data.getInteger("Amount" + i);
            if (amount <= 0) continue;
            String gas = data.getString("Gas" + i);
            FluidStack stack = fluidAt(i);
            TextureAtlasSprite sprite;
            int tint;
            if (!gas.isEmpty()) {
                sprite = GasView.sprite(gas);
                tint = GasView.tint(gas);
            } else if (stack != null) {
                var fluid = stack.getFluid();
                tint = fluid.getColor(stack);
                if (fluid.getStill(stack) == null) continue;
                sprite = mc.getTextureMapBlocks()
                        .getAtlasSprite(fluid.getStill(stack).toString());
            } else continue;
            int width = (int) Math.ceil(25d * amount / Math.max(1, data.getLong("Capacity" + i)));
            GlStateManager.color((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, 1);
            drawTexturedModalRect(
                    tankX(i),
                    tankY(i),
                    sprite == null ? mc.getTextureMapBlocks().getMissingSprite() : sprite,
                    width,
                    16);
        }
        GlStateManager.color(1, 1, 1, 1);
    }

    private static final class GasView {
        static String name(String id) {
            var gas = mekanism.api.gas.GasRegistry.getGas(id);
            return gas == null ? id : gas.getLocalizedName();
        }

        static int tint(String id) {
            var gas = mekanism.api.gas.GasRegistry.getGas(id);
            return gas == null ? -1 : gas.getTint();
        }

        static TextureAtlasSprite sprite(String id) {
            var gas = mekanism.api.gas.GasRegistry.getGas(id);
            return gas == null ? null : gas.getSprite();
        }
    }
}
