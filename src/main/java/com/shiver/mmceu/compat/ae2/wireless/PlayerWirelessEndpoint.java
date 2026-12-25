package com.shiver.mmceu.compat.ae2.wireless;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.ILocatable;
import appeng.api.features.IRegistryContainer;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.implementations.tiles.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IStorageChannel;
import appeng.api.storage.channels.IFluidStorageChannel;
import appeng.api.storage.channels.IItemStorageChannel;
import appeng.api.storage.data.IAEStack;
import appeng.api.util.DimensionalCoord;
import appeng.me.cluster.implementations.QuantumCluster;
import appeng.me.helpers.PlayerSource;
import appeng.tile.networking.TileWireless;
import appeng.tile.qnb.TileQuantumBridge;
import appeng.util.Platform;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

final class PlayerWirelessEndpoint implements AE2WirelessEndpoint {
    private final EntityPlayer player;

    PlayerWirelessEndpoint(EntityPlayer player) {
        this.player = player;
    }

    @Override
    @Nullable
    public Link connect(boolean insert) {
        if (player.isDead || player.world.isRemote) {
            return null;
        }
        IRegistryContainer registry = AEApi.instance().registries();
        for (ItemStack stack : player.inventory.mainInventory) {
            if (stack.isEmpty()) {
                continue;
            }
            IWirelessTermHandler terminal = registry.wireless().getWirelessTerminalHandler(stack);
            if (terminal == null || !terminal.hasPower(player, 1, stack)) {
                continue;
            }
            ILocatable location;
            try {
                location = registry.locatable().getLocatableBy(Long.parseLong(terminal.getEncryptionKey(stack)));
            } catch (NumberFormatException unbound) {
                continue;
            }
            if (!(location instanceof IActionHost)) {
                continue;
            }
            IActionHost host = (IActionHost) location;
            IGridNode node = host.getActionableNode();
            if (node == null || !node.isActive()) {
                continue;
            }
            IGrid grid = node.getGrid();
            if (grid == null) {
                continue;
            }
            ISecurityGrid security = grid.getCache(ISecurityGrid.class);
            if (!security.hasPermission(player, insert ? SecurityPermissions.INJECT : SecurityPermissions.EXTRACT)) {
                continue;
            }
            IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
            if (!energy.isNetworkPowered()) {
                continue;
            }
            boolean local = nearby(grid);
            if (local || quantumLink(grid)) {
                return new NetworkLink(grid, host, terminal, stack, energy, local, insert);
            }
        }
        return null;
    }

    private boolean nearby(IGrid grid) {
        for (IGridNode node : grid.getMachines(TileWireless.class)) {
            IWirelessAccessPoint point = (IWirelessAccessPoint) node.getMachine();
            if (!point.isActive() || point.getGrid() != grid) {
                continue;
            }
            DimensionalCoord pos = point.getLocation();
            double range = point.getRange();
            if (pos.getWorld() == player.world && player.getDistanceSq(pos.x, pos.y, pos.z) < range * range) {
                return true;
            }
        }
        return false;
    }

    private static boolean quantumLink(IGrid grid) {
        for (IGridNode node : grid.getMachines(TileQuantumBridge.class)) {
            TileQuantumBridge bridge = (TileQuantumBridge) node.getMachine();
            if (!(bridge.getCluster() instanceof QuantumCluster)) {
                continue;
            }
            TileQuantumBridge center = ((QuantumCluster) bridge.getCluster()).getCenter();
            if (center == null || !center.isFormed() || !center.isPowered()) {
                continue;
            }
            ItemStack card = center.getInternalInventory().getStackInSlot(1);
            if (AEApi.instance().definitions().materials().cardQuantumLink().isSameAs(card)) {
                return true;
            }
        }
        return false;
    }

    private final class NetworkLink implements Link {
        private final IStorageGrid storage;
        private final PlayerSource playerSource;
        private final IWirelessTermHandler terminal;
        private final ItemStack stack;
        private final IEnergyGrid energy;
        private final boolean local, insert;

        NetworkLink(
                IGrid grid,
                IActionHost host,
                IWirelessTermHandler terminal,
                ItemStack stack,
                IEnergyGrid energy,
                boolean local,
                boolean insert) {
            storage = grid.getCache(IStorageGrid.class);
            playerSource = new PlayerSource(player, host);
            this.terminal = terminal;
            this.stack = stack;
            this.energy = energy;
            this.local = local;
            this.insert = insert;
        }

        @Override
        public boolean bound() {
            return true;
        }

        @Override
        public boolean powered() {
            return energy.isNetworkPowered();
        }

        @Override
        public boolean inRange() {
            return local;
        }

        @Override
        public boolean crossDimensional() {
            return !local;
        }

        @Override
        public int item(ItemStack item, int count, boolean simulate) {
            return transfer(
                    AEApi.instance().storage().getStorageChannel(IItemStorageChannel.class), item, count, simulate);
        }

        @Override
        public int fluid(FluidStack fluid, int amount, boolean simulate) {
            return transfer(
                    AEApi.instance().storage().getStorageChannel(IFluidStorageChannel.class), fluid, amount, simulate);
        }

        private <T extends IAEStack<T>> int transfer(
                IStorageChannel<T> channel, Object template, int amount, boolean simulate) {
            IMEMonitor<T> monitor = storage.getInventory(channel);
            T request = channel.createStack(template);
            if (monitor == null || request == null || amount <= 0) {
                return 0;
            }
            request.setStackSize(amount);
            Actionable mode = simulate ? Actionable.SIMULATE : Actionable.MODULATE;
            T result = insert
                    ? Platform.poweredInsert(energy, monitor, request, playerSource, mode)
                    : Platform.poweredExtraction(energy, monitor, request, playerSource, mode);
            int returned = result == null ? 0 : Math.toIntExact(result.getStackSize());
            int moved = insert ? amount - returned : returned;
            if (moved > 0 && !simulate) {
                terminal.usePower(player, 1, stack);
            }
            return moved;
        }
    }
}
