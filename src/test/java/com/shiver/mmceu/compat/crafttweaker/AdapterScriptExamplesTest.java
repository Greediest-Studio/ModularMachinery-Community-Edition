package com.shiver.mmceu.compat.crafttweaker;

import static org.junit.Assert.*;

import com.shiver.mmceu.compat.crafttweaker.builder.*;
import crafttweaker.api.item.IIngredient;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.liquid.ILiquidStack;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import net.minecraft.init.Bootstrap;
import org.junit.Test;
import stanhebben.zenscript.ZenModule;
import stanhebben.zenscript.expression.ExpressionCallStatic;
import stanhebben.zenscript.expression.ExpressionString;
import stanhebben.zenscript.impl.GenericCompileEnvironment;
import stanhebben.zenscript.impl.GenericErrorLogger;
import stanhebben.zenscript.impl.GenericRegistry;
import stanhebben.zenscript.type.natives.JavaMethod;

public class AdapterScriptExamplesTest {
    public static IItemStack item(String name) {
        return new crafttweaker.mc1120.item.MCItemStack(
                new net.minecraft.item.ItemStack(net.minecraft.item.Item.getByNameOrId(name)));
    }

    public static ILiquidStack water(String name) {
        return new crafttweaker.mc1120.liquid.MCLiquidStack(
                new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER, 1));
    }

    @Test
    public void examplesCompileAndRegisterThroughZenScript() throws Exception {
        Bootstrap.register();
        for (String name : new String[] {"recipe_adapter_rules", "recipe_parallel_settings", "recipe_jei_tabs"}) {
            var errors = new ByteArrayOutputStream();
            var env = new GenericCompileEnvironment();
            var registry = new GenericRegistry(env, new GenericErrorLogger(new PrintStream(errors)));
            for (Class<?> c : new Class<?>[] {
                IIngredient.class,
                IItemStack.class,
                ILiquidStack.class,
                RecipePrimer.class,
                RecipeBuilder.class,
                RecipeAdapterRule.class,
                RecipeAdapterBuilder.class,
                MachineModifier.class,
                MachineJEICategory.class
            }) registry.registerNativeClass(c);
            registry.registerBracketHandler((global, tokens) -> {
                String key = tokens.stream().map(t -> t.getValue()).collect(java.util.stream.Collectors.joining());
                if (!key.startsWith("minecraft:") && !key.equals("liquid:water")) return null;
                var method = JavaMethod.get(
                        registry.getTypes(),
                        AdapterScriptExamplesTest.class,
                        key.equals("liquid:water") ? "water" : "item",
                        String.class);
                return pos -> new ExpressionCallStatic(pos, global, method, new ExpressionString(pos, key));
            });
            String script = new String(Files.readAllBytes(Paths.get("scripts", name + ".zs")), StandardCharsets.UTF_8);
            var bridge = CraftTweakerIRBridge.GLOBAL;
            bridge.beginReload();
            try {
                bridge.clearForReload();
                var module = ZenModule.compileScriptString(
                        script, name + ".zs", env, getClass().getClassLoader());
                assertEquals(name, "", errors.toString("UTF-8"));
                module.getMain().run();
                var snapshot = bridge.snapshot();
                assertTrue(snapshot.report.diagnostics.toString(), snapshot.report.valid());
                assertEquals(name, name.equals("recipe_jei_tabs") ? 4 : 1, snapshot.adapters.size());
            } finally {
                bridge.abortReload();
            }
        }
    }
}
