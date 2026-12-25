package com.shiver.mmceu.core.config;

import com.shiver.mmceu.core.command.*;
import com.shiver.mmceu.core.network.PktStructureDiagnostic;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.MachineDefinitionIR;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class ConfigAndCommandsTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    @BeforeClass public static void init() { Bootstrap.register(); }

    @Test public void independentFileRoundTripAndBounds() throws Exception {
        File path = new File(folder.newFolder("mmceu"), "mmceu.cfg");
        MMCEUConfig original = MMCEUConfig.current;
        MMCEUConfig config = new MMCEUConfig(path);
        assertTrue(config.server.enableDurationMultiplier);
        config.server.enableDurationMultiplier = false;
        config.server.perfTopN = 500;
        config.runtime.workers = -1;
        config.runtime.commitBudgetNanos = 2500000;
        config.runtime.reloadPolicy = ReloadPolicy.SAFE_CANCEL;
        config.runtime.assemblyBlocksPerTick = 256;
        config.runtime.structureCellsPerTick = 777;
        config.client.lod0Distance = 128;
        config.client.lod1Distance = 96;
        config.client.lod1Hz = 100;
        config.compat.readLegacyConfigDirectory = false;
        config.preview.uploadMiB = 20;
        assertEquals(0xCC54FF9F, config.top.recipeProgressBarFilledColor);
        assertEquals(0xCCFF6347, config.top.failureProgressBarBorderColor);
        assertTrue(config.top.showParallelControllerInfo);
        config.top.recipeProgressBarFilledColor = 0xFD123456;
        config.top.showParallelControllerInfo = false;
        config.save();
        MMCEUConfig copy = new MMCEUConfig(path);
        assertSame(original, MMCEUConfig.current);
        assertEquals(0xFD123456, copy.top.recipeProgressBarFilledColor);
        assertFalse(copy.top.showParallelControllerInfo);
        assertFalse(copy.server.enableDurationMultiplier);
        assertEquals(100, copy.server.perfTopN);
        assertEquals(1, copy.runtime.workers);
        assertEquals(2500000, copy.runtime.commitBudgetNanos);
        assertEquals(256, copy.runtime.assemblyBlocksPerTick);
        assertEquals(777, copy.runtime.structureCellsPerTick);
        assertEquals(ReloadPolicy.SAFE_CANCEL, copy.runtime.reloadPolicy);
        assertEquals(128, copy.client.lod0Distance);
        assertEquals(129, copy.client.lod1Distance);
        assertEquals(60, copy.client.lod1Hz);
        assertEquals(20, copy.preview.uploadMiB);
        assertFalse(copy.compat.readLegacyConfigDirectory);
    }

    @Test public void invalidFileValuesAndLegacyDirectoryFlag() throws Exception {
        File path = folder.newFile("mmceu.cfg");
        Files.write(path.toPath(), Arrays.asList("runtime {", " I:workers=-5", " S:reloadPolicy=unknown", "}",
                "general {", " B:read-legacy-config-directory=false", "}"),
                StandardCharsets.UTF_8);
        MMCEUConfig loaded = new MMCEUConfig(path);
        assertEquals(1, loaded.runtime.workers);
        assertEquals(ReloadPolicy.MIGRATE_IF_COMPATIBLE, loaded.runtime.reloadPolicy);
        assertFalse(loaded.compat.readLegacyConfigDirectory);
    }

    @Test public void perfOrdersByMeanAndTruncatesAtTopN() {
        try (ControllerFixture f = new ControllerFixture(3, 1, 6)) {
            TileController a = f.attach(0, new ControllerFixture.Driver());
            TileController b = f.attach(1, new ControllerFixture.Driver());
            TileController c = f.attach(2, new ControllerFixture.Driver());
            a.metrics().recordActive(1000);
            b.metrics().recordActive(5000);
            b.metrics().recordActive(12000);
            c.metrics().recordActive(9000);
            List<String> lines = CommandPerf.report(f.scheduler.stats(), Arrays.asList(a, b, c), 2);
            assertEquals(3, lines.size());
            assertTrue(lines.get(0).contains("SLEEP=") && lines.get(0).contains("CAS="));
            assertTrue(lines.get(1).contains("[128,0,0] Avg 9.00 µs"));
            assertTrue(lines.get(2).contains("[64,0,0] Avg 8.50 µs"));
        }
    }

    @Test public void diagnosisCoalescesRequestsAndRepliesAfterFullScan() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new ControllerFixture.Driver());
            f.form();
            f.broken = true;
            AtomicReference<PktStructureDiagnostic> result = new AtomicReference<>();
            UUID player = UUID.randomUUID();
            assertTrue(CommandDiagnose.request(tile, f.validator, player, p -> fail("superseded")));
            assertTrue(CommandDiagnose.request(tile, f.validator, player, result::set));
            assertNull(result.get());
            // A failed structure stays queued for a delayed retry after the diagnostic reply.
            assertTrue(f.validator.tick(f) > 0);
            PktStructureDiagnostic packet = result.get();
            assertNotNull(packet);
            assertEquals(tile.getPos(), packet.controllerPos());
            assertEquals(tile.machineId(), packet.machineId());
            assertEquals(1, packet.diagnostic().totalFaults);
            assertEquals(2, packet.diagnostic().faults.get(0).x);
        }
    }

    @Test public void blueprintResolvesLegacyAliasAgainstPublishedSnapshot() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MachineDefinition d = f.definition;
            MachineDefinitionIR ir = new MachineDefinitionIR("test", d.meta, d.blueprint, d.behavior, d.visual);
            RegistryHolder holder = new RegistryHolder();
            holder.swap(new RegistrySnapshotCompiler(f.types, new AdapterRegistry(), 1)
                    .compile(new DefinitionIRBundle.Builder().add(ir).build()));
            MachineDefinition found = CommandBlueprint.find(holder, "modularmachinery:test_controller");
            assertNotNull(found);
            assertSame(found, CommandBlueprint.find(holder, "mmceu:test_controller"));
            assertTrue(CommandBlueprint.describe(found).contains("parallel=16"));
            net.minecraft.util.text.TextComponentTranslation bpMsg = CommandBlueprint.describeMessage(found);
            assertEquals("command.mmceu.blueprint.info", bpMsg.getKey());
            assertEquals(16, bpMsg.getFormatArgs()[4]);
            assertNull(CommandBlueprint.find(holder, "unknown"));
        }
    }

    @Test public void handPrintsBlockMetaAndTagAndTreeIncludesShortCommands() {
        ItemStack stack = new ItemStack(Blocks.STONE, 2, 1);
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("tier", 9);
        stack.setTagCompound(data);
        String text = CommandHand.format(stack);
        assertTrue(text, text.contains("<minecraft:stone:1> * 2"));
        assertTrue(text, text.contains("tier:9") && text.contains("Block minecraft:stone"));
        assertEquals("command.mmceu.hand.block", CommandHand.formatMessage(stack).getKey());
        assertEquals("command.mmceu.hand.empty", CommandHand.formatMessage(ItemStack.EMPTY).getKey());
        MMCEUCommands tree = new MMCEUCommands(new CommandReload(s -> null));
        for (String name : new String[]{"hand", "perf", "diagnose", "blueprint", "reload"})
            assertTrue(tree.getUsage(null).contains(name));
    }

    @Test public void legacyInputRespectsSwitchAndYieldsToNestedCurrentJson() throws Exception {
        MMCEUConfig config = new MMCEUConfig(folder.newFile("selection.cfg"));
        for (String kind : Arrays.asList("machinery", "recipes")) {
            java.nio.file.Path root = folder.getRoot().toPath();
            java.nio.file.Path current = Files.createDirectories(root.resolve("mmceu").resolve(kind));
            java.nio.file.Path legacy = Files.createDirectories(root.resolve("modularmachinery").resolve(kind));
            Files.createFile(legacy.resolve("old.json"));
            Files.createFile(current.resolve("README.txt"));
            config.compat.readLegacyConfigDirectory = false;
            assertEquals(current, config.inputDirectory(current));
            config.compat.readLegacyConfigDirectory = true;
            assertEquals(legacy, config.inputDirectory(current));
            Files.createFile(Files.createDirectories(current.resolve("pack")).resolve("current.json"));
            assertEquals(current, config.inputDirectory(current));
        }
    }
}
