package com.shiver.mmceu.compat.ae2;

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
import com.shiver.mmceu.hatch.*;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.items.IItemHandler;
import java.util.*;

/** AE node and terminal inventory. The hatch behavior owns processing buffers and blocking semantics. */
public final class PatternProviderTile extends TileHatchTickable implements PatternInterfaceHost,
        IGridProxyable, IAEAppEngInventory {
    private final AppEngInternalInventory patterns = new AppEngInternalInventory(this, PatternSlotTable.DEFAULT_SLOTS, 1);
    private final AENetworkProxy proxy = new AENetworkProxy(this, "proxy", ItemStack.EMPTY, true);
    private final DualityInterface duality = new DualityInterface(proxy, this);
    public PatternProviderTile() { proxy.setFlags(GridFlags.REQUIRE_CHANNEL); }
    public PatternProviderTile(HatchSpec spec) { super(spec); proxy.setFlags(GridFlags.REQUIRE_CHANNEL); }
    @Override public TileHatch hatch() { return this; }
    @Override public AppEngInternalInventory patternInventory() { return patterns; }
    @Override public DualityInterface getInterfaceDuality() { return duality; }
    @Override public TileHatch getTileEntity() { return this; }
    @Override public TileHatch getTile() { return this; }
    @Override public EnumSet<net.minecraft.util.EnumFacing> getTargets() { return EnumSet.allOf(net.minecraft.util.EnumFacing.class); }
    @Override public AENetworkProxy getProxy() { return proxy; }
    @Override public DimensionalCoord getLocation() { return new DimensionalCoord(this); }
    @Override public void gridChanged() {
        if (world == null || world.isRemote || duality == null) return;
        duality.gridChanged();
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link == null) return;
        try {
            var storage = appeng.api.AEApi.instance().storage();
            link.connect(new AE2GridBridge(proxy.getNode(), this),
                    new AE2MonitorEndpoint(proxy.getEnergy(), new appeng.me.helpers.MachineSource(this),
                            proxy.getStorage().getInventory(storage.getStorageChannel(appeng.api.storage.channels.IItemStorageChannel.class)),
                            proxy.getStorage().getInventory(storage.getStorageChannel(appeng.api.storage.channels.IFluidStorageChannel.class))));
        } catch (appeng.me.GridAccessException offline) {
            link.disconnect();
        }
    }
    @appeng.api.networking.events.MENetworkEventSubscribe
    public void power(appeng.api.networking.events.MENetworkPowerStatusChange event) {
        behavior(MEGridNodeBehavior.class).onPowerChanged(proxy.isPowered());
    }
    @appeng.api.networking.events.MENetworkEventSubscribe
    public void channels(appeng.api.networking.events.MENetworkChannelsChanged event) {
        behavior(MEGridNodeBehavior.class).onChannelsChanged(proxy.getNode().meetsChannelRequirements());
    }
    @Override public IGridNode getGridNode(AEPartLocation side) { return proxy.getNode(); }
    @Override public IGridNode getActionableNode() { return proxy.getNode(); }
    @Override public AECableType getCableConnectionType(AEPartLocation side) { return AECableType.SMART; }
    @Override public void securityBreak() { world.destroyBlock(pos, true); }
    @Override public void saveChanges() { markDirty(); }
    @Override public void onLoad() {
        super.onLoad();
        if (!world.isRemote) { proxy.onReady(); gridChanged(); }
    }
    @Override public void onChunkUnload() { proxy.onChunkUnload(); super.onChunkUnload(); }
    @Override public void invalidate() { proxy.invalidate(); super.invalidate(); }
    @Override public int getInstalledUpgrades(Upgrades upgrade) { return duality.getInstalledUpgrades(upgrade); }
    @Override public IConfigManager getConfigManager() { return duality.getConfigManager(); }
    @Override public IItemHandler getInventoryByName(String name) { return duality.getInventoryByName(name); }
    @Override public boolean isBusy() { return provider().state().returning(); }
    @Override public void provideCrafting(ICraftingProviderHelper helper) { duality.provideCrafting(helper); }
    @Override public ImmutableSet<ICraftingLink> getRequestedJobs() { return duality.getRequestedJobs(); }
    @Override public IAEItemStack injectCraftedItems(ICraftingLink link, IAEItemStack stack, Actionable mode) {
        return duality.injectCraftedItems(link, stack, mode);
    }
    @Override public void jobStateChange(ICraftingLink link) { duality.jobStateChange(link); }
    @Override public void onChangeInventory(IItemHandler inv, int slot, InvOperation op, ItemStack removed, ItemStack added) {
        if (slot >= 0 && slot < patterns.getSlots()) updatePattern(slot);
        duality.onChangeInventory(inv, slot, op, removed, added);
        markDirty();
    }
    private void updatePattern(int slot) {
        ItemStack stack = patterns.getStackInSlot(slot);
        provider().table().setPattern(slot, stack.isEmpty() ? null : stack.serializeNBT().toString());
    }
    @Override public boolean pushPattern(ICraftingPatternDetails pattern, InventoryCrafting input) {
        String key = pattern.getPattern().serializeNBT().toString();
        for (int slot = 0; slot < patterns.getSlots(); slot++) {
            if (!key.equals(provider().table().pattern(slot))) continue;
            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < input.getSizeInventory(); i++)
                if (!input.getStackInSlot(i).isEmpty()) items.add(input.getStackInSlot(i).copy());
            return provider().pushPattern(slot, key, items, Collections.emptyList());
        }
        return false;
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        proxy.writeToNBT(tag);
        patterns.writeToNBT(tag, "TerminalPatterns");
        return tag;
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        proxy.readFromNBT(tag);
        patterns.readFromNBT(tag, "TerminalPatterns");
        for (int i = 0; i < patterns.getSlots(); i++) updatePattern(i);
    }
}
