package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import hellfirepvp.astralsorcery.client.ClientScheduler;
import hellfirepvp.astralsorcery.client.sky.RenderAstralSkybox;
import hellfirepvp.astralsorcery.client.util.RenderConstellation;
import hellfirepvp.astralsorcery.client.util.resource.AssetLibrary;
import hellfirepvp.astralsorcery.client.util.resource.AssetLoader;
import hellfirepvp.astralsorcery.client.util.resource.BindableResource;
import hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry;
import hellfirepvp.astralsorcery.common.constellation.IConstellation;
import hellfirepvp.astralsorcery.common.data.research.ResearchManager;
import hellfirepvp.astralsorcery.common.lib.ItemsAS;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;

public final class AstralJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record Starlight(float amount) {}

    @Desugar
    public record Constellation(@Nullable IConstellation constellation) {}

    private static final SlotLayout STARLIGHT_LAYOUT = SlotLayout.simple(16, 1, 0);
    private static final SlotLayout CONSTELLATION_LAYOUT = SlotLayout.simple(58, 1, 0);

    @Override
    public void register(JeiResourceRegistry registry) {
        IIngredientRenderer<Starlight> starlightRenderer = JeiMagicWidgets.itemRenderer(
                () -> new ItemStack(ItemsAS.shiftingStar, 1),
                s -> Collections.singletonList("Starlight : " + (int) s.amount()));

        registry.register(JeiMagicWidgets.magicAdapter(
                "starlight",
                Starlight.class,
                STARLIGHT_LAYOUT,
                "starlight",
                s -> "Starlight",
                starlightRenderer,
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    float amount = (float) (cost.amount() / (double) MagicResourceType.of("starlight").scale);
                    return new Starlight(amount);
                }));

        registry.register(JeiMagicWidgets.magicAdapter(
                "constellation",
                Constellation.class,
                CONSTELLATION_LAYOUT,
                "constellation",
                c -> c.constellation() == null
                        ? "Constellation"
                        : c.constellation().getSimpleName(),
                new ConstellationRenderer(),
                req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    IConstellation resolved =
                            ConstellationRegistry.getConstellationByName("astralsorcery.constellation." + cost.variant);
                    if (resolved == null) {
                        for (IConstellation c : ConstellationRegistry.getAllConstellations()) {
                            if (c.getSimpleName().equalsIgnoreCase(cost.variant)
                                    || c.getUnlocalizedName().endsWith("." + cost.variant)) {
                                resolved = c;
                                break;
                            }
                        }
                    }
                    return new Constellation(resolved);
                }));
    }

    private static final class ConstellationRenderer implements IIngredientRenderer<Constellation> {
        private static BindableResource texBlack;
        private final Random rand = new Random();

        @Override
        public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Constellation ingredient) {
            if (ingredient == null) {
                return;
            }
            if (texBlack == null) {
                texBlack = AssetLibrary.loadTexture(AssetLoader.TextureLocation.MISC, "black");
            }

            GlStateManager.pushMatrix();
            texBlack.bind();
            drawRect(xPosition, yPosition, 58, 58);

            RenderAstralSkybox.TEX_STAR_1.bind();
            rand.setSeed(0x889582997FF29A92L);
            for (int i = 0; i < 16; i++) {
                int x = rand.nextInt(54);
                int y = rand.nextInt(54);
                GlStateManager.pushMatrix();
                float brightness = 0.3F
                        + RenderConstellation.stdFlicker(
                                        ClientScheduler.getClientTick(),
                                        minecraft.getRenderPartialTicks(),
                                        10 + rand.nextInt(20))
                                * 0.6F;
                GlStateManager.color(brightness, brightness, brightness, brightness);
                drawRect(xPosition + x, yPosition + y, 5, 5);
                GlStateManager.color(1, 1, 1, 1);
                GlStateManager.popMatrix();
            }

            IConstellation constellation = ingredient.constellation();
            if (constellation != null && canSeeConstellation(constellation)) {
                rand.setSeed(0x61FF25A5B7C24109L);
                RenderConstellation.renderConstellationIntoGUI(
                        constellation,
                        xPosition,
                        yPosition,
                        0,
                        58,
                        58,
                        2,
                        new RenderConstellation.BrightnessFunction() {
                            @Override
                            public float getBrightness() {
                                return RenderConstellation.conCFlicker(
                                        Minecraft.getMinecraft().world.getTotalWorldTime(),
                                        minecraft.getRenderPartialTicks(),
                                        5 + rand.nextInt(5));
                            }
                        },
                        true,
                        false);
            }

            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft minecraft, Constellation ingredient, ITooltipFlag tooltipFlag) {
            if (ingredient.constellation() != null && canSeeConstellation(ingredient.constellation())) {
                return Collections.singletonList(
                        I18n.format(ingredient.constellation().getUnlocalizedName()));
            }
            return Collections.singletonList(I18n.format("error.modularmachinery.requirement.constellation.unknown"));
        }

        private static boolean canSeeConstellation(IConstellation constellation) {
            return ResearchManager.clientProgress.hasConstellationDiscovered(constellation);
        }

        private static void drawRect(int offsetX, int offsetY, int width, int height) {
            Tessellator tes = Tessellator.getInstance();
            BufferBuilder vb = tes.getBuffer();
            vb.begin(7, DefaultVertexFormats.POSITION_TEX);
            vb.pos(offsetX, offsetY + height, 0).tex(0, 1).endVertex();
            vb.pos(offsetX + width, offsetY + height, 0).tex(1, 1).endVertex();
            vb.pos(offsetX + width, offsetY, 0).tex(1, 0).endVertex();
            vb.pos(offsetX, offsetY, 0).tex(0, 0).endVertex();
            tes.draw();
        }
    }
}
