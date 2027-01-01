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
    private static final int ITEM_SLOTS = 20;
    private static final int ITEM_COLUMNS = 5;
    private static final int TANK_COUNT = 6;
    private static final int TANK_COLUMNS = 2;
    private static final int TANK_WIDTH = 25;
    private static final int TANK_HEIGHT = 16;
    private static final int TEXT_COLOR = 0x404040;

    public GuiSelfCycle(HatchContainer container) {
        super(container);
        xSize = 256;
        ySize = 220;
        int[][] slots = new int[ITEM_SLOTS][2];
        for (int i = 0; i < slots.length; i++) {
            slots[i][0] = 27 + (i % ITEM_COLUMNS) * 18;
            slots[i][1] = 46 + (i / ITEM_COLUMNS) * 18;
        }
        container.positionOriginal(slots, 0, 47, ySize - 82);
    }

    private FluidStack fluidAt(int i) {
        var data = container.syncedData();
        var fluid = FluidRegistry.getFluid(data.getString("Fluid" + i));
        if (fluid == null) {
            return null;
        }
        return new FluidStack(
                fluid,
                data.getInteger("Amount" + i),
                data.hasKey("FluidTag" + i) ? data.getCompoundTag("FluidTag" + i) : null);
    }

    private int tankX(int i) {
        return guiLeft + 169 + (i % TANK_COLUMNS) * 29;
    }

    private int tankY(int i) {
        return guiTop + 45 + (i / TANK_COLUMNS) * 20;
    }

    private int tankAt(int x, int y) {
        for (int i = 0; i < TANK_COUNT; i++) {
            int left = tankX(i);
            int top = tankY(i);
            if (x >= left && x < left + TANK_WIDTH && y >= top && y < top + TANK_HEIGHT) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        int tank = tankAt(x, y);
        if (tank < 0) {
            super.mouseClicked(x, y, button);
        } else {
            MMCEUNetwork.CHANNEL.sendToServer(
                    new HatchAction(container.windowId, HatchAction.Kind.TANK_INTERACT, tank, 0, null));
        }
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
        FluidStack fluid = fluidAt(i);
        String name;
        if (!gas.isEmpty()) {
            name = GasView.name(gas);
        } else if (fluid != null) {
            name = fluid.getLocalizedName();
        } else {
            name = I18n.format(KEY + "empty");
        }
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
        fontRenderer.drawString(I18n.format(KEY + "title"), 8, 6, TEXT_COLOR);
        String items = I18n.format(KEY + "items");
        String fluids = I18n.format(KEY + "fluids");
        fontRenderer.drawString(items, 71 - fontRenderer.getStringWidth(items) / 2, 27, TEXT_COLOR);
        fontRenderer.drawString(fluids, 195 - fontRenderer.getStringWidth(fluids) / 2, 27, TEXT_COLOR);
        fontRenderer.drawString(I18n.format("container.inventory"), 47, ySize - 94, TEXT_COLOR);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(BACKGROUND);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);

        var data = container.syncedData();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        for (int i = 0; i < TANK_COUNT; i++) {
            int amount = data.getInteger("Amount" + i);
            if (amount <= 0) {
                continue;
            }
            String gas = data.getString("Gas" + i);
            FluidStack stack = fluidAt(i);
            TextureAtlasSprite sprite;
            int tint;
            if (!gas.isEmpty()) {
                sprite = GasView.sprite(gas);
                tint = GasView.tint(gas);
            } else if (stack != null) {
                var fluid = stack.getFluid();
                if (fluid.getStill(stack) == null) {
                    continue;
                }
                tint = fluid.getColor(stack);
                sprite = mc.getTextureMapBlocks()
                        .getAtlasSprite(fluid.getStill(stack).toString());
            } else {
                continue;
            }
            int width = (int) Math.ceil((double) TANK_WIDTH * amount / Math.max(1, data.getLong("Capacity" + i)));
            GlStateManager.color((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, 1);
            drawTexturedModalRect(
                    tankX(i),
                    tankY(i),
                    sprite == null ? mc.getTextureMapBlocks().getMissingSprite() : sprite,
                    width,
                    TANK_HEIGHT);
        }
        GlStateManager.color(1, 1, 1, 1);
    }

    /** Isolates optional Mekanism API references so this screen loads without Mekanism installed. */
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
