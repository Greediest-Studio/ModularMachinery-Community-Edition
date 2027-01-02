package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.gui.me.GuiMEGasBus;
import com.shiver.mmceu.client.jei.BuiltinJeiAdapters;
import com.shiver.mmceu.client.jei.EnvironmentJeiAdapters;
import com.shiver.mmceu.client.jei.FlowJeiPlugin;
import com.shiver.mmceu.client.jei.JeiResourceAdapter;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.RecipeLayoutHelper;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.mekanism.LaserResourceType;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasItem;
import mekanism.client.jei.gas.GasStackRenderer;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class MekanismJeiModule implements JeiResourceRegistry.Module {
    public static final ResourceLocation GAS_ID = new ResourceLocation(MMCEUConstants.MODID, "gas");

    public static final JeiResourceAdapter<GasStack> GAS_ADAPTER = new JeiResourceAdapter<GasStack>() {
        @Override
        public ResourceLocation resourceId() {
            return GAS_ID;
        }

        @Override
        public Class<GasStack> ingredientClass() {
            return GasStack.class;
        }

        @Override
        public SlotLayout layout() {
            return BuiltinJeiAdapters.TANK_LAYOUT;
        }

        @Nullable
        @Override
        public RecipeJeiEntry<GasStack> createEntry(RecipeRequirement<?, ?, ?> req) {
            if (!(req.stack instanceof GasRequirementStack gas)) {
                return null;
            }
            GasStack gasStack = new GasStack(gas.gas(), RecipeJeiEntry.clampCount(gas.amount()));
            List<GasStack> list = Collections.singletonList(gasStack);
            return new RecipeJeiEntry<GasStack>(req, this) {
                @Override
                public List<GasStack> getJEIIORequirements() {
                    return list;
                }

                @Override
                public void onJEIHoverTooltip(int slotIndex, boolean input, GasStack ingredient, List<String> tooltip) {
                    RecipeJeiEntry.addPerTickOrChanceTooltip(requirement, input, ingredient.amount, tooltip);
                }
            };
        }

        @Override
        public IIngredientRenderer<GasStack> rendererFor(@Nullable RecipeJeiEntry<GasStack> entry) {
            return new GasStackRenderer(
                    1,
                    false,
                    BuiltinJeiAdapters.TANK_LAYOUT.width(),
                    BuiltinJeiAdapters.TANK_LAYOUT.height(),
                    RecipeLayoutHelper.PART_GAS_TANK_SHELL);
        }
    };

    @Desugar
    public record LaserIngredient(double power) {}

    private static final ResourceLocation TEX_LASER =
            new ResourceLocation(MMCEUConstants.MODID, "textures/gui/jei/jei_laser.png");
    private static final SlotLayout LASER_LAYOUT = SlotLayout.simple(16, 8, 0);

    @Override
    public void register(JeiResourceRegistry registry) {
        registry.register(GAS_ADAPTER);
        IIngredientRenderer<LaserIngredient> laserRenderer = JeiMagicWidgets.textureRenderer(
                () -> TEX_LASER,
                ing -> Collections.singletonList(EnvironmentJeiAdapters.formatPair(
                        I18n.format("jei.tooltip.mmceu.laser"),
                        BigDecimal.valueOf(ing.power()).stripTrailingZeros().toPlainString())));
        registry.register(new JeiResourceAdapter<LaserIngredient>() {
            @Override
            public ResourceLocation resourceId() {
                return LaserResourceType.INSTANCE.id();
            }

            @Override
            public Class<LaserIngredient> ingredientClass() {
                return LaserIngredient.class;
            }

            @Override
            public SlotLayout layout() {
                return LASER_LAYOUT;
            }

            @Nullable
            @Override
            public RecipeJeiEntry<LaserIngredient> createEntry(RecipeRequirement<?, ?, ?> req) {
                if (!(req.stack instanceof LaserResourceType.Cost cost)) {
                    return null;
                }
                return RecipeJeiEntry.simple(req, this, Collections.singletonList(new LaserIngredient(cost.power)));
            }

            @Override
            @SuppressWarnings("deprecation")
            public void registerIngredient(IModIngredientRegistration reg) {
                reg.register(
                        LaserIngredient.class,
                        Collections.emptyList(),
                        JeiMagicWidgets.simpleHelper("laser", l -> "Laser"),
                        laserRenderer);
            }

            @Override
            public IIngredientRenderer<LaserIngredient> rendererFor(@Nullable RecipeJeiEntry<LaserIngredient> entry) {
                return laserRenderer;
            }
        });
    }

    @Override
    public void registerModPlugin(IModRegistry registry) {
        registry.addAdvancedGuiHandlers(FlowJeiPlugin.extraArea(
                GuiMEGasBus.class, g -> FlowJeiPlugin.outputArea(g.getGuiLeft(), g.getGuiTop(), g.isOutput())));
        registry.addGhostIngredientHandler(
                GuiMEGasBus.class,
                FlowJeiPlugin.gridGhostHandler(
                        9, 9, 8, 35, MekanismJeiModule::resolveGasGhost, GuiMEGasBus::dropGhostGas));
    }

    @Nullable
    private static Gas resolveGasGhost(GuiMEGasBus gui, Object ingredient) {
        if (gui.isOutput()) {
            return null;
        }
        if (ingredient instanceof GasStack gs) {
            return gs.getGas();
        }
        if (ingredient instanceof ItemStack is && is.getItem() instanceof IGasItem gi) {
            GasStack gs = gi.getGas(is);
            return gs != null ? gs.getGas() : null;
        }
        return null;
    }
}
