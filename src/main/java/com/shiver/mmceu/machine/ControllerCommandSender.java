package com.shiver.mmceu.machine;

import com.shiver.mmceu.core.config.MMCEUConfig;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;

public final class ControllerCommandSender implements ICommandSender {
    @FunctionalInterface
    public interface Executor {
        void execute(ControllerCommandSender sender, String resolvedCommand);
    }

    private static volatile Executor testExecutor;

    private final TileController controller;
    private final String senderName;

    public ControllerCommandSender(TileController controller) {
        this.controller = Objects.requireNonNull(controller);
        String machine = controller.structure() != null ? controller.machineId().toString() : "mmceu:controller";
        this.senderName = "MMCEU[" + machine + "]";
    }

    public static void setExecutorForTests(@Nullable Executor executor) {
        testExecutor = executor;
    }

    public static void execute(TileController controller, List<String> commands) {
        if (controller == null || commands == null || commands.isEmpty()) {
            return;
        }
        Executor custom = testExecutor;
        World world = controller.getWorld();
        if (custom == null && (world == null || world.isRemote || world.getMinecraftServer() == null)) {
            return;
        }
        ControllerCommandSender sender = new ControllerCommandSender(controller);
        for (String raw : commands) {
            String cmd = expandPlaceholders(controller, raw);
            if (cmd.isEmpty()) {
                continue;
            }
            if (custom != null) {
                custom.execute(sender, cmd);
            } else {
                MinecraftServer server = world.getMinecraftServer();
                if (server != null) {
                    server.getCommandManager().executeCommand(sender, cmd);
                }
            }
        }
    }

    public static String expandPlaceholders(TileController controller, String raw) {
        if (raw == null) {
            return "";
        }
        String cmd = raw.trim();
        if (cmd.startsWith("/")) {
            cmd = cmd.substring(1).trim();
        }
        if (cmd.isEmpty()) {
            return "";
        }
        BlockPos pos = controller.getPos();
        String machine = controller.structure() != null ? controller.machineId().toString() : "";
        String owner = controller.ownerName() == null ? "" : controller.ownerName();
        return cmd.replace("{x}", Integer.toString(pos.getX()))
                .replace("{y}", Integer.toString(pos.getY()))
                .replace("{z}", Integer.toString(pos.getZ()))
                .replace("{machine}", machine)
                .replace("{owner}", owner);
    }

    public TileController controller() {
        return controller;
    }

    @Override
    public String getName() {
        return senderName;
    }

    @Override
    public ITextComponent getDisplayName() {
        return new TextComponentString(senderName);
    }

    @Override
    public boolean canUseCommand(int permLevel, String commandName) {
        return permLevel <= Math.max(0, MMCEUConfig.current.server.commandPermission);
    }

    @Override
    public BlockPos getPosition() {
        return controller.getPos();
    }

    @Override
    public Vec3d getPositionVector() {
        BlockPos p = controller.getPos();
        return new Vec3d(p.getX() + 0.5D, p.getY() + 0.5D, p.getZ() + 0.5D);
    }

    @Override
    public World getEntityWorld() {
        return controller.getWorld();
    }

    @Override
    @Nullable
    public MinecraftServer getServer() {
        World w = controller.getWorld();
        return w == null ? null : w.getMinecraftServer();
    }

    @Override
    public boolean sendCommandFeedback() {
        return false;
    }
}
