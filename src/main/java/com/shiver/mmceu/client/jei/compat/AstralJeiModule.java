package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightTier;
import hellfirepvp.astralsorcery.client.ClientScheduler;
import hellfirepvp.astralsorcery.client.util.RenderConstellation;
import hellfirepvp.astralsorcery.client.util.resource.AssetLibrary;
import hellfirepvp.astralsorcery.client.util.resource.AssetLoader;
import hellfirepvp.astralsorcery.client.util.resource.BindableResource;
import hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry;
import hellfirepvp.astralsorcery.common.constellation.IConstellation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

public final class AstralJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record StarlightIngredient(int amount, @Nullable IConstellation constellation) {}

    private static final SlotLayout STARLIGHT_LAYOUT = SlotLayout.of(16, 16, 8, 8, 1, 80);

    @Override
    public void register(JeiResourceRegistry registry) {
        StarlightRenderer renderer = new StarlightRenderer();
        registry.register(new JeiResourceAdapter<StarlightIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return StarlightResourceType.INSTANCE.id();
            }

            @Override
            public Class<StarlightIngredient> ingredientClass() {
                return StarlightIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return STARLIGHT_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<StarlightIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof StarlightResourceType.Cost cost)) {
                    return null;
                }
                IConstellation resolved = resolveConstellation(cost.constellation);
                return RecipeJeiEntry.simple(
                        req, this, Collections.singletonList(new StarlightIngredient(cost.starlight, resolved)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        StarlightIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("starlight", s -> "Starlight"),
                        renderer);
            }

            @Override
            public IIngredientRenderer<StarlightIngredient> rendererFor(
                    @Nullable RecipeJeiEntry<StarlightIngredient> entry) {
                return renderer;
            }
        });
    }

    @Nullable
    private static IConstellation resolveConstellation(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        IConstellation resolved = ConstellationRegistry.getConstellationByName("astralsorcery.constellation." + name);
        if (resolved != null) {
            return resolved;
        }
        for (IConstellation c : ConstellationRegistry.getAllConstellations()) {
            if (c.getSimpleName().equalsIgnoreCase(name)
                    || c.getUnlocalizedName().endsWith("." + name)) {
                return c;
            }
        }
        return null;
    }

    private static final class StarlightRenderer implements IIngredientRenderer<StarlightIngredient> {
        private static BindableResource texStar;

        @Override
        public void render(Minecraft mc, int x, int y, @Nullable StarlightIngredient ingredient) {
            if (ingredient == null) {
                return;
            }
            if (texStar == null) {
                texStar = AssetLibrary.loadTexture(AssetLoader.TextureLocation.ENVIRONMENT, "star1");
            }
            GlStateManager.pushMatrix();
            GlStateManager.enableBlend();
            if (ingredient.constellation() != null) {
                RenderConstellation.renderConstellationIntoGUI(
                        ingredient.constellation(),
                        x - 15,
                        y - 12,
                        0,
                        46,
                        46,
                        1.5,
                        new RenderConstellation.BrightnessFunction() {
                            @Override
                            public float getBrightness() {
                                return 0.3F;
                            }
                        },
                        true,
                        false);
            }
            texStar.bind();
            float angle = (ClientScheduler.getClientTick() % 360) * 2.0F;
            GlStateManager.translate(x + 8, y + 8, 0);
            GlStateManager.rotate(angle, 0, 0, 1);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            drawCenteredQuad(8);
            GlStateManager.rotate(-angle * 1.5F, 0, 0, 1);
            drawCenteredQuad(6);
            GlStateManager.disableBlend();
            GlStateManager.popMatrix();
        }

        private static void drawCenteredQuad(int halfSize) {
            Tessellator tes = Tessellator.getInstance();
            BufferBuilder vb = tes.getBuffer();
            vb.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
            vb.pos(-halfSize, halfSize, 0).tex(0, 1).endVertex();
            vb.pos(halfSize, halfSize, 0).tex(1, 1).endVertex();
            vb.pos(halfSize, -halfSize, 0).tex(1, 0).endVertex();
            vb.pos(-halfSize, -halfSize, 0).tex(0, 0).endVertex();
            tes.draw();
        }

        @Override
        public List<String> getTooltip(Minecraft mc, StarlightIngredient ingredient, ITooltipFlag flag) {
            List<String> lines = new ArrayList<>();
            lines.add(I18n.format("tooltips.mmceu.starlight", ingredient.amount()));
            StarlightTier[] tiers = StarlightTier.values();
            StarlightTier shown = tiers[(int) ((ClientScheduler.getClientTick() / 30L) % tiers.length)];
            float ratio = (float) ingredient.amount() / (float) shown.maxStorage;
            String tierKey;
            if (ratio <= 0.1F) {
                tierKey = "lowest";
            } else if (ratio <= 0.25F) {
                tierKey = "low";
            } else if (ratio <= 0.5F) {
                tierKey = "avg";
            } else if (ratio <= 0.75F) {
                tierKey = "more";
            } else if (ratio <= 0.9F) {
                tierKey = "high";
            } else if (ratio <= 1.0F) {
                tierKey = "highest";
            } else {
                tierKey = "toomuch";
            }
            ResourceLocation hatchKey = new ResourceLocation(MMCEUConstants.MODID, shown.hatchId());
            String hatchName = Block.REGISTRY.containsKey(hatchKey)
                    ? new ItemStack(Block.REGISTRY.getObject(hatchKey)).getDisplayName()
                    : I18n.format("tile.mmceu." + shown.hatchId() + ".name");
            lines.add(I18n.format("jei.mmceu.starlight.amt.desc"));
            lines.add(hatchName + ": " + I18n.format("astralsorcery.journal.recipe.amt." + tierKey));
            if (ingredient.constellation() != null) {
                lines.add(I18n.format(
                        "tooltips.mmceu.starlight.constellation",
                        I18n.format(ingredient.constellation().getUnlocalizedName())));
            }
            return lines;
        }
    }
}
