package com.shiver.mmceu.core.registry;

import com.google.gson.JsonObject;
import hellfirepvp.modularmachinery.common.crafting.adapter.RecipeAdapterAccessor;
import hellfirepvp.modularmachinery.common.integration.crafttweaker.RecipeAdapterBuilder;
import hellfirepvp.modularmachinery.common.integration.crafttweaker.RecipeBuilder;
import hellfirepvp.modularmachinery.common.integration.crafttweaker.RecipePrimer;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class NamespaceAliasesTest {
    @Test
    public void localIdsResolveToTheSameKey() {
        ResourceLocation expected = new ResourceLocation("mmceu", "machines/press");
        for (String prefix : new String[]{"", "mmceu:", "modularmachinery:", "modularmagic:"}) {
            assertEquals(expected, NamespaceAliases.parse(prefix + "machines/press"));
        }
        assertEquals(expected, NamespaceAliases.normalize(new ResourceLocation("modularmagic:machines/press")));
        assertSame(expected, NamespaceAliases.normalize(expected));
    }

    @Test
    public void explicitForeignDomainsArePreserved() {
        for (String id : new String[]{"minecraft:furnace", "mekanism:gas", "other:modularmagic/press"}) {
            ResourceLocation key = new ResourceLocation(id);
            assertEquals(key, NamespaceAliases.parse(id));
            assertSame(key, NamespaceAliases.normalize(key));
        }
    }

    @Test
    public void scriptBuildersResolveBothSidesIndependently() {
        RecipePrimer recipe = RecipeBuilder.newBuilder("modularmagic:smelt", "modularmachinery:kiln", 20);
        assertEquals("mmceu:smelt", recipe.getRecipeRegistryName().toString());
        assertEquals("mmceu:kiln", recipe.getAssociatedMachineName().toString());
        RecipeAdapterBuilder adapter = RecipeAdapterBuilder.create("kiln", "minecraft:furnace");
        assertEquals(recipe.getAssociatedMachineName(), adapter.getAssociatedMachineName());
        assertEquals("minecraft:furnace", adapter.getAdapterParentMachineName().toString());
    }

    @Test
    public void jsonAdaptersAcceptLegacyAndUnqualifiedNames() {
        JsonObject json = new JsonObject();
        json.addProperty("machine", "modularmachinery:kiln");
        json.addProperty("adapter", "modularmagic:source");
        RecipeAdapterAccessor.Deserializer parser = new RecipeAdapterAccessor.Deserializer();
        RecipeAdapterAccessor adapter = parser.deserialize(json, RecipeAdapterAccessor.class, null);
        assertEquals("mmceu:kiln", adapter.getOwningMachine().toString());
        assertEquals("mmceu:source", adapter.getAdapterKey().toString());
        json.addProperty("adapter", "source");
        assertEquals(adapter.getAdapterKey(), parser.deserialize(json, RecipeAdapterAccessor.class, null).getAdapterKey());
    }
}
