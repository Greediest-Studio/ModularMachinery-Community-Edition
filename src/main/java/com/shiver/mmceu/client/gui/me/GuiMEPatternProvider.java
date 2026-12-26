package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.gui.hatch.GuiContainerBase;
import com.shiver.mmceu.compat.ae2.network.PktPatternAction;
import com.shiver.mmceu.compat.ae2.pattern.PatternBlockingStateMachine;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.lwjgl.input.Mouse;

public final class GuiMEPatternProvider extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation GUI_TEXTURE =
            new ResourceLocation("mmceu", "textures/gui/mepatternprovider.png");

    private static final int RETURN_X = 215, RETURN_Y = 7, BTN_SIZE = 16;
    private static final int MODE_X = 233, MODE_Y = 7;
    private static final int TIP_X = 240, TIP_Y = 157, TIP_W = 9, TIP_H = 11;
    private static final int CACHE_X = 180, CACHE_Y = 27, CACHE_COLS = 3, CACHE_ROWS = 7, CACHE_CELL = 18;
    private static final int SCROLL_X = 239, SCROLL_Y = 28, SCROLL_W = 9, SCROLL_H = 124, THUMB_H = 18;

    private boolean pressingReturn;
    private boolean pressingMode;
    private boolean draggingScroll;
    private int cacheRowScroll;

    public GuiMEPatternProvider(HatchContainer container) {
        super(container);
        this.xSize = 256;
        this.ySize = 196;
        int total = container.hatchItemSlots();
        int patternSlots = Math.min(36, total);
        int extraSlots = Math.min(2, Math.max(0, total - 36));
        int[][] coords = new int[patternSlots + extraSlots][2];
        for (int i = 0; i < patternSlots; i++) {
            coords[i][0] = 8 + (i % 9) * 18;
            coords[i][1] = 28 + (i / 9) * 18;
        }
        if (extraSlots >= 1) {
            coords[patternSlots][0] = 181;
            coords[patternSlots][1] = 172;
        }
        if (extraSlots >= 2) {
            coords[patternSlots + 1][0] = 199;
            coords[patternSlots + 1][1] = 172;
        }
        container.positionOriginal(coords, 0, 8, 114);
    }

    private int currentMode() {
        NBTTagCompound data = container.syncedData();
        int ordinal = data.getInteger("PatternMode");
        int count = PatternBlockingStateMachine.Mode.values().length;
        return ordinal >= 0 && ordinal < count ? ordinal : 0;
    }

    private static int modeIconU(PatternBlockingStateMachine.Mode mode) {
        return switch (mode) {
            case DEFAULT -> 140;
            case BLOCKING_MODE -> 158;
            case CRAFTING_LOCK -> 176;
            case SMART_BLOCKING -> 122;
            case ISOLATED -> 104;
        };
    }

    private boolean inRect(int mouseX, int mouseY, int x, int y, int w, int h) {
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        return rx >= x && rx < x + w && ry >= y && ry < y + h;
    }

    private static final class CachedEntry {
        final ItemStack item;
        final FluidStack fluid;
        final int amount;
        String gasName;
        TextureAtlasSprite gasSprite;
        int gasTint;

        CachedEntry(ItemStack item, int amount) {
            this.item = item;
            this.fluid = null;
            this.amount = amount;
        }

        CachedEntry(FluidStack fluid) {
            this.item = ItemStack.EMPTY;
            this.fluid = fluid;
            this.amount = fluid.amount;
        }
    }

    private static final class GasEntries {
        static void append(NBTTagList gases, List<CachedEntry> list) {
            for (int i = 0; i < gases.tagCount(); i++) {
                NBTTagCompound tag = gases.getCompoundTagAt(i);
                mekanism.api.gas.Gas gas = mekanism.api.gas.GasRegistry.getGas(tag.getString("GasName"));
                int amount = tag.getInteger("Amount");
                if (gas == null || amount <= 0) {
                    continue;
                }
                CachedEntry entry = new CachedEntry(ItemStack.EMPTY, amount);
                entry.gasName = gas.getLocalizedName();
                entry.gasSprite = gas.getSprite();
                entry.gasTint = gas.getTint();
                list.add(entry);
            }
        }
    }

    private List<CachedEntry> cachedEntries() {
        NBTTagCompound data = container.syncedData();
        List<CachedEntry> list = new ArrayList<>();
        NBTTagList items = data.getTagList("CachedItems", 10);
        for (int i = 0; i < items.tagCount(); i++) {
            NBTTagCompound entry = items.getCompoundTagAt(i);
            ItemStack stack = new ItemStack(entry);
            if (!stack.isEmpty()) {
                int count = entry.hasKey("RealCount") ? entry.getInteger("RealCount") : stack.getCount();
                list.add(new CachedEntry(stack, Math.max(1, count)));
            }
        }
        NBTTagList fluids = data.getTagList("CachedFluids", 10);
        for (int i = 0; i < fluids.tagCount(); i++) {
            NBTTagCompound entry = fluids.getCompoundTagAt(i);
            Fluid f = FluidRegistry.getFluid(entry.getString("FluidName"));
            int amt = entry.getInteger("Amount");
            if (f != null && amt > 0) {
                list.add(new CachedEntry(new FluidStack(f, amt)));
            }
        }
        if (data.hasKey("CachedGases") && net.minecraftforge.fml.common.Loader.isModLoaded("mekanism")) {
            GasEntries.append(data.getTagList("CachedGases", 10), list);
        }
        return list;
    }

    private int maxRowScroll(int totalEntries) {
        int totalRows = (totalEntries + CACHE_COLS - 1) / CACHE_COLS;
        return Math.max(0, totalRows - CACHE_ROWS);
    }

    private boolean updateScrollFromMouse(int mouseX, int mouseY, int maxScroll) {
        if (maxScroll <= 0) {
            return false;
        }
        if (!draggingScroll && !inRect(mouseX, mouseY, SCROLL_X, SCROLL_Y, SCROLL_W, SCROLL_H)) {
            return false;
        }
        int ry = mouseY - guiTop;
        float ratio = Math.max(
                0.0F, Math.min(1.0F, (ry - SCROLL_Y - THUMB_H / 2.0F) / (float) Math.max(1, SCROLL_H - THUMB_H)));
        cacheRowScroll = Math.round(ratio * maxScroll);
        return true;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int mx = Mouse.getEventX() * this.width / this.mc.displayWidth;
            int my = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;
            if (inRect(mx, my, CACHE_X, CACHE_Y, 69, CACHE_ROWS * CACHE_CELL)) {
                int max = maxRowScroll(cachedEntries().size());
                if (max > 0) {
                    cacheRowScroll = Math.max(0, Math.min(max, cacheRowScroll + (wheel > 0 ? -1 : 1)));
                }
            }
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton == 0) {
            if (inRect(mouseX, mouseY, RETURN_X, RETURN_Y, BTN_SIZE, BTN_SIZE)) {
                pressingReturn = true;
                mc.getSoundHandler()
                        .playSound(PositionedSoundRecord.getMasterRecord(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                MMCEUNetwork.CHANNEL.sendToServer(
                        new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
                return;
            }
            if (inRect(mouseX, mouseY, MODE_X, MODE_Y, BTN_SIZE, BTN_SIZE)) {
                pressingMode = true;
                mc.getSoundHandler()
                        .playSound(PositionedSoundRecord.getMasterRecord(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                int next = (currentMode() + 1) % PatternBlockingStateMachine.Mode.values().length;
                MMCEUNetwork.CHANNEL.sendToServer(
                        new PktPatternAction(container.hatch().getPos(), next));
                return;
            }
            int max = maxRowScroll(cachedEntries().size());
            if (updateScrollFromMouse(mouseX, mouseY, max)) {
                draggingScroll = true;
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (draggingScroll && clickedMouseButton == 0) {
            updateScrollFromMouse(mouseX, mouseY, maxRowScroll(cachedEntries().size()));
            return;
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        pressingReturn = false;
        pressingMode = false;
        draggingScroll = false;
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (inRect(mouseX, mouseY, RETURN_X, RETURN_Y, BTN_SIZE, BTN_SIZE)) {
            drawHoveringText(
                    Arrays.asList(
                            I18n.format("gui.mepatternprovider.return_items"),
                            I18n.format("gui.mepatternprovider.return_items.desc")),
                    mouseX,
                    mouseY);
            return;
        }
        if (inRect(mouseX, mouseY, MODE_X, MODE_Y, BTN_SIZE, BTN_SIZE)) {
            PatternBlockingStateMachine.Mode cur = PatternBlockingStateMachine.Mode.values()[currentMode()];
            List<String> tips = new ArrayList<>();
            tips.add(I18n.format("gui.mepatternprovider.work_mode.desc"));
            tips.add((cur == PatternBlockingStateMachine.Mode.DEFAULT
                            ? I18n.format("gui.mepatternprovider.current")
                            : "")
                    + I18n.format("gui.mepatternprovider.default.desc"));
            tips.add((cur == PatternBlockingStateMachine.Mode.BLOCKING_MODE
                            ? I18n.format("gui.mepatternprovider.current")
                            : "")
                    + I18n.format("gui.mepatternprovider.blocking_mode.desc"));
            tips.add((cur == PatternBlockingStateMachine.Mode.CRAFTING_LOCK
                            ? I18n.format("gui.mepatternprovider.current")
                            : "")
                    + I18n.format("gui.mepatternprovider.crafting_lock_mode.desc"));
            tips.add((cur == PatternBlockingStateMachine.Mode.SMART_BLOCKING
                            ? I18n.format("gui.mepatternprovider.current")
                            : "")
                    + I18n.format("gui.mepatternprovider.enhanced_blocking_mode.desc"));
            tips.add((cur == PatternBlockingStateMachine.Mode.ISOLATED
                            ? I18n.format("gui.mepatternprovider.current")
                            : "")
                    + I18n.format("gui.mepatternprovider.isolation_input.desc"));
            drawHoveringText(tips, mouseX, mouseY);
            return;
        }
        if (inRect(mouseX, mouseY, TIP_X, TIP_Y, TIP_W, TIP_H)) {
            drawHoveringText(
                    Collections.singletonList(I18n.format("gui.mepatternprovider.single_inv.desc")), mouseX, mouseY);
            return;
        }
        List<CachedEntry> cached = cachedEntries();
        int max = maxRowScroll(cached.size());
        cacheRowScroll = Math.max(0, Math.min(cacheRowScroll, max));
        int start = cacheRowScroll * CACHE_COLS;
        int visible = Math.min(CACHE_COLS * CACHE_ROWS, cached.size() - start);
        for (int i = 0; i < visible; i++) {
            int cx = CACHE_X + (i % CACHE_COLS) * CACHE_CELL + 1;
            int cy = CACHE_Y + (i / CACHE_COLS) * CACHE_CELL + 1;
            if (inRect(mouseX, mouseY, cx, cy, 16, 16)) {
                CachedEntry e = cached.get(start + i);
                String name = e.fluid == null ? e.gasName : e.fluid.getLocalizedName();
                String label = name != null
                        ? name + ": " + formatNumber(e.amount) + " mB"
                        : e.item.getDisplayName() + " x" + formatNumber(e.amount);
                drawHoveringText(Collections.singletonList(label), mouseX, mouseY);
                return;
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawString(I18n.format("gui.mepatternprovider.title"), 7, 11, 0x404040);
        fontRenderer.drawString(I18n.format("gui.mepatternprovider.cached"), 180, 11, 0x404040);
        fontRenderer.drawString(I18n.format("gui.mepatternprovider.inventory"), 7, 101, 0x404040);
        fontRenderer.drawString(I18n.format("gui.mepatternprovider.single_inv"), 180, 158, 0x404040);

        List<CachedEntry> cached = cachedEntries();
        int max = maxRowScroll(cached.size());
        cacheRowScroll = Math.max(0, Math.min(cacheRowScroll, max));
        int start = cacheRowScroll * CACHE_COLS;
        int visible = Math.min(CACHE_COLS * CACHE_ROWS, cached.size() - start);
        for (int i = 0; i < visible; i++) {
            CachedEntry e = cached.get(start + i);
            int cx = CACHE_X + (i % CACHE_COLS) * CACHE_CELL + 1;
            int cy = CACHE_Y + (i / CACHE_COLS) * CACHE_CELL + 1;
            if (e.fluid != null || e.gasName != null) {
                int color = e.gasTint;
                TextureAtlasSprite sprite = e.gasSprite;
                if (e.fluid != null) {
                    color = e.fluid.getFluid().getColor(e.fluid);
                    ResourceLocation still = e.fluid.getFluid().getStill(e.fluid);
                    if (still != null) {
                        sprite = mc.getTextureMapBlocks().getAtlasSprite(still.toString());
                    }
                }
                if (sprite == null) {
                    sprite = mc.getTextureMapBlocks().getMissingSprite();
                }
                GlStateManager.color(
                        ((color >> 16) & 255) / 255F, ((color >> 8) & 255) / 255F, (color & 255) / 255F, 1F);
                mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                drawTexturedModalRect(cx, cy, sprite, 16, 16);
                GlStateManager.color(1F, 1F, 1F, 1F);
            } else {
                RenderHelper.enableGUIStandardItemLighting();
                itemRender.renderItemAndEffectIntoGUI(e.item, cx, cy);
                RenderHelper.disableStandardItemLighting();
            }
            String qty = GuiMETankBus.compactAmount(e.amount);
            GlStateManager.pushMatrix();
            GlStateManager.translate(cx + 1, cy + 11, 200);
            GlStateManager.scale(0.5F, 0.5F, 1.0F);
            fontRenderer.drawStringWithShadow(qty, 0, 0, 0xFFFFFFFF);
            GlStateManager.popMatrix();
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(GUI_TEXTURE);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);

        boolean hoverReturn = inRect(mouseX, mouseY, RETURN_X, RETURN_Y, BTN_SIZE, BTN_SIZE);
        int returnU = pressingReturn && hoverReturn ? 212 : hoverReturn ? 194 : 176;
        this.drawTexturedModalRect(guiLeft + RETURN_X, guiTop + RETURN_Y, returnU, 214, BTN_SIZE, BTN_SIZE);

        boolean hoverMode = inRect(mouseX, mouseY, MODE_X, MODE_Y, BTN_SIZE, BTN_SIZE);
        int modeBgU = pressingMode && hoverMode ? 230 : hoverMode ? 212 : 194;
        this.drawTexturedModalRect(guiLeft + MODE_X, guiTop + MODE_Y, modeBgU, 196, BTN_SIZE, BTN_SIZE);
        PatternBlockingStateMachine.Mode cur = PatternBlockingStateMachine.Mode.values()[currentMode()];
        this.drawTexturedModalRect(guiLeft + MODE_X, guiTop + MODE_Y, modeIconU(cur), 196, BTN_SIZE, BTN_SIZE);

        boolean hoverTip = inRect(mouseX, mouseY, TIP_X, TIP_Y, TIP_W, TIP_H);
        this.drawTexturedModalRect(guiLeft + TIP_X, guiTop + TIP_Y, hoverTip ? 241 : 230, 214, TIP_W, TIP_H);

        List<CachedEntry> cached = cachedEntries();
        int max = maxRowScroll(cached.size());
        cacheRowScroll = Math.max(0, Math.min(cacheRowScroll, max));
        int start = cacheRowScroll * CACHE_COLS;
        int visible = Math.min(CACHE_COLS * CACHE_ROWS, cached.size() - start);
        for (int i = 0; i < visible; i++) {
            int sx = CACHE_X + (i % CACHE_COLS) * CACHE_CELL;
            int sy = CACHE_Y + (i / CACHE_COLS) * CACHE_CELL;
            this.drawTexturedModalRect(guiLeft + sx, guiTop + sy, 220, 232, CACHE_CELL, CACHE_CELL);
        }
        int thumbOffset = max == 0 ? 0 : cacheRowScroll * (SCROLL_H - THUMB_H) / max;
        boolean hoverThumb = inRect(mouseX, mouseY, SCROLL_X, SCROLL_Y + thumbOffset, SCROLL_W, THUMB_H);
        int thumbU = max == 0 ? 209 : draggingScroll ? 198 : hoverThumb ? 187 : 176;
        this.drawTexturedModalRect(guiLeft + SCROLL_X, guiTop + SCROLL_Y + thumbOffset, thumbU, 232, SCROLL_W, THUMB_H);
    }
}
