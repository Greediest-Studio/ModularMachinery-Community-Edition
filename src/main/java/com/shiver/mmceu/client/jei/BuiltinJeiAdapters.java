package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.plugins.vanilla.ingredients.fluid.FluidStackRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

public final class BuiltinJeiAdapters {
    private BuiltinJeiAdapters() {}

    public static final SlotLayout ITEM_LAYOUT = new SlotLayout(
            18, 18, 1, 1, 0, 0, 10, BuiltinJeiAdapters::itemColumns, () -> RecipeLayoutHelper.PART_INVENTORY_CELL);

    public static final SlotLayout TANK_LAYOUT = new SlotLayout(
            18,
            18,
            0,
            0,
            0,
            0,
            100,
            BuiltinJeiAdapters::tankColumns,
            () -> RecipeLayoutHelper.PART_TANK_SHELL_BACKGROUND);

    public static final SlotLayout ENERGY_LAYOUT =
            new SlotLayout(18, 63, 0, 0, 0, 0, 1000, count -> 1, () -> RecipeLayoutHelper.PART_ENERGY_BACKGROUND);

    public static final JeiResourceAdapter<ItemStack> ITEM = new JeiResourceAdapter<ItemStack>() {
        @Override
        public ResourceLocation resourceId() {
            return BuiltinResources.ITEM.id();
        }

        @Override
        public Class<ItemStack> ingredientClass() {
            return ItemStack.class;
        }

        @Override
        public SlotLayout layout() {
            return ITEM_LAYOUT;
        }

        @Nullable
        @Override
        public RecipeJeiEntry<ItemStack> createEntry(RecipeRequirement<?, ?, ?> req) {
            return req.stack instanceof ItemRequirementStack item ? new ItemEntry(req, this, item) : null;
        }

        @Override
        public IIngredientRenderer<ItemStack> rendererFor(@Nullable RecipeJeiEntry<ItemStack> entry) {
            if (entry != null && !entry.itemOverlays().isEmpty()) {
                return new IngredientItemStackRenderer(entry.itemOverlays());
            }
            return IngredientItemStackRenderer.DEFAULT_INSTANCE;
        }
    };

    public static final JeiResourceAdapter<FluidStack> FLUID = new JeiResourceAdapter<FluidStack>() {
        @Override
        public ResourceLocation resourceId() {
            return BuiltinResources.FLUID.id();
        }

        @Override
        public Class<FluidStack> ingredientClass() {
            return FluidStack.class;
        }

        @Override
        public SlotLayout layout() {
            return TANK_LAYOUT;
        }

        @Nullable
        @Override
        public RecipeJeiEntry<FluidStack> createEntry(RecipeRequirement<?, ?, ?> req) {
            if (!(req.stack instanceof FluidRequirementStack fluid)) {
                return null;
            }
            FluidStack fs = new FluidStack(fluid.fluid(), RecipeJeiEntry.clampCount(fluid.amount()), fluid.tag());
            List<FluidStack> list = Collections.singletonList(fs);
            return new RecipeJeiEntry<FluidStack>(req, this) {
                @Override
                public List<FluidStack> getJEIIORequirements() {
                    return list;
                }

                @Override
                public void onJEIHoverTooltip(
                        int slotIndex, boolean input, FluidStack ingredient, List<String> tooltip) {
                    RecipeJeiEntry.addPerTickOrChanceTooltip(requirement, input, ingredient.amount, tooltip);
                }
            };
        }

        @Override
        public IIngredientRenderer<FluidStack> rendererFor(@Nullable RecipeJeiEntry<FluidStack> entry) {
            return new FluidStackRenderer(
                    1, false, TANK_LAYOUT.width(), TANK_LAYOUT.height(), RecipeLayoutHelper.PART_TANK_SHELL);
        }
    };

    public static final JeiResourceAdapter<Void> ENERGY = new JeiResourceAdapter<Void>() {
        @Override
        public ResourceLocation resourceId() {
            return BuiltinResources.ENERGY.id();
        }

        @Nullable
        @Override
        public Class<Void> ingredientClass() {
            return null;
        }

        @Override
        public SlotLayout layout() {
            return ENERGY_LAYOUT;
        }

        @Nullable
        @Override
        public RecipeJeiEntry<Void> createEntry(RecipeRequirement<?, ?, ?> req) {
            return req.stack instanceof EnergyRequirementStack ? RecipeJeiEntry.marker(req, this) : null;
        }

        @Override
        public void drawDynamic(Minecraft mc, SlotLayout.Placed slot, CompiledRecipe recipe, HatchRole role) {
            if (RecipeRequirementTips.hasAnyEnergy(recipe, role == HatchRole.INPUT)
                    && RecipeLayoutHelper.PART_ENERGY_FOREGROUND != null) {
                RecipeLayoutHelper.PART_ENERGY_FOREGROUND.draw(mc, slot.x(), slot.y());
            }
        }
    };

