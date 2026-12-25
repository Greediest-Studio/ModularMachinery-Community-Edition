package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

public final class GuiContainerItemBus extends GuiContainerBase<HatchContainer> {
    private static final int PAGE_SIZE = 32;
    private int page;
    private final int pages;

    public int pages() {
        return pages;
    }

    private GuiButton prevBtn, nextBtn;

    public GuiContainerItemBus(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        this.pages = Math.max(1, (container.hatchItemSlots() + PAGE_SIZE - 1) / PAGE_SIZE);
        applyLayout();
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (pages > 1) {
            prevBtn = addButton(new GuiButton(0, guiLeft + xSize + 2, guiTop + 8, 20, 20, "<"));
            nextBtn = addButton(new GuiButton(1, guiLeft + xSize + 2, guiTop + 32, 20, 20, ">"));
            updateButtons();
        }
    }

    private void updateButtons() {
        if (prevBtn != null) {
            prevBtn.enabled = page > 0;
        }
        if (nextBtn != null) {
            nextBtn.enabled = page + 1 < pages;
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0 && page > 0) {
            page--;
            applyLayout();
            updateButtons();
        } else if (button.id == 1 && page + 1 < pages) {
            page++;
            applyLayout();
            updateButtons();
        }
    }

    private void applyLayout() {
        container.positionOriginal(
                slotCoordsFor(
                        container.hatchItemSlots(), container.hatch().spec().tier()),
                page * PAGE_SIZE,
                8,
                84);
    }

    private ResourceLocation textureFor() {
        int slots = container.hatchItemSlots();
        HatchTier tier = container.hatch().spec().tier();
        String suffix;
        if (slots <= 1 || tier == HatchTier.TINY) {
            suffix = "tiny";
        } else if (slots <= 4 || tier == HatchTier.SMALL) {
            suffix = "small";
        } else if (slots <= 6 || tier == HatchTier.NORMAL) {
            suffix = "normal";
        } else if (slots <= 9 || tier == HatchTier.REINFORCED) {
            suffix = "reinforced";
        } else if (slots <= 12 || tier == HatchTier.BIG) {
            suffix = "big";
        } else if (slots <= 16 || tier == HatchTier.HUGE) {
            suffix = "huge";
        } else {
            suffix = "ludicrous";
        }
        return new ResourceLocation("mmceu", "textures/gui/inventory_" + suffix + ".png");
    }

    private static int[][] slotCoordsFor(int slots, HatchTier tier) {
        if (slots <= 1 || tier == HatchTier.TINY) {
            return new int[][] {{81, 30}};
        }
        if (slots <= 4 || tier == HatchTier.SMALL) {
            return new int[][] {{70, 18}, {88, 18}, {70, 36}, {88, 36}};
        }
        if (slots <= 6 || tier == HatchTier.NORMAL) {
            return grid(3, 2, 61, 18);
        }
        if (slots <= 9 || tier == HatchTier.REINFORCED) {
            return grid(3, 3, 61, 13);
        }
        if (slots <= 12 || tier == HatchTier.BIG) {
            return grid(4, 3, 52, 18);
        }
        if (slots <= 16 || tier == HatchTier.HUGE) {
            return grid(4, 4, 53, 8);
        }
        return grid(8, 4, 17, 8);
    }

    private static int[][] grid(int cols, int rows, int startX, int startY) {
        int[][] out = new int[cols * rows][2];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                out[r * cols + c][0] = startX + c * 18;
                out[r * cols + c][1] = startY + r * 18;
            }
        }
        return out;
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        if (pages > 1) {
            fontRenderer.drawStringWithShadow((page + 1) + "/" + pages, xSize + 4, 56, 0xFFFFFF);
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(textureFor());
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
