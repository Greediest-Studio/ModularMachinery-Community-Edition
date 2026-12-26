package com.shiver.mmceu.core.registry;

import static org.junit.Assert.*;

import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import net.minecraft.init.Bootstrap;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DedicatedControllerReloadTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void lockedControllersAllowStructureChangesAndRejectMissingOrRemovedVariants() throws Exception {
        Bootstrap.register();
        try (var fixture = new ControllerFixture(1, 1, 0)) {
            var compiler = new RegistrySnapshotCompiler(fixture.types, new AdapterRegistry(), 1);
            var loader = new ParallelJsonDefinitionLoader(fixture.types, 1);
            var ids = Set.of(
                    NamespaceAliases.parse("press_controller"), NamespaceAliases.parse("press_factory_controller"));
            Path dir = folder.newFolder("machinery").toPath();
            Path file = dir.resolve("press.json");
            String dual = "{'registryname':'press','has-factory':true,'parts':[{'x':1,'elements':'minecraft:stone'}]}"
                    .replace('\'', '"');
            Files.writeString(file, dual);
            var live = compiler.compile(loader.loadMachinery(dir));
            assertTrue(live.report.diagnostics.toString(), live.report.valid());
            assertEquals(1, live.machines.size());
            assertTrue(ReloadCoordinator.checkControllers(null, live, ids).valid());
            Files.writeString(file, dual.replace("stone", "glass"));
            assertTrue(ReloadCoordinator.checkControllers(live, compiler.compile(loader.loadMachinery(dir)), ids)
                    .valid());
            for (var invalid :
                    new String[] {dual.replace("true", "false"), dual.replace("has-factory", "factory-only")}) {
                Files.writeString(file, invalid);
                var changed = compiler.compile(loader.loadMachinery(dir));
                assertTrue(changed.report.valid());
                assertFalse(
                        ReloadCoordinator.checkControllers(live, changed, ids).valid());
            }
            Files.writeString(file, dual.replace("press", "late"));
            var late = ReloadCoordinator.checkControllers(null, compiler.compile(loader.loadMachinery(dir)), ids);
            assertFalse(late.valid());
            assertTrue(late.diagnostics.toString().contains("late_controller"));
            assertTrue(late.diagnostics.toString().contains("restart"));
        }
    }
}
