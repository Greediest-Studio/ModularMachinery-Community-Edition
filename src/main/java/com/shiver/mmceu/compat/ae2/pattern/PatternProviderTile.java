package com.shiver.mmceu.compat.ae2.pattern;

import appeng.api.config.*;
import appeng.api.networking.*;
import appeng.api.networking.crafting.*;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.*;
import appeng.helpers.DualityInterface;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.util.inv.IAEAppEngInventory;
import appeng.util.inv.InvOperation;
import com.google.common.collect.ImmutableSet;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ae2.AE2GridBridge;
import com.shiver.mmceu.compat.ae2.AE2MonitorEndpoint;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.ae2.bus.AE2MekGasFakeBridge;
import com.shiver.mmceu.compat.ae2.bus.MekEngGasBridge;
import com.shiver.mmceu.hatch.*;
import java.util.*;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.items.IItemHandler;

public final class PatternProviderTile extends TileHatchStatic
        implements PatternInterfaceHost, IGridProxyable, IAEAppEngInventory {
    private final AppEngInternalInventory patterns =
            new AppEngInternalInventory(this, PatternSlotTable.DEFAULT_SLOTS, 1) {
                @Override
                public boolean isItemValid(int slot, ItemStack stack) {
                    return !stack.isEmpty()
                            && stack.getItem() instanceof appeng.api.implementations.ICraftingPatternItem;
                }

                @Override
                public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                    return isItemValid(slot, stack) ? super.insertItem(slot, stack, simulate) : stack;
                }
            };
    private final AENetworkProxy proxy = new AENetworkProxy(this, "proxy", ItemStack.EMPTY, true);
    private final DualityInterface duality = new DualityInterface(proxy, this);

    public PatternProviderTile() {
        proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
    }

    public PatternProviderTile(HatchSpec spec) {
        super(spec);
        proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
    }

    @Override
    public TileHatch hatch() {
        return this;
    }

    @Override
    public AppEngInternalInventory patternInventory() {
        return patterns;
    }

    @Override
    public net.minecraftforge.items.IItemHandlerModifiable guiItemHandler() {
        return patterns;
    }

    @Override
    public net.minecraftforge.items.IItemHandlerModifiable extraGuiItemHandler() {
        MEPatternProviderBehavior prov = provider();
        return prov == null ? null : prov.table().singleItems();
    }

    @Override
    public DualityInterface getInterfaceDuality() {
        return duality;
    }

    @Override
    public TileHatch getTileEntity() {
        return this;
    }

    @Override
    public TileHatch getTile() {
        return this;
    }

    @Override
    public EnumSet<net.minecraft.util.EnumFacing> getTargets() {
        return EnumSet.allOf(net.minecraft.util.EnumFacing.class);
    }

    @Override
    public AENetworkProxy getProxy() {
        return proxy;
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(this);
    }

    @Override
    public void gridChanged() {
        if (world == null || world.isRemote || duality == null) {
            return;
        }
        duality.gridChanged();
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link == null) {
            return;
        }
        try {
            var storage = appeng.api.AEApi.instance().storage();
            appeng.me.helpers.MachineSource source = new appeng.me.helpers.MachineSource(this);
            MENetworkTransferEndpoint endpoint = new AE2MonitorEndpoint(
                    proxy.getEnergy(),
                    source,
                    proxy.getStorage()
                            .getInventory(
                                    storage.getStorageChannel(appeng.api.storage.channels.IItemStorageChannel.class)),
                    proxy.getStorage()
                            .getInventory(
                                    storage.getStorageChannel(appeng.api.storage.channels.IFluidStorageChannel.class)));
            if (isOptionalModAvailable("mekeng", "com.mekeng.github.common.me.storage.IGasStorageChannel")) {
                endpoint = MekEngGasBridge.wrap(endpoint, proxy.getEnergy(), source, proxy.getStorage());
            }
            link.connect(new AE2GridBridge(proxy.getNode(), this), endpoint);
        } catch (appeng.me.GridAccessException offline) {
            link.disconnect();
        }
    }

    @appeng.api.networking.events.MENetworkEventSubscribe
    public void power(appeng.api.networking.events.MENetworkPowerStatusChange event) {
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link != null) {
            link.onPowerChanged(proxy.isPowered());
        }
    }

    @appeng.api.networking.events.MENetworkEventSubscribe
    public void channels(appeng.api.networking.events.MENetworkChannelsChanged event) {
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link != null && proxy.getNode() != null) {
            link.onChannelsChanged(proxy.getNode().meetsChannelRequirements());
        }
    }

    @Override
    public IGridNode getGridNode(AEPartLocation side) {
        return proxy.getNode();
    }

    @Override
    public IGridNode getActionableNode() {
        return proxy.getNode();
    }

    @Override
    public AECableType getCableConnectionType(AEPartLocation side) {
        return AECableType.SMART;
    }

    @Override
    public void securityBreak() {
        world.destroyBlock(pos, true);
    }

    @Override
    public void saveChanges() {
        markDirty();
    }

    @Override
    public void placedBy(net.minecraft.entity.EntityLivingBase placer) {
        super.placedBy(placer);
        if (placer instanceof net.minecraft.entity.player.EntityPlayer player) {
            proxy.setOwner(player);
        }
    }

    @Override
    public void dropContents(net.minecraft.world.World world, net.minecraft.util.math.BlockPos pos) {
        super.dropContents(world, pos);
        dropAll(
                patterns,
                provider(),
                stack -> net.minecraft.inventory.InventoryHelper.spawnItemStack(
                        world, pos.getX(), pos.getY(), pos.getZ(), stack));
    }

    public static void dropAll(
            @javax.annotation.Nullable net.minecraftforge.items.IItemHandlerModifiable patterns,
            @javax.annotation.Nullable MEPatternProviderBehavior prov,
            java.util.function.Consumer<ItemStack> dropper) {
        if (patterns != null) {
            for (int i = 0; i < patterns.getSlots(); i++) {
                ItemStack stack = patterns.getStackInSlot(i);
                if (!stack.isEmpty()) {
                    patterns.setStackInSlot(i, ItemStack.EMPTY);
                    dropper.accept(stack.copy());
                }
            }
        }
        if (prov != null) {
            PatternSlotTable table = prov.table();
            drainItemStorage(table.singleItems(), dropper);
            drainItemStorage(table.existingItems(), dropper);
            for (int i = 0; i < table.size(); i++) {
                PatternSlotTable.SlotBuffer slot = table.get(i);
                if (slot != null) {
                    drainItemStorage(slot.itemStorage(), dropper);
                }
            }
        }
    }

    private static void drainItemStorage(
            @javax.annotation.Nullable com.shiver.mmceu.hatch.storage.FlatItemStorage storage,
            java.util.function.Consumer<ItemStack> dropper) {
        if (storage == null) {
            return;
        }
        for (int i = 0; i < storage.getSlots(); i++) {
            ItemStack stack = storage.getSlotDirect(i);
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack copy = stack.copy();
            storage.setStackInSlot(i, ItemStack.EMPTY);
            int max = Math.max(1, copy.getMaxStackSize());
            int remaining = copy.getCount();
            while (remaining > 0) {
                int take = Math.min(remaining, max);
                dropper.accept(net.minecraftforge.items.ItemHandlerHelper.copyStackWithSize(copy, take));
                remaining -= take;
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!world.isRemote) {
            proxy.onReady();
            gridChanged();
        }
    }

    @Override
    public void onChunkUnload() {
        proxy.onChunkUnload();
        super.onChunkUnload();
    }

    @Override
    public void invalidate() {
        proxy.invalidate();
        super.invalidate();
    }

    @Override
    public int getInstalledUpgrades(Upgrades upgrade) {
        return duality.getInstalledUpgrades(upgrade);
    }

    @Override
    public IConfigManager getConfigManager() {
        return duality.getConfigManager();
    }

    @Override
    public IItemHandler getInventoryByName(String name) {
        return duality.getInventoryByName(name);
    }

    @Override
    public boolean isBusy() {
        return provider().state().returning();
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper helper) {
        duality.provideCrafting(helper);
    }

    @Override
    public ImmutableSet<ICraftingLink> getRequestedJobs() {
        return duality.getRequestedJobs();
    }

    @Override
    public IAEItemStack injectCraftedItems(ICraftingLink link, IAEItemStack stack, Actionable mode) {
        return duality.injectCraftedItems(link, stack, mode);
    }

    @Override
    public void jobStateChange(ICraftingLink link) {
        duality.jobStateChange(link);
    }

    @Override
    public void onChangeInventory(IItemHandler inv, int slot, InvOperation op, ItemStack removed, ItemStack added) {
        if (slot >= 0 && slot < patterns.getSlots()) {
            updatePattern(slot);
        }
        if (duality != null) {
            duality.onChangeInventory(inv, slot, op, removed, added);
        }
        markDirty();
    }

    private void updatePattern(int slot) {
        ItemStack stack = patterns.getStackInSlot(slot);
        provider()
                .table()
                .setPattern(slot, stack.isEmpty() ? null : stack.serializeNBT().toString());
    }

    private static boolean isOptionalModAvailable(String modId, String probeClass) {
        try {
            if (net.minecraftforge.fml.common.Loader.instance() != null) {
                return net.minecraftforge.fml.common.Loader.isModLoaded(modId);
            }
        } catch (Throwable ignored) {
        }
        try {
            Class.forName(probeClass, false, PatternProviderTile.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails pattern, InventoryCrafting input) {
        String key = pattern.getPattern().serializeNBT().toString();
        for (int slot = 0; slot < patterns.getSlots(); slot++) {
            if (!key.equals(provider().table().pattern(slot))) {
                continue;
            }
            List<ItemStack> raw = new ArrayList<>();
            for (int i = 0; i < input.getSizeInventory(); i++) {
                ItemStack s = input.getStackInSlot(i);
                if (!s.isEmpty()) {
                    raw.add(s);
                }
            }
            return unpackAndPush(
                    provider(),
                    slot,
                    key,
                    raw,
                    isOptionalModAvailable("ae2fc", "com.glodblock.github.common.item.fake.FakeFluids"),
                    isOptionalModAvailable("mekeng", "com.glodblock.github.integration.mek.FakeGases"));
        }
        return false;
    }

    static boolean unpackAndPush(
            MEPatternProviderBehavior behavior,
            int slot,
            String key,
            List<ItemStack> rawInputs,
            boolean ae2fcPresent,
            boolean mekEngPresent) {
        return unpackAndPush(
                behavior,
                slot,
                key,
                rawInputs,
                ae2fcPresent ? AE2FluidCraftingBridge::unpack : s -> null,
                mekEngPresent ? AE2MekGasFakeBridge::unpackGas : s -> null);
    }

    static boolean unpackAndPush(
            MEPatternProviderBehavior behavior,
            int slot,
            String key,
            List<ItemStack> rawInputs,
            java.util.function.Function<ItemStack, net.minecraftforge.fluids.FluidStack> fluidUnpacker,
            java.util.function.Function<ItemStack, Object> gasUnpacker) {
        List<ItemStack> items = new ArrayList<>();
        List<net.minecraftforge.fluids.FluidStack> fluids = new ArrayList<>();
        List<Object> gases = new ArrayList<>();
        for (ItemStack stack : rawInputs) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            net.minecraftforge.fluids.FluidStack fluid = fluidUnpacker.apply(stack);
            if (fluid != null) {
                fluids.add(fluid);
                continue;
            }
            Object gas = gasUnpacker.apply(stack);
            if (gas != null) {
                gases.add(gas);
                continue;
            }
            items.add(stack.copy());
        }
        return behavior.pushPattern(slot, key, items, fluids, gases);
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        proxy.writeToNBT(tag);
        patterns.writeToNBT(tag, "TerminalPatterns");
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        proxy.readFromNBT(tag);
        patterns.readFromNBT(tag, "TerminalPatterns");
        for (int i = 0; i < patterns.getSlots(); i++) {
            updatePattern(i);
        }
    }
}
