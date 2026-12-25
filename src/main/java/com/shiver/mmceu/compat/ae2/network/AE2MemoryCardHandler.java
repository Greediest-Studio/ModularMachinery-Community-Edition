package com.shiver.mmceu.compat.ae2.network;

import appeng.api.implementations.items.IMemoryCard;
import appeng.api.implementations.items.MemoryCardMessages;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTile;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternMirrorBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternMirrorTile;
import com.shiver.mmceu.compat.ae2.pattern.PatternProviderTile;
import com.shiver.mmceu.core.item.ItemConstructTool;
import com.shiver.mmceu.core.item.ItemMachineProjector;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public final class AE2MemoryCardHandler {
    private static final String KEY_CURRENT = "tile.mmceu.me_pattern_provider";
    private static final String KEY_LEGACY = "tile.modularmachinery.blockmepatternprovider";
    private static boolean registered;

    private AE2MemoryCardHandler() {}

    public static void registerOnce() {
        if (registered) {
            return;
        }
        registered = true;
        MinecraftForge.EVENT_BUS.register(new AE2MemoryCardHandler());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != EnumHand.MAIN_HAND) {
            return;
        }
        World world = event.getWorld();
        BlockPos pos = event.getPos();
        EntityPlayer player = event.getEntityPlayer();
        TileEntity tile = world.getTileEntity(pos);
        ItemStack held = player.getHeldItemMainhand();

        if (tile instanceof PatternProviderTile
                && player.isSneaking()
                && !held.isEmpty()
                && held.getItem() instanceof IMemoryCard card) {
            if (!world.isRemote) {
                NBTTagCompound data = new NBTTagCompound();
                data.setLong("Pos", pos.toLong());
                card.setMemoryCardContents(held, KEY_CURRENT, data);
                player.sendMessage(new TextComponentTranslation("message.blockmepatternprovider.save"));
            }
            event.setCancellationResult(EnumActionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }

        if (tile instanceof MEHatchTile meHatch
                && !held.isEmpty()
                && held.getItem() instanceof IMemoryCard card
                && SettingsTransfer.supports(meHatch)) {
            if (!world.isRemote) {
                if (player.isSneaking()) {
                    SettingsTransfer.SavedSettings saved = SettingsTransfer.copySettings(meHatch);
                    if (saved != null) {
                        card.setMemoryCardContents(held, saved.settingsName, saved.data);
                        card.notifyUser(player, MemoryCardMessages.SETTINGS_SAVED);
                    }
                } else {
                    String savedName = card.getSettingsName(held);
                    NBTTagCompound data = card.getData(held);
                    boolean ok = SettingsTransfer.pasteSettings(meHatch, savedName, data);
                    card.notifyUser(
                            player, ok ? MemoryCardMessages.SETTINGS_LOADED : MemoryCardMessages.INVALID_MACHINE);
                }
            }
            event.setCancellationResult(EnumActionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }

        if (tile instanceof PatternMirrorTile mirror) {
            if (held.getItem() instanceof ItemConstructTool || held.getItem() instanceof ItemMachineProjector) {
                return;
            }
            MEPatternMirrorBehavior behavior = mirror.behavior(MEPatternMirrorBehavior.class);
            if (behavior == null) {
                return;
            }
            if (!player.isSneaking() && !held.isEmpty() && held.getItem() instanceof IMemoryCard card) {
                if (!world.isRemote) {
                    String savedName = card.getSettingsName(held);
                    NBTTagCompound data = card.getData(held);
                    if ((KEY_CURRENT.equals(savedName) || KEY_LEGACY.equals(savedName)) && data.hasKey("Pos")) {
                        behavior.setProviderPos(BlockPos.fromLong(data.getLong("Pos")));
                        mirror.markDirty();
                        player.sendMessage(new TextComponentTranslation("message.blockmepatternprovider.load"));
                    } else {
                        card.notifyUser(player, MemoryCardMessages.INVALID_MACHINE);
                    }
                }
                event.setCancellationResult(EnumActionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
            if (!player.isSneaking()) {
                if (!world.isRemote) {
                    BlockPos pPos = behavior.providerPos();
                    if (pPos == null) {
                        player.sendMessage(new TextComponentTranslation("message.blockmepatternprovider.tip0"));
                    } else {
                        player.sendMessage(new TextComponentTranslation(
                                "message.blockmepatternprovider.tip1", pPos.getX(), pPos.getY(), pPos.getZ()));
                    }
                }
                event.setCancellationResult(EnumActionResult.SUCCESS);
                event.setCanceled(true);
            }
        }
    }
}
