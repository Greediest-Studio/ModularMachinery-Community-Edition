package com.shiver.mmceu.compat.ae2.bus;

import appeng.api.AEApi;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.security.IActionHost;
import appeng.api.storage.channels.IFluidStorageChannel;
import appeng.api.storage.channels.IItemStorageChannel;
import appeng.api.util.AECableType;
import appeng.api.util.AEPartLocation;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.me.helpers.MachineSource;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ae2.AE2GridBridge;
import com.shiver.mmceu.compat.ae2.AE2MonitorEndpoint;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.PendingItemDrops;
import java.util.EnumSet;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class MEHatchTile extends TileHatchTickable implements IGridProxyable, IActionHost {
    private MEGridNodeBehavior.Connection connection;
    private AECableType cable = AECableType.SMART;
    private final AENetworkProxy proxy = new AENetworkProxy(this, "proxy", ItemStack.EMPTY, true);

    public MEHatchTile() {}

    public MEHatchTile(HatchSpec spec) {
        super(spec);
        configureProxy();
    }

    private void configureProxy() {
        if (connection != null) {
            return;
        }
        var node = behavior(MEGridNodeBehavior.class);
        connection = node == null ? MEGridNodeBehavior.Connection.BUS : node.connection();
        if (!connection.requiresChannel) {
            proxy.setValidSides(EnumSet.allOf(EnumFacing.class));
            proxy.setIdlePowerUsage(0);
            cable = AECableType.COVERED;
        } else {
            proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
        }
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
    public IGridNode getGridNode(AEPartLocation side) {
        return proxy.getNode();
    }

    @Override
    public boolean canOpenPanel(net.minecraft.entity.player.EntityPlayer player) {
        return com.shiver.mmceu.compat.ae2.network.AE2MemoryCardHandler.canBuild(player, proxy.getNode());
    }

    @Override
    public IGridNode getActionableNode() {
        return proxy.getNode();
    }

    @Override
    public AECableType getCableConnectionType(AEPartLocation side) {
        return cable;
    }

    @Override
    public void securityBreak() {
        if (world != null) {
            world.destroyBlock(pos, true);
        }
    }

    @Override
    public void placedBy(EntityLivingBase placer) {
        super.placedBy(placer);
        if (placer instanceof EntityPlayer player) {
            proxy.setOwner(player);
        }
    }

    @Override
    public void gridChanged() {
        if (world == null || world.isRemote) {
            return;
        }
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link == null) {
            return;
        }
        try {
            MachineSource source = new MachineSource(this);
            MENetworkTransferEndpoint endpoint;
            if (connection.essentiaBridge) {
                if (!net.minecraftforge.fml.common.Loader.isModLoaded("thaumcraft")
                        || !net.minecraftforge.fml.common.Loader.isModLoaded("thaumicenergistics")) {
                    link.disconnect();
                    return;
                }
                endpoint = MEAspectSupport.createEndpoint(source, proxy.getStorage());
                if (endpoint == null) {
                    link.disconnect();
                    return;
                }
            } else {
                var storage = AEApi.instance().storage();
                endpoint = new AE2MonitorEndpoint(
                        proxy.getEnergy(),
                        source,
                        proxy.getStorage().getInventory(storage.getStorageChannel(IItemStorageChannel.class)),
                        proxy.getStorage().getInventory(storage.getStorageChannel(IFluidStorageChannel.class)),
                        connection.poweredInsert);
                if (connection.gasBridge && net.minecraftforge.fml.common.Loader.isModLoaded("mekeng")) {
                    endpoint = MekEngGasBridge.wrap(endpoint, proxy.getEnergy(), source, proxy.getStorage());
                }
            }
            link.connect(new AE2GridBridge(proxy.getNode(), null), endpoint);
        } catch (GridAccessException offline) {
            link.disconnect();
        }
    }

    @MENetworkEventSubscribe
    public void power(MENetworkPowerStatusChange event) {
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link != null) {
            link.onPowerChanged(proxy.isPowered());
        }
    }

    @MENetworkEventSubscribe
    public void channels(MENetworkChannelsChanged event) {
        MEGridNodeBehavior link = behavior(MEGridNodeBehavior.class);
        if (link != null && proxy.getNode() != null) {
            link.onChannelsChanged(proxy.getNode().meetsChannelRequirements());
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (world != null && !world.isRemote) {
            if (connection.displayBlock) {
                net.minecraft.block.Block block = getBlockType();
                if (block != null) {
                    proxy.setVisualRepresentation(new ItemStack(block));
                }
            }
            proxy.onReady();
            gridChanged();
        }
    }

    @Override
    public boolean hasDropNbtData() {
        if (!preservesNbtOnDrop()) {
            return false;
        }
        if (super.hasDropNbtData()) {
            return true;
        }
        FlatItemStorage items = findStorageHandler(FlatItemStorage.class);
        if (items != null) {
            for (int i = 0; i < items.getSlots(); i++) {
                if (!items.getSlotDirect(i).isEmpty()) {
                    return true;
                }
            }
        }
        MEHatchTransferBehavior transfer = behavior(MEHatchTransferBehavior.class);
        if (transfer != null) {
            if (transfer.outputMaxStackSize() != Integer.MAX_VALUE) {
                return true;
            }
            FlatItemStorage filters = transfer.itemFilters();
            if (filters != null) {
                for (int i = 0; i < filters.getSlots(); i++) {
                    if (!filters.getSlotDirect(i).isEmpty()) {
                        return true;
                    }
                }
            }
        }
        if (!filterData().isEmpty()) {
            return true;
        }
        GroupInputBehavior group = behavior(GroupInputBehavior.class);
        return group != null && (group.isolated() || group.groupId() != spec().defaultGroupId());
    }

    @Override
    public void writeDropNbt(NBTTagCompound tag) {
        super.writeDropNbt(tag);
        if (tag.hasKey(BlockHatch.DROP_NBT_KEY, 10)) {
            tag.getCompoundTag(BlockHatch.DROP_NBT_KEY).removeTag("proxy");
        }
    }

    @Override
    public void dropContents(World world, BlockPos pos) {
        if (world.isRemote || preservesNbtOnDrop()) {
            return;
        }
        MEGridNodeBehavior node = behavior(MEGridNodeBehavior.class);
        MEFlushable transfer = behavior(MEFlushable.class);
        if (node != null && node.online() && transfer != null) {
            transfer.flushResidualsToNetwork();
        }
        FlatItemStorage items = findStorageHandler(FlatItemStorage.class);
        if (items != null) {
            PendingItemDrops.drop(world, pos, items);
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
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        proxy.writeToNBT(tag);
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        configureProxy();
        proxy.readFromNBT(tag);
    }
}
