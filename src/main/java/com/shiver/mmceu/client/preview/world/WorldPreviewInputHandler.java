package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.BlockController;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import org.lwjgl.input.Keyboard;

public final class WorldPreviewInputHandler {

    public static final WorldPreviewInputHandler INSTANCE = new WorldPreviewInputHandler();

    private static final String KEY_CATEGORY = "key.categories.mmce.world_preview";

    public static final KeyBinding KEY_ROTATE = new KeyBinding(
            "key.mmce.world_preview.rotate", KeyConflictContext.IN_GAME, KeyModifier.ALT, Keyboard.KEY_F, KEY_CATEGORY);
    public static final KeyBinding KEY_LAYER_UP = new KeyBinding(
            "key.mmce.world_preview.layer_up",
            KeyConflictContext.IN_GAME,
            KeyModifier.NONE,
            Keyboard.KEY_PRIOR,
            KEY_CATEGORY);
    public static final KeyBinding KEY_LAYER_DOWN = new KeyBinding(
            "key.mmce.world_preview.layer_down",
            KeyConflictContext.IN_GAME,
            KeyModifier.NONE,
            Keyboard.KEY_NEXT,
            KEY_CATEGORY);
    public static final KeyBinding KEY_CYCLE_LAYER_MODE = new KeyBinding(
            "key.mmce.world_preview.cycle_layer_mode",
            KeyConflictContext.IN_GAME,
            KeyModifier.NONE,
            Keyboard.KEY_NONE,
            KEY_CATEGORY);
    public static final KeyBinding KEY_TOGGLE_LOCK = new KeyBinding(
            "key.mmce.world_preview.toggle_lock",
            KeyConflictContext.IN_GAME,
            KeyModifier.NONE,
            Keyboard.KEY_NONE,
            KEY_CATEGORY);
    public static final KeyBinding KEY_CLEAR = new KeyBinding(
            "key.mmce.world_preview.clear", KeyConflictContext.IN_GAME, KeyModifier.ALT, Keyboard.KEY_X, KEY_CATEGORY);

    private static boolean keysRegistered = false;

    private WorldPreviewInputHandler() {}

    @Nonnull
    public static String getRotateKeyDisplayName() {
        return formatKeyDisplayName(KEY_ROTATE);
    }

    @Nonnull
    public static String getClearKeyDisplayName() {
        return formatKeyDisplayName(KEY_CLEAR);
    }

    @Nonnull
    public static String formatKeyDisplayName(@Nonnull KeyBinding binding) {
        if (binding.getKeyCode() == Keyboard.KEY_NONE) {
            return "-";
        }
        String raw = binding.getDisplayName();
        return raw.replace("LMENU", "Alt")
                .replace("RMENU", "Alt")
                .replace("LCONTROL", "Ctrl")
                .replace("RCONTROL", "Ctrl")
                .replace("LSHIFT", "Shift")
                .replace("RSHIFT", "Shift")
                .replace(" + ", "+");
    }

    public static void registerKeyBindings() {
        if (keysRegistered) {
            return;
        }
        keysRegistered = true;
        ClientRegistry.registerKeyBinding(KEY_ROTATE);
        ClientRegistry.registerKeyBinding(KEY_LAYER_UP);
        ClientRegistry.registerKeyBinding(KEY_LAYER_DOWN);
        ClientRegistry.registerKeyBinding(KEY_CYCLE_LAYER_MODE);
        ClientRegistry.registerKeyBinding(KEY_TOGGLE_LOCK);
        ClientRegistry.registerKeyBinding(KEY_CLEAR);
    }

    @SubscribeEvent
    public void onMouseEvent(MouseEvent event) {
        int wheel = event.getDwheel();
        if (wheel == 0) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.player == null) {
            return;
        }
        WorldPreviewManager mgr = WorldPreviewManager.INSTANCE;
        if (!mgr.hasActivePreview()) {
            return;
        }

        boolean alt = isAltDown();
        boolean ctrl = GuiScreen.isCtrlKeyDown();
        if (!alt && !ctrl) {
            return;
        }

        if (MMCEUConfig.current.preview.worldPreviewRequireToolForScroll && !isHoldingPreviewTool(mc.player)) {
            return;
        }

        int step = wheel > 0 ? 1 : -1;
        boolean shift = GuiScreen.isShiftKeyDown();

