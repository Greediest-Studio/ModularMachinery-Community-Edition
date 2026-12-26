package com.shiver.mmceu.core.item;

import static org.junit.Assert.*;

import com.google.gson.JsonParser;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.BlockControllerBase;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SelectionExportTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static final class ExportWorld extends World {
        final BlockControllerBase controller = new BlockControllerBase();
        final BlockPos clicked = new BlockPos(30, 64, 20);
        boolean loaded = true;
        int reads;

        ExportWorld() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return loaded;
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            reads++;
            if (pos.equals(clicked))
                return controller.getDefaultState().withProperty(BlockControllerBase.FACING, EnumFacing.EAST);
            if (pos.equals(clicked.west(4))) return controller.getDefaultState();
            if (pos.equals(clicked.east())) return Blocks.IRON_BLOCK.getDefaultState();
            if (pos.equals(clicked.east(1023))) return Blocks.GOLD_BLOCK.getDefaultState();
            if (pos.equals(new BlockPos(40, 80, 40))) return Blocks.GOLD_BLOCK.getDefaultState();
            return Blocks.AIR.getDefaultState();
        }
    }

    @Test
    public void serverExportUsesClickedControllerBatchesCellsAndAvoidsNameCollisions() throws IOException {
        ExportWorld world = new ExportWorld();
        Path directory = folder.newFolder("machinery").toPath();
        ConstructSelection.Selection selection =
                new ConstructSelection.Selection(new BlockPos(40, 80, 40), new BlockPos(0, 40, 0), 0);
        assertEquals(68921L, selection.volume());
        String name = "machine-Alex-1234";
        SelectionExport job = new SelectionExport(world, selection, world.clicked, directory, name);
        try {
            assertFalse(job.process());
            assertTrue(world.reads <= 2049);
            Path occupied = directory.resolve(name + ".json");
            byte[] original = "{\"registryname\":\"older\",\"parts\":[{\"x\":1,\"elements\":\"minecraft:stone\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            Files.write(occupied, original);
            int batches = 1;
            while (!job.process()) assertTrue(++batches < 40);
            assertEquals(34, batches + 1);
            assertEquals(68921, world.reads);
            assertArrayEquals(original, Files.readAllBytes(occupied));
            assertEquals(directory.resolve(name + "-1.json"), job.result());
            var json = new JsonParser()
                    .parse(new String(Files.readAllBytes(job.result()), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("machine-alex-1234-1", json.get("registryname").getAsString());
            var parts = json.getAsJsonArray("parts");
            assertEquals(3, parts.size());
            var iron = parts.get(1).getAsJsonObject();
            assertEquals("minecraft:iron_block", iron.get("elements").getAsString());
            assertEquals(0, iron.get("x").getAsInt());
            assertEquals(-1, iron.get("z").getAsInt());
            assertEquals(4, parts.get(0).getAsJsonObject().get("z").getAsInt());
            assertEquals(16, parts.get(2).getAsJsonObject().get("y").getAsInt());
        } finally {
            job.discard();
        }
    }

    @Test
    public void reloadsCompletedFileAndCleansUpInterruptedExports() throws IOException {
        ExportWorld world = new ExportWorld();
        Path directory = folder.newFolder("machinery").toPath();
        var selection = new ConstructSelection.Selection(world.clicked, world.clicked.east(1023), 0);
        SelectionExport job = new SelectionExport(world, selection, world.clicked, directory, "machine-player-5678");
        try {
            assertTrue(job.process());
            ResourceTypeRegistry types = new ResourceTypeRegistry();
            BuiltinResources.registerAll(types);
            var loaded = new ParallelJsonDefinitionLoader(types, 1).loadMachinery(directory);
            assertTrue(loaded.report.diagnostics.toString(), loaded.report.valid());
            assertEquals(1, loaded.machines.size());
            assertEquals("machine-player-5678", loaded.machines.get(0).meta.id.getPath());
            var restored = com.shiver.mmceu.structure.compiled.CompiledStructure.compile(
                    loaded.machines.get(0).blueprint, EnumFacing.EAST);
            assertEquals(2, restored.totalBlockCount);
            assertEquals(
                    Blocks.GOLD_BLOCK,
                    restored.matcherAt(1023, 0, 0).representativeState().getBlock());
        } finally {
            job.discard();
        }
        SelectionExport interrupted = new SelectionExport(world, selection, world.clicked, directory, "interrupted");
        world.loaded = false;
        try {
            assertThrows(IOException.class, interrupted::process);
        } finally {
            interrupted.discard();
        }
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }
}
