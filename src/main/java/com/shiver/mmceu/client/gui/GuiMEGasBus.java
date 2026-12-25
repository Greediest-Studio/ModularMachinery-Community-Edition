package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.compat.ae2.PktPatternAction;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasItem;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.Collections;

/**
 * Restored original MMCE ME Gas Input/Output Bus GUI:
 * - Input bus: mefluidinputbus.png (176x231, 9 gas config slots at y=35, 9 tanks at y=53..121, inv (8,149))
 * - Output bus: mefluidoutputbus.png (176x204, 9 tanks at y=26..94, inv (8,112))
 */
public final class GuiMEGasBus extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation TEX_INPUT = new ResourceLocation("mmceu", "textures/gui/mefluidinputbus.png");
    private static final ResourceLocation TEX_OUTPUT = new ResourceLocation("mmceu", "textures/gui/mefluidoutputbus.png");
    private static final int TANKS = 9;

    private final boolean output;
    private final int tankY;
    private GuiButton flushBtn;

    public GuiMEGasBus(HatchContainer container) {
        super(container);
        this.output = container.hatch().spec().role() == HatchRole.OUTPUT;
        this.xSize = 176;
        this.ySize = output ? 204 : 231;
        this.tankY = output ? 26 : 53;
        container.positionOriginal(null, 0, 8, output ? 112 : 149);
    }

    public boolean isOutput() { return output; }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (output) {
            flushBtn = addButton(new GuiButton(0, guiLeft - 18, guiTop + 8, 16, 16, "E"));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (output && button.id == 0) {
            MMCEUNetwork.CHANNEL.sendToServer(new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
        }
    }

    public int configSlotAt(int mouseX, int mouseY) {
        if (output) return -1;
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) return i;
        }
        return -1;
    }

    public void dropGhostGas(int index, @Nullable Gas gas) {
        if (output || index < 0 || index >= container.filterCount) return;
        if (gas == null) {
            container.filters.drop(index, null, "", 0);
            MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, 0, ItemStack.EMPTY));
            return;
        }
        ItemStack marker = new ItemStack(Items.PAPER);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("GasName", gas.getName());
        marker.setTagCompound(tag);
        container.filters.drop(index, marker, gas.getName(), 16000);
        MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, 16000, marker));
    }

    @Nullable
    private static Gas gasFromItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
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
        if (!name.isEmpty()) return GasRegistry.getGas(name);
        return gasFromItem(container.filters.template(index));
    }

    private void drawGasIcon(Gas gas, int x, int y, int w, int h) {
        int tint = gas.getTint();
        GlStateManager.color(((tint >> 16) & 0xFF) / 255F, ((tint >> 8) & 0xFF) / 255F, (tint & 0xFF) / 255F, 1F);
        TextureAtlasSprite sprite = gas.getSprite();
        if (sprite == null) sprite = mc.getTextureMapBlocks().getMissingSprite();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        drawTexturedModalRect(x, y, sprite, w, h);
        GlStateManager.color(1F, 1F, 1F, 1F);
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (output && flushBtn != null && flushBtn.isMouseOver()) {
            drawHoveringText(Collections.singletonList(I18n.format("gui.mepatternprovider.return_items")), mouseX, mouseY);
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
                        : I18n.format("tooltip.fluidhatch.empty") + (cap > 0 ? " (0 / " + formatNumber(cap) + " mB)" : "");
                drawHoveringText(Collections.singletonList(text), mouseX, mouseY);
                return;
            }
            if (!output && rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                Gas gas = configuredGas(i);
                if (gas != null) {
                    drawHoveringText(Collections.singletonList(gas.getLocalizedName()), mouseX, mouseY);
                    return;
                }
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawString(I18n.format(output ? "gui.megasoutputbus.title" : "gui.megasinputbus.title"),
                8, output ? 8 : 6, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, output ? ySize - 104 : ySize - 93, 0x404040);

        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (!output) {
                Gas filter = configuredGas(i);
                if (filter != null) drawGasIcon(filter, sx, 35, 16, 16);
            }
            long amount = data.getLong("Amount" + i);
            long rawCap = data.getLong("Capacity" + i);
            long visualCap = rawCap >= Integer.MAX_VALUE
                    ? (!output && container.filters.count(i) > 0 ? container.filters.count(i) : Math.max(amount, 16000L))
                    : Math.max(1L, rawCap);
            String name = data.getString("Gas" + i);
            Gas gas = name.isEmpty() ? null : GasRegistry.getGas(name);
            if (gas != null && amount > 0) {
                int h = Math.max(1, MathHelper.ceil(MathHelper.clamp((float) amount / (float) visualCap, 0F, 1F) * 68F));
                drawGasIcon(gas, sx, tankY + 68 - h, 16, h);
            }
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(output ? TEX_OUTPUT : TEX_INPUT);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
