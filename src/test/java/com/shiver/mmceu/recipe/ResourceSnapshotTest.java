package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.magic.LiveMagicBuffer;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.magic.SharedWorldMagicBuffer;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.mekanism.GasResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.machine.component.ModifierLedger;
import java.util.Collections;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

public class ResourceSnapshotTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void gasAndStoredMagicReuseSnapshotsAndDetachedLimitsUntilTheRelevantRevisionChanges() {
        var types = new ResourceTypeRegistry();
        var mana = MagicResourceType.of("mana");
        var gas = new GasResourceType();
        int m = types.register(mana);
        int g = types.register(gas);
        var buffer = mana.createBuffer(100);
        buffer.fill("", 24, false);
        var tank = new FlatGasStorage(1, 100);
        var kind = GasRegistry.register(new Gas("mmceu_snapshot_test", 0x123456));
        tank.fill(kind, 30, true);
        var inv = new RecipeInventory.Builder(types)
                .add(mana, INPUT, "", 0, buffer)
                .add(gas, INPUT, "", 0, tank)
                .build();
        var machine = new ResourceLocation("mmceu:snapshot");
        var recipe = new CompiledRecipe.Builder(machine, new ResourceLocation("mmceu:mana_gas"))
                .add(new RecipeRequirement<>(mana, INPUT, mana.cost("", 4, Integer.MIN_VALUE, Integer.MAX_VALUE)))
                .add(new RecipeRequirement<>(gas, INPUT, new GasRequirementStack(kind, 5)))
                .build(types::ordinalOf);
        var book = new CompiledRecipeBook(types, machine, Collections.singletonList(recipe));
        var modifiers = new ModifierLedger(types.size(), () -> {}).resolved();
        var first = inv.snapshot();
        var limits = new InputLimits(1, 1, 10, 10, inv.revision(), modifiers, inv.identity);
        book.shortlist(first, 0, modifiers, 10, "", Collections.emptyMap(), null, limits);
        assertEquals(6, limits.get(0, 0, 1));
        tank.drain(kind, 10, true);
        inv.refresh();
        var second = inv.snapshot();
        assertSame(first[0][m], second[0][m]);
        assertNotSame(first[0][g], second[0][g]);
        assertEquals(30, first[0][g].available(kind));
        assertEquals(20, second[0][g].available(kind));
        buffer.drain("", 12, false);
        inv.refresh();
        var third = inv.snapshot();
        assertNotSame(second[0][m], third[0][m]);
        assertSame(second[0][g], third[0][g]);
        assertEquals(24, first[0][m].available(""));
        assertEquals(12, third[0][m].available(""));
    }

    @Test
    public void aspectTankReusesDetachedAmountsEvenWhenAnotherResourceChanges() {
        var types = new ResourceTypeRegistry();
        var aspect = AspectResourceType.INSTANCE;
        int a = types.register(aspect);
        var mana = MagicResourceType.of("mana");
        types.register(mana);
        var hatches = new HatchRegistry();
        new ThaumcraftPlugin().registerHatches(hatches);
        var tank = new TileAspectHatch(hatches.getById("aspect_input")).aspectList();
        assertTrue(aspect.tracksInputRevision(tank));
        assertFalse(aspect.tracksInputRevision(new AspectList()));
        tank.add(Aspect.FIRE, 12);
        var buffer = mana.createBuffer(100);
        var inv = new RecipeInventory.Builder(types)
                .add(aspect, INPUT, "", 0, tank)
                .add(mana, INPUT, "", 0, buffer)
                .build();
        var first = inv.snapshot();
        buffer.fill("", 5, false);
        inv.refresh();
        assertSame(first[0][a], inv.snapshot()[0][a]);
        var machine = new ResourceLocation("mmceu:aspect_test");
        var recipe = new CompiledRecipe.Builder(machine, machine)
                .add(new RecipeRequirement<>(aspect, INPUT, new AspectResourceType.Cost(Aspect.FIRE, 3)))
                .build(types::ordinalOf);
        var book = new CompiledRecipeBook(types, machine, Collections.singletonList(recipe));
        var modifiers = new ModifierLedger(types.size(), () -> {}).resolved();
        var limits = new InputLimits(1, 1, 10, 10, inv.revision(), modifiers, inv.identity);
        tank.aspects.put(Aspect.FIRE, 3);
        inv.refresh();
        assertEquals(3, inv.snapshot()[0][a].available(Aspect.FIRE));
        assertEquals(12, first[0][a].available(Aspect.FIRE));
        book.shortlist(first, 0, modifiers, 10, "", Collections.emptyMap(), null, limits);
        assertEquals(4, limits.get(0, 0, 1));
    }

    @Test
    public void liveSnapshotIncludesTheSampledFloorAndInvalidatesOnReattach() {
        class Aura implements LiveMagicBuffer.LiveBackend {
            long floor = 1;

            public String variant() {
                return "overworld";
            }

            public long balance() {
                return 10;
            }

            public long minimumBalance() {
                return floor;
            }

            public void change(long delta) {
                fail();
            }
        }
        var aura = new Aura();
        var types = new ResourceTypeRegistry();
        var type = MagicResourceType.of("aura");
        int ordinal = types.register(type);
        var buffer = (LiveMagicBuffer) type.createBuffer(100);
        buffer.attach(aura);
        buffer.sample();
        assertTrue(type.tracksInputRevision(buffer));
        var inventory = new RecipeInventory.Builder(types)
                .add(type, INPUT, "", 0, buffer)
                .build();
        var first = inventory.snapshot()[0][ordinal];
        buffer.sample();
        inventory.refresh();
        assertSame(first, inventory.snapshot()[0][ordinal]);
        aura.floor = 6;
        buffer.sample();
        inventory.refresh();
        var second = inventory.snapshot()[0][ordinal];
        var cost = type.cost("overworld", 1, 0, 20);
        assertEquals(9, type.computeMaxInputParallel(cost, 10, first));
        assertEquals(4, type.computeMaxInputParallel(cost, 10, second));
        buffer.attach(new Aura());
        inventory.refresh();
        assertTrue(inventory.snapshot()[0][ordinal].isEmpty());
    }

    @Test
    public void sharedWorldSnapshotTracksLocationEvenIfBalancesStayEqual() {
        class Will implements SharedWorldMagicBuffer.SharedWorldBackend {
            int location;
            long amount = 100;

            public Object location() {
                return location;
            }

            public Iterable<String> variants() {
                return Collections.singleton("default");
            }

            public long balance(String key) {
                return amount;
            }

            public long move(String key, long delta, boolean execute) {
                throw new AssertionError();
            }
        }
        var left = new Will();
        var right = new Will();
        var types = new ResourceTypeRegistry();
        var type = MagicResourceType.of("will");
        int ordinal = types.register(type);
        var a = (SharedWorldMagicBuffer) type.createBuffer(100);
        var b = (SharedWorldMagicBuffer) type.createBuffer(100);
        a.attach(left);
        b.attach(right);
        a.sample();
        b.sample();
        assertTrue(type.tracksInputRevision(b));
        var inventory = new RecipeInventory.Builder(types)
                .add(type, INPUT, "", 0, a)
                .add(type, INPUT, "", 0, b)
                .build();
        var first = inventory.snapshot()[0][ordinal];
        assertEquals(100, first.available("default"));
        b.sample();
        inventory.refresh();
        assertSame(first, inventory.snapshot()[0][ordinal]);
        right.location++;
        b.sample();
        inventory.refresh();
        var second = inventory.snapshot()[0][ordinal];
        right.amount = 50;
        b.sample();
        inventory.refresh();
        assertEquals(150, inventory.snapshot()[0][ordinal].available("default"));
        assertEquals(200, second.available("default"));
        assertEquals(100, first.available("default"));
    }
}