        if (mgr.isPlacing()) {
            if (alt) {
                mgr.adjustPlacingDistance(step * (shift ? 8.0 : 2.0));
                event.setCanceled(true);
            }
            return;
        }

        if (alt) {
            EnumFacing axis = WorldPreviewPlacement.getLookDominantAxis(mc.player.rotationYaw, mc.player.rotationPitch);
            int amount = (shift ? 16 : 1) * step;
            mgr.nudge(axis.getXOffset() * amount, axis.getYOffset() * amount, axis.getZOffset() * amount);
            event.setCanceled(true);
        } else if (ctrl) {
            mgr.stepLayerY(step);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.player == null) {
            return;
        }
        WorldPreviewManager mgr = WorldPreviewManager.INSTANCE;
        if (!mgr.hasActivePreview()) {
            return;
        }

        if (KEY_ROTATE.isPressed()) {
            mgr.rotateClockwise();
        }
        if (KEY_LAYER_UP.isPressed()) {
            mgr.stepLayerY(1);
        }
        if (KEY_LAYER_DOWN.isPressed()) {
            mgr.stepLayerY(-1);
        }
        if (KEY_CYCLE_LAYER_MODE.isPressed()) {
            mgr.cycleLayerMode();
        }
        if (KEY_TOGGLE_LOCK.isPressed()) {
            mgr.toggleLock();
        }
        if (KEY_CLEAR.isPressed()) {
            if (mgr.isPlacing()) {
                mgr.cancelPlacing();
            } else {
                mgr.clearWithFeedback();
            }
        }
    }

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent event) {
        if (event.getGui() instanceof GuiIngameMenu && WorldPreviewManager.INSTANCE.isPlacing()) {
            WorldPreviewManager.INSTANCE.cancelPlacing();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        handlePlacingConfirmRightClick(
                event, Minecraft.getMinecraft().player, WorldPreviewManager.INSTANCE::confirmPlacement);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        handlePlacingConfirmRightClick(
                event, Minecraft.getMinecraft().player, WorldPreviewManager.INSTANCE::confirmPlacement);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRightClickEmpty(PlayerInteractEvent.RightClickEmpty event) {
        handlePlacingConfirmRightClick(
                event, Minecraft.getMinecraft().player, WorldPreviewManager.INSTANCE::confirmPlacement);
    }

    static boolean handlePlacingConfirmRightClick(
            PlayerInteractEvent event, EntityPlayer localPlayer, BooleanSupplier confirmAction) {
        if (event.getWorld() == null
                || !event.getWorld().isRemote
                || localPlayer == null
                || !localPlayer.equals(event.getEntityPlayer())) {
            return false;
        }
        if (confirmAction.getAsBoolean()) {
            if (event.isCancelable()) {
                event.setCanceled(true);
            }
            event.setCancellationResult(EnumActionResult.SUCCESS);
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getWorld() != null
                && event.getWorld().isRemote
                && handlePlacingCancelLeftClick(event.getEntityPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty event) {
        if (event.getWorld() != null && event.getWorld().isRemote) {
            handlePlacingCancelLeftClick(event.getEntityPlayer());
        }
    }

    private static boolean handlePlacingCancelLeftClick(EntityPlayer player) {
        if (player == null || !player.equals(Minecraft.getMinecraft().player)) {
            return false;
        }
        if (player.isSneaking() && WorldPreviewManager.INSTANCE.isPlacing()) {
            WorldPreviewManager.INSTANCE.cancelPlacing();
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.getWorld() != null && event.getWorld().isRemote && event.getChunk() != null) {
            WorldPreviewManager.INSTANCE.onChunkLoaded(event.getChunk().x, event.getChunk().z);
        }
    }

    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getWorld() != null && event.getWorld().isRemote && event.getChunk() != null) {
            WorldPreviewManager.INSTANCE.onChunkUnloaded(event.getChunk().x, event.getChunk().z);
        }
    }

    private static boolean isAltDown() {
        return Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU);
    }

    public static boolean isHoldingPreviewTool(@Nonnull EntityPlayer player) {
        return isPreviewToolStack(player.getHeldItemMainhand()) || isPreviewToolStack(player.getHeldItemOffhand());
    }

    public static boolean isPreviewToolStack(@Nonnull ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.getItem() instanceof ItemBlock item && item.getBlock() instanceof BlockController;
    }
}
