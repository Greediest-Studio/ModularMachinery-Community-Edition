package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import hellfirepvp.astralsorcery.client.ClientScheduler;
import hellfirepvp.astralsorcery.client.sky.RenderAstralSkybox;
import hellfirepvp.astralsorcery.client.util.RenderConstellation;
import hellfirepvp.astralsorcery.client.util.SpriteLibrary;
import hellfirepvp.astralsorcery.client.util.TextureHelper;
import hellfirepvp.astralsorcery.client.util.resource.AssetLibrary;
import hellfirepvp.astralsorcery.client.util.resource.AssetLoader;
import hellfirepvp.astralsorcery.client.util.resource.BindableResource;
import hellfirepvp.astralsorcery.client.util.resource.SpriteSheetResource;
import hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry;
import hellfirepvp.astralsorcery.common.constellation.IConstellation;
import hellfirepvp.astralsorcery.common.data.research.ResearchManager;
import hellfirepvp.astralsorcery.common.util.data.Tuple;
import java.util.Collections;
import java.util.Random;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

public final class GuiStarlightInputHatch extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation TEXTURE =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/gui_starlightinputhatch.png");
    private static BindableResource texBlack;
    private final Random starRandom = new Random();

    public GuiStarlightInputHatch(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        container.positionOriginal(new int[0][0], 0, 8, 84);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bindTexture(TEXTURE);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);

        NBTTagCompound status = container.syncedData();
        int stored = status.getInteger("StarlightStored");
        int max = Math.max(1, status.getInteger("StarlightMax"));
        int required = status.getInteger("StarlightReq");

        renderStarlightBar(guiLeft + 6, guiTop + 69, 165, 10, stored, max, required);
        renderSkyBox(partialTicks, status.getString("Constellation"));
    }

    private void renderStarlightBar(int x, int y, int width, int height, int stored, int max, int required) {
        if (texBlack == null) {
            texBlack = AssetLibrary.loadTexture(AssetLoader.TextureLocation.MISC, "black");
        }
        GlStateManager.pushMatrix();
        texBlack.bind();
        drawTexturedQuad(x, y, width, height, 0, 0, 1, 1);

        float ratio = Math.max(0.0F, Math.min(1.0F, (float) stored / (float) max));
        int fillWidth = (int) (width * ratio);
        if (fillWidth > 0) {
            SpriteSheetResource sprite = SpriteLibrary.spriteStarlight;
            sprite.getResource().bindTexture();
            Tuple<Double, Double> uv = sprite.getUVOffset(ClientScheduler.getClientTick());
            double u = uv.key;
            double v = uv.value;
            drawTexturedQuad(
                    x, y, fillWidth, height, u, v, u + sprite.getULength() * ratio, v + sprite.getVLength());
        }

        if (required > stored) {
            float reqRatio = Math.max(0.0F, Math.min(1.0F, (float) required / (float) max));
            int reqWidth = (int) (width * reqRatio);
            int delta = reqWidth - fillWidth;
            if (delta > 0) {
                GlStateManager.disableTexture2D();
                GlStateManager.enableBlend();
                GlStateManager.color(0x50 / 255.0F, 0x78 / 255.0F, 0xE7 / 255.0F, 0.4F);
                drawRect(x + fillWidth, y, x + fillWidth + delta, y + height, 0x665078E7);
                GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                GlStateManager.enableTexture2D();
            }
        }
        TextureHelper.refreshTextureBindState();
        GlStateManager.popMatrix();
    }

    private void renderSkyBox(float partialTicks, String constellationName) {
        GlStateManager.pushMatrix();
        GlStateManager.enableBlend();
        RenderAstralSkybox.TEX_STAR_1.bind();
        starRandom.setSeed(0x889582997FF29A92L);
        for (int i = 0; i < 16; i++) {
            int sx = guiLeft + 60 + starRandom.nextInt(54);
            int sy = guiTop + 7 + starRandom.nextInt(54);
            float brightness = 0.3F
                    + RenderConstellation.stdFlicker(
                                    ClientScheduler.getClientTick(), partialTicks, 10 + starRandom.nextInt(20))
                            * 0.6F;
            GlStateManager.color(brightness, brightness, brightness, brightness);
            drawTexturedQuad(sx, sy, 5, 5, 0, 0, 1, 1);
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();

        if (constellationName != null && !constellationName.isEmpty()) {
            IConstellation constellation = ConstellationRegistry.getConstellationByName(constellationName);
            if (constellation != null
                    && ResearchManager.clientProgress.hasConstellationDiscovered(constellation)) {
                starRandom.setSeed(0x61FF25A5B7C24109L);
                RenderConstellation.renderConstellationIntoGUI(
                        constellation,
                        guiLeft + 61,
                        guiTop + 9,
                        0,
                        58,
                        58,
                        2,
                        new RenderConstellation.BrightnessFunction() {
                            @Override
                            public float getBrightness() {
                                return RenderConstellation.conCFlicker(
                                        mc.world.getTotalWorldTime(), partialTicks, 5 + starRandom.nextInt(5));
                            }
                        },
                        true,
                        false);
            }
        }
        TextureHelper.refreshTextureBindState();
        GlStateManager.popMatrix();
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        NBTTagCompound status = container.syncedData();
        int relX = mouseX - guiLeft;
        int relY = mouseY - guiTop;
        if (relX >= 10 && relX <= 168 && relY >= 70 && relY <= 77) {
            drawHoveringText(
                    Collections.singletonList(
                            I18n.format("tooltips.mmceu.starlight", status.getInteger("StarlightStored"))),
                    relX,
                    relY);
        } else if (relX >= 56 && relX <= 120 && relY >= 4 && relY <= 68) {
            String constellationName = status.getString("Constellation");
            if (!constellationName.isEmpty()) {
                IConstellation c = ConstellationRegistry.getConstellationByName(constellationName);
                if (c != null && ResearchManager.clientProgress.hasConstellationDiscovered(c)) {
                    drawHoveringText(Collections.singletonList(I18n.format(c.getUnlocalizedName())), relX, relY);
                }
            }
        }
    }

    private static void drawTexturedQuad(
            int x, int y, int width, int height, double uMin, double vMin, double uMax, double vMax) {
        Tessellator tes = Tessellator.getInstance();
        BufferBuilder vb = tes.getBuffer();
        vb.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        vb.pos(x, y + height, 0).tex(uMin, vMax).endVertex();
        vb.pos(x + width, y + height, 0).tex(uMax, vMax).endVertex();
        vb.pos(x + width, y, 0).tex(uMax, vMin).endVertex();
        vb.pos(x, y, 0).tex(uMin, vMin).endVertex();
        tes.draw();
    }
}
