package com.shiver.mmceu.client.gui.container;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.TileController;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IContainerListener;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Mod.EventBusSubscriber(modid = "mmceu")
public class PanelContainer extends Container {
    public static final int ID = 6102;
    public static final int GROUP_CONFIG_ID = 6103;
    final TileEntity tile;
    public ControllerDiagnosticModel diagnostic;
    private int ticks;

    PanelContainer(TileEntity tile) {
        this.tile = tile;
    }

    public static PanelContainer create(EntityPlayer player, World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return null;
        }
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileHatch) {
            if (!((TileHatch) tile).canOpenPanel(player)) return null;
            return new HatchContainer((TileHatch) tile, player.inventory);
        }
        return tile instanceof TileController ? new ControllerContainer((TileController) tile, player.inventory) : null;
    }

    @SubscribeEvent
    public static void open(PlayerInteractEvent.RightClickBlock event) {
        EntityPlayer player = event.getEntityPlayer();
        if (event.getHand() != EnumHand.MAIN_HAND
                || player.isSpectator()
                || event.getUseBlock() == net.minecraftforge.fml.common.eventhandler.Event.Result.DENY) {
            return;
        }
        World world = event.getWorld();
        BlockPos pos = event.getPos();
        TileEntity tile = world.getTileEntity(pos);
        if (player.getHeldItemMainhand().getItem() instanceof com.shiver.mmceu.core.item.ItemConstructTool) {
            event.setUseBlock(net.minecraftforge.fml.common.eventhandler.Event.Result.DENY);
            return;
        }
        if (tile instanceof TileController controller
                && player.getHeldItemMainhand().getItem() == net.minecraft.init.Items.REDSTONE) {
            if (!world.isRemote && world.isBlockModifiable(player, pos)) {
                controller.configureRedstone(player.isSneaking());
                int level = controller.shutdownThreshold();
                player.sendStatusMessage(
                        new net.minecraft.util.text.TextComponentTranslation(
                                level == 0
                                        ? "message.mmceu.controller.threshold.off"
                                        : "message.mmceu.controller.threshold",
                                level),
                        true);
            }
            event.setCancellationResult(EnumActionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }
        if (tile instanceof TileController controller
                && player.getHeldItemMainhand().getItem() == net.minecraft.init.Items.STICK) {
            if (world.isRemote) {
                int size = controller.structure() == null
                        ? 0
                        : MMCEUMod.proxy.projectedSize(controller.machineId(), world.provider.getDimension());
                com.shiver.mmceu.core.network.MMCEUNetwork.CHANNEL.sendToServer(
                        new com.shiver.mmceu.core.network.PktAssemblyRequest(
                                pos, EnumHand.MAIN_HAND, player.isSneaking(), size));
            }
            event.setCancellationResult(EnumActionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }
        if (tile instanceof TileHatch hatch && !hatch.canOpenPanel(player)) return;
        if (player.isSneaking()) {
            if (tile instanceof TileHatch hatch
                    && hatch.behavior(com.shiver.mmceu.hatch.behavior.GroupInputBehavior.class) != null
                    && player.getHeldItemMainhand().isEmpty()
                    && player.getHeldItemOffhand().isEmpty()) {
                // Allow non-empty Gugu aspect_input hatches to spill essentia on sneak+empty-hand
                if ("aspect_input".equals(hatch.spec().id().getPath())) {
                    com.shiver.mmceu.api.resource.ResourceHandler.Gauge gauge =
                            hatch.findStorageHandler(com.shiver.mmceu.api.resource.ResourceHandler.Gauge.class);
                    if (gauge != null && gauge.amount() > 0L) {
                        return;
                    }
                }
                if (!world.isRemote) {
                    player.openGui(MMCEUMod.instance, GROUP_CONFIG_ID, world, pos.getX(), pos.getY(), pos.getZ());
                }
                event.setCancellationResult(EnumActionResult.SUCCESS);
                event.setCanceled(true);
            }
            return;
        }
        if (!(tile instanceof TileHatch || tile instanceof TileController)) {
            return;
        }
        if (tile instanceof TileHatch hatch
                && hatch.spec().guiSchema().kind() == com.shiver.mmceu.api.hatch.HatchGuiSchema.Kind.NONE) {
            return;
        }
        net.minecraft.item.ItemStack heldStack = player.getHeldItemMainhand();
        if (tile instanceof TileHatch hatch
                && !heldStack.isEmpty()
                && net.minecraftforge.fluids.FluidUtil.getFluidHandler(heldStack) != null
                && (hatch.manualTank() != null
                        || hatch.hasCapability(
                                net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY,
                                event.getFace()))) {
            return;
        }
        if (!world.isRemote) {
            player.openGui(MMCEUMod.instance, ID, world, pos.getX(), pos.getY(), pos.getZ());
        }
        event.setCancellationResult(EnumActionResult.SUCCESS);
        event.setCanceled(true);
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        BlockPos p = tile.getPos();
        return !tile.isInvalid()
                && (!(tile instanceof TileHatch hatch) || hatch.canOpenPanel(player))
                && !player.isSpectator()
                && player.world == tile.getWorld()
                && player.getDistanceSq(p.getX() + .5, p.getY() + .5, p.getZ() + .5) <= 64
                && player.world.isBlockLoaded(p)
                && player.world.getTileEntity(p) == tile;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (listeners.isEmpty() || ticks++ % 5 != 0) {
            return;
        }
        if (tile instanceof TileController controller && controller.structure() == null) {
            return;
        }
        for (IContainerListener listener : listeners) {
            if (!(listener instanceof EntityPlayerMP)) {
                continue;
            }
            EntityPlayerMP player = (EntityPlayerMP) listener;
            if (player.openContainer == this && canInteractWith(player)) {
                MMCEUNetwork.CHANNEL.sendTo(new PanelSnapshot(this), player);
            }
        }
    }
}
