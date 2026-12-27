package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.NonNullList;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

public abstract class RecipeJeiEntry<T> {
    public final RecipeRequirement<?, ?, ?> requirement;
    private final Class<T> ingredientClass;

    protected RecipeJeiEntry(RecipeRequirement<?, ?, ?> requirement, Class<T> ingredientClass) {
        this.requirement = requirement;
        this.ingredientClass = ingredientClass;
    }

    public HatchRole io() {
        return requirement.io;
    }

    public Class<T> getJEIRequirementClass() {
        return ingredientClass;
    }

    public abstract List<T> getJEIIORequirements();

    public abstract RecipeLayoutPart<T> getLayoutPart(Point offset);

    public RecipeLayoutPart<T> getTemplateLayout() {
        return getLayoutPart(new Point(0, 0));
    }

    public List<IngredientItemStack> itemOverlays() {
        return Collections.emptyList();
    }

    public void onJEIHoverTooltip(int slotIndex, boolean input, T ingredient, List<String> tooltip) {}

    @Nullable
    public static RecipeJeiEntry<?> from(RecipeRequirement<?, ?, ?> req) {
        if (req.stack instanceof ItemRequirementStack item) {
            return new ItemEntry(req, item);
        }
        if (req.stack instanceof FluidRequirementStack fluid) {
            return new FluidEntry(req, fluid);
        }
        if (req.stack instanceof EnergyRequirementStack energy) {
            return new EnergyEntry(req, energy);
        }
        if ("gas".equals(req.type.id().getPath()) && JeiNumberFormat.isModLoaded("mekanism")) {
            return MekanismBridge.createGasEntry(req);
        }
        return MagicJeiSupport.createEntry(req);
    }

    static <T> RecipeJeiEntry<T> simple(
            RecipeRequirement<?, ?, ?> req,
            Class<T> clazz,
            List<T> items,
            Function<Point, RecipeLayoutPart<T>> layoutFactory) {
        return new RecipeJeiEntry<T>(req, clazz) {
            @Override
            public List<T> getJEIIORequirements() {
                return items;
            }

            @Override
            public RecipeLayoutPart<T> getLayoutPart(Point offset) {
                return layoutFactory.apply(offset);
            }
        };
    }

    public static void addFuelTooltip(final ItemStack ingredient, final List<String> tooltip) {
        int burn = TileEntityFurnace.getItemBurnTime(ingredient);
        if (burn > 0) {
            tooltip.add(TextFormatting.GRAY + JeiNumberFormat.translate("tooltip.machinery.fuel.item", burn));
        }
        tooltip.add(JeiNumberFormat.translate("tooltip.machinery.fuel"));
    }

    public static void addChanceTooltip(final boolean input, final List<String> tooltip, final float chance) {
        if (chance < 1F && chance >= 0F) {
            String keyNever = input ? "tooltip.machinery.chance.in.never" : "tooltip.machinery.chance.out.never";
            String keyChance = input ? "tooltip.machinery.chance.in" : "tooltip.machinery.chance.out";

            if (chance == 0F) {
                tooltip.add(JeiNumberFormat.translate(keyNever));
            } else {
                String chanceStr = chance < 0.0001F ? "< 0.01%" : JeiNumberFormat.formatFloat(chance * 100F, 2) + "%";
                tooltip.add(JeiNumberFormat.translate(keyChance, chanceStr));
            }
        }
    }

