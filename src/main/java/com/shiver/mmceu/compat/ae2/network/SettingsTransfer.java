package com.shiver.mmceu.compat.ae2.network;

import com.shiver.mmceu.compat.ae2.bus.MEGasTransferBehavior;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.TileHatch;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.common.Loader;

public final class SettingsTransfer {
    private static final String PREFIX = "mmceu.settings.";

    private SettingsTransfer() {}

    public static final class SavedSettings {
        public final String settingsName;
        public final NBTTagCompound data;

        public SavedSettings(String settingsName, NBTTagCompound data) {
            this.settingsName = settingsName;
            this.data = data;
        }
    }

    public static boolean supports(TileHatch hatch) {
        if (hatch == null) {
            return false;
        }
        String path = pathOf(hatch);
        return "me_item_input".equals(path)
                || "me_item_output".equals(path)
                || "me_fluid_input".equals(path)
                || "me_fluid_output".equals(path)
                || "me_gas_input".equals(path)
                || "me_gas_output".equals(path);
    }

    public static String settingsNameFor(TileHatch hatch) {
        return PREFIX + pathOf(hatch);
    }

    @Nullable
    public static SavedSettings copySettings(TileHatch source) {
        if (!supports(source)) {
            return null;
        }
        String path = pathOf(source);
        NBTTagCompound data = new NBTTagCompound();
        data.setString("HatchType", path);
        data.setTag("Filters", source.filterData());

        MEHatchTransferBehavior transfer = source.behavior(MEHatchTransferBehavior.class);
        if (transfer != null) {
            if ("me_item_output".equals(path)) {
                data.setInteger("OutputMaxStackSize", transfer.outputMaxStackSize());
            }
            if (transfer.fluidFilters() != null) {
                NBTTagCompound fluidTag = new NBTTagCompound();
                com.shiver.mmceu.hatch.behavior.StorageBehaviors.FLUIDS.write(transfer.fluidFilters(), fluidTag);
                data.setTag("FluidFilters", fluidTag);
            }
        }
        if (path.contains("gas") && isMekanismAvailable()) {
            MekGasSettings.write(source, data);
        }
        return new SavedSettings(PREFIX + path, data);
    }

    public static boolean pasteSettings(
            TileHatch target, @Nullable String settingsName, @Nullable NBTTagCompound data) {
        if (!supports(target) || settingsName == null || data == null) {
            return false;
        }
        String path = pathOf(target);
        String expected = PREFIX + path;
        if (!expected.equals(settingsName)) {
            return false;
        }
        if (data.hasKey("HatchType") && !path.equals(data.getString("HatchType"))) {
            return false;
        }

        NBTTagCompound filters = data.getCompoundTag("Filters");
        int count = target.spec().guiSchema().filterCount();
        for (int i = 0; i < count; i++) {
            String key = Integer.toString(i);
            if (filters.hasKey(key)) {
                NBTTagCompound entry = filters.getCompoundTag(key);
                ItemStack template = new ItemStack(entry);
                int amount = entry.getInteger("Target");
                target.setFilter(i, template, amount);
            } else {
                target.setFilter(i, ItemStack.EMPTY, 0);
            }
        }

        MEHatchTransferBehavior transfer = target.behavior(MEHatchTransferBehavior.class);
        if (transfer != null) {
            if ("me_item_output".equals(path) && data.hasKey("OutputMaxStackSize")) {
                transfer.setOutputMaxStackSize(Math.max(1, data.getInteger("OutputMaxStackSize")));
            }
            if (transfer.fluidFilters() != null && data.hasKey("FluidFilters")) {
                com.shiver.mmceu.hatch.storage.FlatFluidStorage tmp =
                        new com.shiver.mmceu.hatch.storage.FlatFluidStorage(
                                transfer.fluidFilters().getTankCount(), Integer.MAX_VALUE, false);
                com.shiver.mmceu.hatch.behavior.StorageBehaviors.FLUIDS.read(tmp, data.getCompoundTag("FluidFilters"));
                for (int i = 0; i < tmp.getTankCount(); i++) {
                    net.minecraftforge.fluids.FluidStack filter = tmp.getTankDirect(i);
                    if (filter == null) {
                        target.setFilter(i, ItemStack.EMPTY, 0);
                    } else {
                        target.updateFilterTarget(i, filter.amount);
                    }
                    transfer.setFluidFilter(i, filter);
                }
            }
        }
        if (path.contains("gas") && isMekanismAvailable()) {
            MekGasSettings.read(target, data);
        }
        target.markDirty();
        return true;
    }

    private static String pathOf(TileHatch hatch) {
        return NamespaceAliases.normalize(hatch.spec().id()).getPath().toLowerCase(Locale.ROOT);
    }

    private static boolean isMekanismAvailable() {
        try {
            return Loader.isModLoaded("mekanism");
        } catch (NullPointerException uninitialized) {
            return true;
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static final class MekGasSettings {
        static void write(TileHatch source, NBTTagCompound data) {
            MEGasTransferBehavior gas = source.behavior(MEGasTransferBehavior.class);
            if (gas != null) {
                NBTTagCompound gasTag = new NBTTagCompound();
                gas.writeToNbt(source, gasTag);
                data.setTag("GasData", gasTag);
            }
        }

        static void read(TileHatch target, NBTTagCompound data) {
            MEGasTransferBehavior gas = target.behavior(MEGasTransferBehavior.class);
            if (gas != null && data.hasKey("GasData")) {
                gas.readFromNbt(target, data.getCompoundTag("GasData"));
            }
        }
    }
}
