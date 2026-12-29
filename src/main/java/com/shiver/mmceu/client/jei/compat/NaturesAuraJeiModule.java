package com.shiver.mmceu.client.jei.compat;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.client.jei.JeiResourceRegistry;
import com.shiver.mmceu.client.jei.RecipeJeiEntry;
import com.shiver.mmceu.client.jei.SlotLayout;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import de.ellpeck.naturesaura.api.NaturesAuraAPI;
import de.ellpeck.naturesaura.api.aura.type.IAuraType;
import de.ellpeck.naturesaura.items.ModItems;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public final class NaturesAuraJeiModule implements JeiResourceRegistry.Module {
    @Desugar
    public record Aura(int amount, IAuraType type) {}

    private static final SlotLayout AURA_LAYOUT = SlotLayout.simple(16, 1, 0);

    @Override
    public void register(JeiResourceRegistry registry) {
        registry.register(JeiMagicWidgets.magicAdapter(
                "aura", Aura.class, AURA_LAYOUT, "aura", a -> a.type().getName().getPath(), new AuraRenderer(), req -> {
                    MagicResourceType.Cost cost = (MagicResourceType.Cost) req.stack;
                    IAuraType type = NaturesAuraAPI.TYPE_OVERWORLD;
                    for (IAuraType candidate : NaturesAuraAPI.AURA_TYPES.values()) {
                        if (candidate.getName().getPath().equalsIgnoreCase(cost.variant)
                                || candidate.getName().toString().equalsIgnoreCase(cost.variant)) {
                            type = candidate;
                            break;
                        }
                    }
                    return new Aura(RecipeJeiEntry.clampInt(cost.amount()), type);
                }));
    }

    private static final class AuraRenderer implements IIngredientRenderer<Aura> {
        private final Map<ResourceLocation, ItemStack> bottleCache = new HashMap<>();

        @Override
        public void render(Minecraft minecraft, int xPosition, int yPosition, @Nullable Aura ingredient) {
            if (ingredient == null || ingredient.type() == null) {
                return;
            }
            ItemStack bottle = bottleCache.computeIfAbsent(ingredient.type().getName(), id -> {
                NBTTagCompound nbt = new NBTTagCompound();
                nbt.setString("stored_type", id.toString());
                ItemStack stack = new ItemStack(ModItems.AURA_BOTTLE, 1);
                stack.setTagCompound(nbt);
                return stack;
            });
            minecraft.getRenderItem().renderItemIntoGUI(bottle, xPosition, yPosition);
            GlStateManager.pushMatrix();
            GlStateManager.translate(0D, 0D, 101D);
            JeiMagicWidgets.drawCornerAmount(
                    getFontRenderer(minecraft, ingredient), String.valueOf(ingredient.amount()), xPosition, yPosition);
            GlStateManager.popMatrix();
        }

        @Override
        public List<String> getTooltip(Minecraft minecraft, Aura ingredient, ITooltipFlag tooltipFlag) {
            return Collections.singletonList(
                    JeiMagicWidgets.capitalize(ingredient.type().getName().getPath()) + " Aura");
        }
    }
}