    static void register(JeiResourceRegistry registry) {
        registry.register(ITEM);
        registry.register(FLUID);
        registry.register(ENERGY);
    }

    public static int tankColumns(int partAmount) {
        return Math.max((int) Math.ceil((double) partAmount / 4), 1);
    }

    public static int itemColumns(int partAmount) {
        if (partAmount <= 3) {
            return 1;
        }
        if (partAmount == 4) {
            return 2;
        }
        if (partAmount <= 9) {
            return 3;
        }
        if (partAmount == 12) {
            return 4;
        }
        int sqrt = (int) Math.round(Math.sqrt(partAmount));
        if (partAmount % sqrt == 0) {
            return sqrt;
        }
        int range = sqrt <= 3 ? sqrt : sqrt / 2;
        for (int i = 1; i < range; i++) {
            if (partAmount % (sqrt + i) == 0) {
                return sqrt + i;
            }
            if (partAmount % (sqrt - i) == 0) {
                return sqrt - i;
            }
        }
        return sqrt;
    }

    private static final class ItemEntry extends RecipeJeiEntry<ItemStack> {
        private final ItemRequirementStack stack;
        private final List<IngredientItemStack> cachedOverlays;
        private final List<ItemStack> cachedStacks;

        ItemEntry(RecipeRequirement<?, ?, ?> req, JeiResourceAdapter<ItemStack> adapter, ItemRequirementStack stack) {
            super(req, adapter);
            this.stack = stack;
            this.cachedOverlays = buildItemOverlays(req, stack);
            List<ItemStack> raw = new ArrayList<>(cachedOverlays.size());
            for (IngredientItemStack entry : cachedOverlays) {
                raw.add(entry.stack());
            }
            this.cachedStacks = Collections.unmodifiableList(raw);
        }

        private static List<IngredientItemStack> buildItemOverlays(
                RecipeRequirement<?, ?, ?> req, ItemRequirementStack stack) {
            if (stack.isFuel()) {
                List<ItemStack> fuels = JeiNumberFormat.getFuelItems();
                List<IngredientItemStack> out = new ArrayList<>(fuels.size());
                for (ItemStack fuel : fuels) {
                    ItemStack copy = fuel.copy();
                    out.add(new IngredientItemStack(copy, copy.getCount(), copy.getCount(), 1.0F));
                }
                return Collections.unmodifiableList(out);
            }

            if (stack.spec != null && stack.spec.ingredientArray) {
                List<IngredientItemStack> out = new ArrayList<>();
                for (ItemRequirementStack member : stack.alternatives()) {
                    appendSingleRequirement(out, member, member.spec != null ? member.spec.chance : 1.0F);
                }
                return Collections.unmodifiableList(out);
            }

            if (!stack.alternatives().isEmpty()) {
                List<IngredientItemStack> out = new ArrayList<>();
                for (ItemRequirementStack member : stack.alternatives()) {
                    appendSingleRequirement(out, member, req.chance);
                }
                return Collections.unmodifiableList(out);
            }

            List<IngredientItemStack> out = new ArrayList<>();
            appendSingleRequirement(out, stack, req.chance);
            return Collections.unmodifiableList(out);
        }

        private static void appendSingleRequirement(
                List<IngredientItemStack> out, ItemRequirementStack itemReq, float chance) {
            int min = RecipeJeiEntry.clampInt(itemReq.minAmount());
            int max = RecipeJeiEntry.clampInt(itemReq.maxAmount());
            int count = min != max ? RecipeJeiEntry.clampCount(max) : RecipeJeiEntry.clampCount(itemReq.amount());
            NBTTagCompound preview = itemReq.spec == null ? null : itemReq.spec.previewTag();
            NBTTagCompound tag = preview != null ? preview : itemReq.tag();

            if (itemReq.item() != null) {
                int meta = itemReq.meta() == OreDictionary.WILDCARD_VALUE ? 0 : itemReq.meta();
                ItemStack s = new ItemStack(itemReq.item(), count, meta);
                if (tag != null) {
                    s.setTagCompound(tag.copy());
                }
                out.add(new IngredientItemStack(s, min, max, chance));
            } else if (itemReq.oreName() != null) {
                NonNullList<ItemStack> ores = OreDictionary.getOres(itemReq.oreName());
                NonNullList<ItemStack> expanded = NonNullList.create();
                for (ItemStack ore : ores) {
                    if (ore.getItemDamage() == OreDictionary.WILDCARD_VALUE
                            && !ore.isItemStackDamageable()
                            && ore.getItem().getCreativeTab() != null) {
                        ore.getItem().getSubItems(ore.getItem().getCreativeTab(), expanded);
                    } else {
                        expanded.add(ore);
                    }
                }
                for (ItemStack ore : expanded) {
                    ItemStack copy = ore.copy();
                    copy.setCount(count);
                    if (tag != null) {
                        copy.setTagCompound(tag.copy());
                    }
                    out.add(new IngredientItemStack(copy, min, max, chance));
                }
            }
        }

