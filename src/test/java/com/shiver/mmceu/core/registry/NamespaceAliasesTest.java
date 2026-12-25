package com.shiver.mmceu.core.registry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.recipe.loader.*;
import java.nio.file.*;
import net.minecraft.util.ResourceLocation;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class NamespaceAliasesTest {
    @Test
    public void localIdsResolveToTheSameKey() {
        ResourceLocation expected = new ResourceLocation("mmceu", "machines/press");
        for (String prefix : new String[] {"", "mmceu:", "modularmachinery:", "modularmagic:"}) {
            assertEquals(expected, NamespaceAliases.parse(prefix + "machines/press"));
        }
        assertEquals(expected, NamespaceAliases.normalize(new ResourceLocation("modularmagic:machines/press")));
        assertSame(expected, NamespaceAliases.normalize(expected));
    }

    @Test
    public void explicitForeignDomainsArePreserved() {
        for (String id : new String[] {"minecraft:furnace", "mekanism:gas", "other:modularmagic/press"}) {
            ResourceLocation key = new ResourceLocation(id);
            assertEquals(key, NamespaceAliases.parse(id));
            assertSame(key, NamespaceAliases.normalize(key));
        }
    }

    @Test
    public void scriptBuildersResolveBothSidesIndependently() {
        RecipeDefinitionIR recipe = RecipeBuilder.newBuilder("modularmagic:smelt", "modularmachinery:kiln", 20)
                .definition();
        assertEquals("mmceu:smelt", recipe.id.toString());
        assertEquals("mmceu:kiln", recipe.machineId.toString());
        RecipeDefinitionIR adapter =
                RecipeAdapterBuilder.create("kiln", "minecraft:furnace").definition();
        assertEquals(recipe.machineId, adapter.machineId);
        assertEquals("minecraft:furnace", adapter.id.toString());
    }

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void machineJsonAndCtAdaptersAcceptLegacyAndUnqualifiedNames() throws Exception {
        net.minecraft.init.Bootstrap.register();
        Path root = folder.getRoot().toPath();
        Path file = Files.createDirectories(root.resolve("machinery")).resolve("kiln.json");
        String json =
                "{\"registryname\":\"modularmachinery:kiln\",\"parts\":[{\"x\":1,\"elements\":\"minecraft:stone\"}]}";
        Files.write(file, json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        DefinitionIRBundle parsed = new ParallelJsonDefinitionLoader(new ResourceTypeRegistry(), 1).load(root);
        assertEquals(1, parsed.machines.size());
        assertEquals("mmceu:kiln", parsed.machines.get(0).meta.id.toString());

        for (String source : new String[] {"modularmagic:source", "source"}) {
            RecipeDefinitionIR adapter =
                    RecipeAdapterBuilder.create("modularmachinery:kiln", source).definition();
            assertEquals("mmceu:kiln", adapter.machineId.toString());
            assertEquals("mmceu:source", adapter.id.toString());
        }
    }
}