    private static int clampCount(long value) {
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, value));
    }

    private static int clampInt(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }

    static final class ItemEntry extends RecipeJeiEntry<ItemStack> {
        private final ItemRequirementStack stack;
        private final List<IngredientItemStack> cachedOverlays;
        private final List<ItemStack> cachedStacks;

        ItemEntry(RecipeRequirement<?, ?, ?> req, ItemRequirementStack stack) {
            super(req, ItemStack.class);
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
            int min = clampInt(itemReq.minAmount());
            int max = clampInt(itemReq.maxAmount());
            int count = min != max ? clampCount(max) : clampCount(itemReq.amount());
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
        public RecipeLayoutPart<ItemStack> getLayoutPart(Point offset) {
            return new RecipeLayoutPart.Item(offset);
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
                float chance = requirement.chance;
                if (chance < 1F && chance >= 0F) {
                    if (chance <= 0F) {
                        tooltip.add(JeiNumberFormat.translate("tooltip.machinery.chance.in.never"));
                    } else {
                        String chanceStr =
                                chance < 0.0001F ? "< 0.01%" : JeiNumberFormat.formatFloat(chance * 100F, 2) + "%";
                        tooltip.add(JeiNumberFormat.translate("tooltip.machinery.chance.in", chanceStr));
                    }
                }
            }
        }
    }

    static final class FluidEntry extends RecipeJeiEntry<FluidStack> {
        private final FluidRequirementStack stack;
        private final List<FluidStack> cached;

        FluidEntry(RecipeRequirement<?, ?, ?> req, FluidRequirementStack stack) {
            super(req, FluidStack.class);
            this.stack = stack;
            FluidStack fs = new FluidStack(stack.fluid(), clampCount(stack.amount()), stack.tag());
            this.cached = Collections.singletonList(fs);
        }

        @Override
        public List<FluidStack> getJEIIORequirements() {
            return cached;
        }

        @Override
        public RecipeLayoutPart<FluidStack> getLayoutPart(Point offset) {
            return new RecipeLayoutPart.FluidTank(offset);
        }

        @Override
        public void onJEIHoverTooltip(int slotIndex, boolean input, FluidStack ingredient, List<String> tooltip) {
            if (requirement.perTick) {
                if (requirement.io == HatchRole.INPUT) {
                    tooltip.add(JeiNumberFormat.translate("tooltip.fluid_pertick.in", ingredient.amount));
                } else {
                    tooltip.add(JeiNumberFormat.translate("tooltip.fluid_pertick.out", ingredient.amount));
                }
            } else {
                addChanceTooltip(input, tooltip, requirement.chance);
            }
        }
    }

    static final class EnergyEntry extends RecipeJeiEntry<Long> {
        private final EnergyRequirementStack stack;

        EnergyEntry(RecipeRequirement<?, ?, ?> req, EnergyRequirementStack stack) {
            super(req, Long.class);
            this.stack = stack;
        }

        @Override
        public List<Long> getJEIIORequirements() {
            return Collections.singletonList(stack.amount());
        }

        @Override
        public RecipeLayoutPart<Long> getLayoutPart(Point offset) {
            return new RecipeLayoutPart.Energy(offset);
        }
    }

    static final class MekanismBridge {
        @Nullable
        static RecipeJeiEntry<mekanism.api.gas.GasStack> createGasEntry(RecipeRequirement<?, ?, ?> req) {
            if (!(req.stack instanceof GasRequirementStack gas)) {
                return null;
            }
            mekanism.api.gas.GasStack gasStack = new mekanism.api.gas.GasStack(gas.gas(), clampCount(gas.amount()));
            List<mekanism.api.gas.GasStack> list = Collections.singletonList(gasStack);
            return new RecipeJeiEntry<mekanism.api.gas.GasStack>(req, mekanism.api.gas.GasStack.class) {
                @Override
                public List<mekanism.api.gas.GasStack> getJEIIORequirements() {
                    return list;
                }

                @Override
                public RecipeLayoutPart<mekanism.api.gas.GasStack> getLayoutPart(Point offset) {
                    return new RecipeLayoutPart.GasTank(offset);
                }

                @Override
                public void onJEIHoverTooltip(
                        int slotIndex, boolean input, mekanism.api.gas.GasStack ingredient, List<String> tooltip) {
                    if (requirement.perTick) {
                        if (requirement.io == HatchRole.INPUT) {
                            tooltip.add(JeiNumberFormat.translate("tooltip.fluid_pertick.in", ingredient.amount));
                        } else {
                            tooltip.add(JeiNumberFormat.translate("tooltip.fluid_pertick.out", ingredient.amount));
                        }
                    } else {
                        addChanceTooltip(input, tooltip, requirement.chance);
                    }
                }
            };
        }
    }
}