        @Override
        public List<IngredientItemStack> itemOverlays() {
            return cachedOverlays;
        }

        @Override
        public List<ItemStack> getJEIIORequirements() {
            return cachedStacks;
        }

        @Override
        public void onJEIHoverTooltip(int slotIndex, boolean input, ItemStack ingredient, List<String> tooltip) {
            ItemSpec spec = stack.spec;
            boolean isArray = spec != null && spec.ingredientArray;
            boolean isCatalyst = spec != null && spec.catalystSpec != null;

            if (isArray) {
                appendIngredientArrayTooltip(input, tooltip);
            } else {
                if (stack.isFuel()) {
                    addFuelTooltip(ingredient, tooltip);
                }
                addChanceTooltip(input, tooltip, requirement.chance);
                if (stack.minAmount() != stack.maxAmount()) {
                    String key = input
                            ? "tooltip.machinery.min_max_amount.input"
                            : "tooltip.machinery.min_max_amount.output";
                    tooltip.add(JeiNumberFormat.translate(key, stack.minAmount(), stack.maxAmount()));
                }
            }

            if (isCatalyst) {
                tooltip.add(JeiNumberFormat.translate("tooltip.machinery.catalyst"));
                List<String> catTips = spec.catalystSpec.tooltips;
                if (!catTips.isEmpty()) {
                    tooltip.add(JeiNumberFormat.translate("tooltip.machinery.catalyst.effect"));
                    for (String tip : catTips) {
                        tooltip.add(JeiNumberFormat.formatIfTranslated(tip));
                    }
                }
            }
        }

        private void appendIngredientArrayTooltip(boolean input, List<String> tooltip) {
            tooltip.add("");
            if (requirement.io == HatchRole.INPUT) {
                tooltip.add(JeiNumberFormat.translate("tooltip.machinery.ingredient_array_input"));
            } else {
                tooltip.add(JeiNumberFormat.translate("tooltip.machinery.ingredient_array_output", "")
                        .trim());
            }

            float totalChance = 1F;
            if (requirement.io == HatchRole.OUTPUT) {
                totalChance = 0F;
                for (ItemRequirementStack member : stack.alternatives()) {
                    totalChance += member.spec != null ? member.spec.chance : 1F;
                }
            }

            StringBuilder tooltipBuilder = new StringBuilder();
            for (ItemRequirementStack member : stack.alternatives()) {
                if (member.oreName() != null) {
                    tooltipBuilder.append(member.oreName());
                } else if (member.item() != null) {
                    int meta = member.meta() == OreDictionary.WILDCARD_VALUE ? 0 : member.meta();
                    ItemStack display = new ItemStack(member.item(), 1, meta);
                    NBTTagCompound preview = member.spec != null && member.spec.previewTag() != null
                            ? member.spec.previewTag()
                            : member.tag();
                    if (preview != null) {
                        display.setTagCompound(preview.copy());
                    }
                    tooltipBuilder.append(display.getDisplayName());
                }

                if (member.minAmount() != member.maxAmount()) {
                    tooltipBuilder
                            .append(" * ")
                            .append(String.format("%d ~ %d", member.minAmount(), member.maxAmount()));
                } else {
                    tooltipBuilder.append(" * ").append(member.amount());
                }

                if (input) {
                    tooltip.add(tooltipBuilder.toString());
                    tooltipBuilder.setLength(0);
                    continue;
                }

                float memberChance = member.spec != null ? member.spec.chance : 1F;
                float chance = totalChance == 0F ? 0F : memberChance / totalChance;
                if (chance < 1F && chance >= 0F) {
                    tooltipBuilder.append(" (");
                    if (chance == 0F) {
                        tooltipBuilder.append(JeiNumberFormat.translate("tooltip.machinery.chance.out.never"));
                    } else {
                        String chanceStr =
                                chance < 0.0001F ? "< 0.01%" : JeiNumberFormat.formatFloat(chance * 100F, 2) + "%";
                        tooltipBuilder.append(JeiNumberFormat.translate(
                                "tooltip.machinery.ingredient_array_output.weight", chanceStr));
                    }
                    tooltipBuilder.append(")");
                }

                tooltip.add(tooltipBuilder.toString());
                tooltipBuilder.setLength(0);
            }

            if (input) {
                addChanceTooltip(true, tooltip, requirement.chance);
            }
        }
    }
}
