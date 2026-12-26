package com.shiver.mmceu.core.config;

import static org.junit.Assert.*;

import com.shiver.mmceu.core.command.*;
import com.shiver.mmceu.core.network.PktStructureDiagnostic;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.MachineDefinitionIR;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

public class ConfigAndCommandsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void independentFileRoundTripAndBounds() throws Exception {
        File path = new File(folder.newFolder("mmceu"), "mmceu.cfg");
        MMCEUConfig original = MMCEUConfig.current;
        MMCEUConfig config = new MMCEUConfig(path);
        assertEquals(1_048_576, config.runtime.structureCellsPerTick);
        assertFalse(config.server.enableDurationMultiplier);
        assertTrue(config.server.needAllBlocks);
        assertFalse(config.server.enableSecuritySystem);
        config.server.needAllBlocks = false;
        config.server.enableSecuritySystem = true;
        config.client.energyUnit = MMCEUConfig.EnergyUnit.GT_EU;
        config.client.ic2Tooltip = false;
        config.server.enableDurationMultiplier = true;
        config.server.perfTopN = 500;
        config.runtime.workers = -1;
        config.runtime.commitBudgetNanos = 2500000;
        config.runtime.reloadPolicy = ReloadPolicy.SAFE_CANCEL;
        config.runtime.assemblyBlocksPerTick = 256;
        config.runtime.structureCellsPerTick = 777;
        config.client.lod0Distance = 128;
        config.client.lod1Distance = 96;
        config.client.lod1Hz = 100;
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
        assertTrue(copy.server.enableDurationMultiplier);
        assertFalse(copy.server.needAllBlocks);
        assertTrue(copy.server.enableSecuritySystem);
        assertEquals(MMCEUConfig.EnergyUnit.GT_EU, copy.client.energyUnit);
        assertEquals(100L, copy.client.energyUnit.display(400L));
        assertEquals(400L, MMCEUConfig.EnergyUnit.RF.display(400L));
        assertFalse(copy.client.showEnergy(MMCEUConfig.EnergyUnit.IC2_EU));
        assertTrue(copy.client.showEnergy(MMCEUConfig.EnergyUnit.GT_EU));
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
    }

    @Test
    public void invalidFileValuesClampToSafeDefaults() throws Exception {
        File path = folder.newFile("mmceu.cfg");
        Files.write(
                path.toPath(),
                Arrays.asList("runtime {", " I:workers=-5", " S:reloadPolicy=unknown", "}"),
                StandardCharsets.UTF_8);
        MMCEUConfig loaded = new MMCEUConfig(path);
        assertEquals(1, loaded.runtime.workers);
        assertEquals(ReloadPolicy.MIGRATE_IF_COMPATIBLE, loaded.runtime.reloadPolicy);
    }

    @Test
    public void perfOrdersByMeanAndTruncatesAtTopN() {
        try (ControllerFixture f = new ControllerFixture(3, 1, 6)) {
            TileController a = f.attach(0, new ControllerFixture.Driver());
            TileController b = f.attach(1, new ControllerFixture.Driver());
            TileController c = f.attach(2, new ControllerFixture.Driver());
            a.metrics().recordActive(1000);
            b.metrics().recordActive(5000);
            b.metrics().recordActive(12000);
            c.metrics().recordActive(9000);
            List<net.minecraft.util.text.TextComponentTranslation> lines =
                    CommandPerf.reportMessages(f.scheduler.stats(), Arrays.asList(a, b, c), 2);
            assertEquals(3, lines.size());
            assertEquals("command.mmceu.perf.summary", lines.get(0).getKey());
            assertEquals("command.mmceu.perf.entry", lines.get(1).getKey());
            assertEquals(128, lines.get(1).getFormatArgs()[2]);
            assertEquals("9.00", lines.get(1).getFormatArgs()[5]);
            assertEquals("command.mmceu.perf.entry", lines.get(2).getKey());
            assertEquals(64, lines.get(2).getFormatArgs()[2]);
            assertEquals("8.50", lines.get(2).getFormatArgs()[5]);
        }
    }

    @Test
    public void diagnosisCoalescesRequestsAndRepliesAfterFullScan() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new ControllerFixture.Driver());
            f.form();
            f.broken = true;
            AtomicReference<PktStructureDiagnostic> result = new AtomicReference<>();
            UUID player = UUID.randomUUID();
            assertTrue(CommandDiagnose.request(tile, f.validator, player, p -> fail("superseded")));
            assertTrue(CommandDiagnose.request(tile, f.validator, player, result::set));
            assertNull(result.get());
            assertTrue(f.validator.tick(f) > 0);
            PktStructureDiagnostic packet = result.get();
            assertNotNull(packet);
            assertEquals(tile.getPos(), packet.controllerPos());
            assertEquals(tile.machineId(), packet.machineId());
            assertEquals(1, packet.diagnostic().totalFaults);
            assertEquals(2, packet.diagnostic().faults.get(0).x);
        }
    }

    @Test
    public void blueprintResolvesLegacyAliasAgainstPublishedSnapshot() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MachineDefinition d = f.definition;
            MachineDefinitionIR ir = new MachineDefinitionIR("test", d.meta, d.blueprint, d.behavior, d.visual);
            RegistryHolder holder = new RegistryHolder();
            holder.swap(new RegistrySnapshotCompiler(f.types, new AdapterRegistry(), 1)
                    .compile(new DefinitionIRBundle.Builder().add(ir).build()));
            MachineDefinition found = CommandBlueprint.find(holder, "modularmachinery:test_controller");
            assertNotNull(found);
            assertSame(found, CommandBlueprint.find(holder, "mmceu:test_controller"));
            net.minecraft.util.text.TextComponentTranslation bpMsg = CommandBlueprint.describeMessage(found);
            assertEquals("command.mmceu.blueprint.info", bpMsg.getKey());
            assertEquals(16, bpMsg.getFormatArgs()[4]);
            assertNull(CommandBlueprint.find(holder, "unknown"));
        }
    }

    @Test
    public void handPrintsBlockMetaAndTagAndTreeIncludesShortCommands() {
        ItemStack stack = new ItemStack(Blocks.STONE, 2, 1);
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("tier", 9);
        stack.setTagCompound(data);
        net.minecraft.util.text.TextComponentTranslation blockMsg = CommandHand.formatMessage(stack);
        assertEquals("command.mmceu.hand.block", blockMsg.getKey());
        assertEquals("minecraft:stone", blockMsg.getFormatArgs()[0]);
        assertEquals(1, blockMsg.getFormatArgs()[1]);
        assertEquals(2, blockMsg.getFormatArgs()[2]);
        assertTrue(blockMsg.getFormatArgs()[3].toString().contains("tier:9"));
        assertTrue(blockMsg.getFormatArgs()[4].toString().contains("minecraft:stone"));
        assertEquals(
                "command.mmceu.hand.empty",
                CommandHand.formatMessage(ItemStack.EMPTY).getKey());
        MMCEUCommands tree = new MMCEUCommands(new CommandReload(s -> null));
        for (String name : new String[] {"hand", "perf", "diagnose", "blueprint", "reload"}) {
            assertTrue(tree.getUsage(null).contains(name));
        }
    }
}
