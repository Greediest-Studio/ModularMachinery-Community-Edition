package com.shiver.mmceu.core.item;

import com.google.gson.stream.JsonWriter;
import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.machine.BlockControllerBase;
import com.shiver.mmceu.structure.compiled.HorizontalRotation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod.EventBusSubscriber(modid = "mmceu")
public final class SelectionExport {
    private static final Map<UUID, SelectionExport> jobs = new LinkedHashMap<>();
    private final ConstructSelection.Selection selection;
    private final World world;
    private final BlockPos origin;
    private final HorizontalRotation rotation;
    private final Iterator<BlockPos> cells;
    private final Path temporary;
    private final String base;
    private Path result;
    private JsonWriter writer;
    private boolean any;

    SelectionExport(World world, ConstructSelection.Selection selection, BlockPos pos, Path directory, String base)
            throws IOException {
        this.selection = selection;
        this.world = world;
        this.base = base;
        origin = pos.toImmutable();
        rotation = HorizontalRotation.of(world.getBlockState(pos).getValue(BlockControllerBase.FACING))
                .inverse();
        cells = BlockPos.getAllInBox(selection.pos1, selection.pos2).iterator();
        temporary = Files.createTempFile(Files.createDirectories(directory), "export-", ".tmp");
    }

    private String availableName() {
        String name = base;
        for (int suffix = 1; Files.exists(temporary.resolveSibling(name + ".json")); suffix++)
            name = base + "-" + suffix;
        return name;
    }

    Path result() {
        return result;
    }

    static void start(EntityPlayerMP player, ConstructSelection.Selection selection, BlockPos origin) {
        if (jobs.containsKey(player.getUniqueID())) {
            player.sendMessage(new TextComponentTranslation("message.constructtool.busy"));
            return;
        }
        try {
            String base =
                    "machine-" + player.getName().replaceAll("[^a-zA-Z0-9_-]", "_") + "-" + System.currentTimeMillis();
            jobs.put(
                    player.getUniqueID(),
                    new SelectionExport(player.getServerWorld(), selection, origin, MMCEUMod.machineryDir, base));
        } catch (IOException e) {
            failed(player, e);
        }
    }

    private static void failed(EntityPlayerMP player, Exception e) {
        MMCEUMod.LOG.error("Cannot export structure", e);
        player.sendMessage(new TextComponentTranslation("message.structurebuild.fail"));
    }

    boolean process() throws IOException {
        if (writer == null) {
            writer = new JsonWriter(Files.newBufferedWriter(temporary, StandardCharsets.UTF_8));
            writer.beginObject().name("parts").beginArray();
        }
        for (int n = 0; n < 2048 && cells.hasNext(); n++) {
            BlockPos p = cells.next();
            if (origin.equals(p)) continue;
            if (!world.isBlockLoaded(p)) throw new IOException("Unloaded selection at " + p);
            var state = world.getBlockState(p);
            if (state.getBlock() == Blocks.AIR) continue;
            int x = p.getX() - origin.getX(), z = p.getZ() - origin.getZ();
            writer.beginObject()
                    .name("x")
                    .value(rotation.x(x, z))
                    .name("y")
                    .value(p.getY() - origin.getY())
                    .name("z")
                    .value(rotation.z(x, z))
                    .name("elements")
                    .value(ConstructSelection.formatState(state.withRotation(rotation.rotation)))
                    .endObject();
            any = true;
        }
        if (cells.hasNext()) return false;
        String name = availableName();
        writer.endArray()
                .name("registryname")
                .value(name.toLowerCase(Locale.ROOT))
                .name("localizedname")
                .value(name)
                .name("color")
                .value("FFFFFF")
                .endObject()
                .close();
        writer = null;
        if (any) result = Files.move(temporary, temporary.resolveSibling(name + ".json"));
        return true;
    }

    void discard() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ignored) {
            }
        }
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException e) {
            MMCEUMod.LOG.warn("Cannot remove " + temporary, e);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        jobs.entrySet().removeIf(entry -> {
            SelectionExport job = entry.getValue();
            if (job.world.getPlayerEntityByUUID(entry.getKey()) instanceof EntityPlayerMP player) {
                try {
                    if (!job.process()) return false;
                    if (job.result() == null) {
                        player.sendMessage(new TextComponentTranslation("message.structurebuild.empty"));
                    } else {
                        if (ConstructSelection.getServer(entry.getKey()) == job.selection)
                            ItemConstructTool.clear(player);
                        player.sendMessage(new TextComponentTranslation(
                                "message.structurebuild.save",
                                job.result().getFileName().toString()));
                    }
                } catch (IOException | RuntimeException e) {
                    failed(player, e);
                }
            }
            job.discard();
            return true;
        });
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        jobs.values().removeIf(job -> {
            if (job.world != event.getWorld()) return false;
            job.discard();
            return true;
        });
    }
}
