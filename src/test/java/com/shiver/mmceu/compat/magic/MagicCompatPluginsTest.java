package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.adapter.AspectResourceType;
import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.*;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class MagicCompatPluginsTest {
    private static final List<String> MODS = Arrays.asList("astralsorcery", "bloodmagic", "botania", "thaumcraft",
            "naturesaura", "extrautils2", "thaumicaugmentation");
    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final HatchRegistry hatches = new HatchRegistry();

    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    @Test public void missingModsDoNotEvenRequestAPluginClass() {
        Set<String> checked = new HashSet<>();
        ClassLoader spy = new ClassLoader() {
            @Override public Class<?> loadClass(String name) { throw new AssertionError("Unexpected loading " + name); }
        };
        CompatPluginManager plugins = new CompatPluginManager(id -> { checked.add(id); return false; }, spy).registerDefaults();
        plugins.load(types, hatches);
        assertTrue(checked.containsAll(MODS));
        assertTrue(checked.containsAll(Arrays.asList("theoneprobe", "fluxnetworks", "redstoneflux")));
        assertFalse(checked.contains("gregtech"));
        assertTrue(plugins.failures().isEmpty());
        assertTrue(plugins.active().isEmpty());
        assertEquals(0, types.size() + hatches.size());
    }

    private void load() {
        CompatPluginManager plugins = new CompatPluginManager(MODS::contains).registerDefaults();
        plugins.load(types, hatches);
        plugins.load(types, hatches);
        assertTrue(plugins.failures().toString(), plugins.failures().isEmpty());
        assertEquals(new HashSet<>(MODS), plugins.active().keySet());
    }

    @Test public void sevenIndependentPluginsTenResourcesAndEighteenHatches() throws Exception {
        try (Stream<Path> files = Files.walk(Paths.get("src/main/java/com/shiver/mmceu/compat/magic"))) {
            long n = files.filter(p -> p.toString().endsWith(".java")).count();
            assertTrue("magic source files " + n, n > 0 && n <= 20);
        }
        String[] groups = {"starlight constellation", "life_essence will", "mana", "aspect", "aura", "grid_power rainbow", "impetus"};
        load();
        assertEquals(10, types.size());
        assertEquals(18, hatches.size());
        for (int i = 0; i < groups.length; i++) {
            ResourceTypeRegistry isolated = new ResourceTypeRegistry();
            CompatPluginManager manager = new CompatPluginManager(MODS.get(i)::equals).registerDefaults();
            manager.load(isolated, new HatchRegistry());
            assertTrue(manager.failures().toString(), manager.failures().isEmpty());
            assertEquals(1, manager.active().size());
            String[] ids = groups[i].split(" ");
            assertEquals(ids.length, isolated.size());
            for (String id : ids) {
                ResourceLocation name = new ResourceLocation("mmceu", id);
                ResourceType<?, ?, ?> type = types.getById(name);
                assertSame(type, isolated.getById(name));
                assertNotNull(type.topFormatter());
                assertNotNull(type.jeiRenderer());
                assertTrue(hatches.getById(id + "_input").resources().contains(type));
                if (!id.equals("rainbow") && !id.equals("constellation"))
                    assertTrue(hatches.getById(id + "_output").resources().contains(type));
            }
        }
        assertSame(AspectResourceType.INSTANCE, types.getById(new ResourceLocation("mmceu:aspect")));
    }

    @Test public void everySpecAttachesToARealHatchAndSuppliesProbeInformation() {
        load();
        TopSectionChain chain = TopSectionChain.defaults();
        hatches.all().forEach(spec -> {
            TileHatch hatch = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
            List<String> lines = new ArrayList<>();
            chain.appendHatch(hatch, new TopContext(false, false, false), lines::add);
            assertTrue(spec.id() + " " + lines, lines.size() >= 2);
            assertTrue(lines.get(1), lines.get(1).startsWith(spec.resource().id().getPath()));
        });
    }

    @Test public void twentyExpansionsAreExecutableThroughTheRegisteredTypes() {
        load();
        RecipePrimer p = RecipeBuilder.newBuilder("arcane", "mmceu:test", 2).setParallelized(true).setMaxParallelism(4);
        MagicPrimer.addAuraInput(p, "naturesaura:overworld", 1);
        MagicPrimer.addAuraOutput(p, "overworld", 2);
        MagicPrimer.addAuraInput(p, "nether", 3, 20, 1);
        MagicPrimer.addAuraOutput(p, "nether", 4, 20, 1);
        MagicPrimer.addConstellationInput(p, "armara");
        MagicPrimer.addGridPowerInput(p, 6);
        MagicPrimer.addGridPowerOutput(p, 7);
        MagicPrimer.addRainbowInput(p);
        MagicPrimer.addLifeEssenceInput(p, 9, false);
        MagicPrimer.addLifeEssenceOutput(p, 10, false);
        MagicPrimer.addStarlightInput(p, 11.5f);
        MagicPrimer.addStarlightOutput(p, 12.5f);
        MagicPrimer.addWillInput(p, "raw", 13);
        MagicPrimer.addWillOutput(p, "raw", 14);
        MagicPrimer.addWillInput(p, "raw", 15, 0, 40);
        MagicPrimer.addWillOutput(p, "raw", 16, 0, 40);
        MagicPrimer.addManaInput(p, 17, false);
        MagicPrimer.addManaOutput(p, 18, false);
        MagicPrimer.addImpetusInput(p, 19);
        MagicPrimer.addImpetusOutput(p, 20);
        String[] expected = ("aura aura aura aura constellation grid_power grid_power rainbow life_essence life_essence "
                + "starlight starlight will will will will mana mana impetus impetus").split(" ");
        RecipeDefinitionIR ir = p.definition();
        assertEquals(20, ir.requirements.size());
        for (int i = 0; i < expected.length; i++) {
            RecipeRequirement<?, ?, ?> r = ir.requirements.get(i);
            assertSame("line " + i, types.getById(new ResourceLocation("mmceu", expected[i])), r.type);
        }
        CompiledRecipeBook book = new CompiledRecipeBook(types, ir.machineId, Collections.singletonList(ir.compile(types)));
        RecipeInventory.Builder inventory = new RecipeInventory.Builder(types);
        Map<String, MagicBuffer> in = new HashMap<>(), out = new HashMap<>();
        for (String id : new HashSet<>(Arrays.asList(expected))) {
            MagicResourceType type = MagicResourceType.of(id);
            in.put(id, new MagicBuffer(type, 100000000));
            inventory.add(type, HatchRole.INPUT, "", 0, in.get(id));
            if (!type.detector) {
                out.put(id, new MagicBuffer(type, 100000000));
                inventory.add(type, HatchRole.OUTPUT, "", 0, out.get(id));
            }
        }
        for (String key : Arrays.asList("grid_power", "life_essence", "mana", "impetus"))
            in.get(key).fill("", 100, false);
        in.get("aura").fill("overworld", 10, false);
        in.get("aura").fill("nether", 10, false);
        in.get("will").fill("default", 35, false);
        in.get("starlight").fill("", 23000000, false);
        in.get("constellation").detect(Collections.singleton("constellation.armara"));
        RecipeInventory inv = inventory.build();
        RecipeQuery query = new RecipeQuery(inv, 0, 0, new ModifierLedger(types.size(), () -> {}).resolved(),
                4, false, ConditionContext.EMPTY);
        assertNull(book.find(query, null));
        in.get("rainbow").detect(Collections.singleton(""));
        ParallelRecipeSolver.Match match = book.find(query, null);
        assertNotNull(match);
        assertEquals(1, match.parallel);
        RecipeExecution execution = match.execution();
        assertTrue(execution.start());
        assertTrue(execution.finish(inv));
        assertEquals(7, in.get("will").stored("raw"));
        assertEquals(30, out.get("will").stored("raw"));
        assertEquals(1, in.get("rainbow").amount());
        assertEquals(11500000, in.get("starlight").amount());
        assertEquals(12500000, out.get("starlight").amount());
        assertEquals(4, out.get("aura").stored("nether"));
    }

    @Test public void boundedParallelReservationsRollbackAndPersist() {
        MagicResourceType aura = MagicResourceType.of("aura");
        MagicBuffer b = new MagicBuffer(aura, 100);
        b.fill("overworld", 19, false);
        MagicResourceType.Cost c = aura.cost("naturesaura:overworld", 3, 5, 26);
        com.shiver.mmceu.api.resource.ResourceLedgerView<String, MagicResourceType.Cost> ledger = aura.createLedgerView();
        aura.accumulateIntoLedger(b, ledger);
        assertEquals(4, aura.computeMaxInputParallel(c, 16, ledger));
        assertEquals(2, aura.computeMaxOutputParallel(c, 16, Collections.singletonList(b)));
        TransactionLog tx = new TransactionLog();
        assertTrue(aura.reserveInput(c, 4, Collections.singletonList(b), tx));
        assertFalse(aura.reserveInput(c, 1, Collections.singletonList(b), tx));
        assertEquals(19, b.amount());
        MagicBuffer second = new MagicBuffer(aura, 100);
        second.fill("overworld", 7, false);
        aura.accumulateIntoLedger(second, ledger);
        assertEquals(5, aura.computeMaxInputParallel(c, 16, ledger));
        assertFalse(ledger.tryDeduct(c, 6));
        assertTrue(ledger.tryDeduct(c, 5));
        assertEquals(11, ledger.available("overworld"));
        TransactionLog committed = new TransactionLog();
        assertTrue(aura.reserveInput(c, 5, Arrays.asList(b, second), committed));
        committed.commit();
        assertEquals(5, b.amount());
        assertEquals(6, second.amount());
        NBTTagCompound data = new NBTTagCompound();
        MagicBuffer.CODEC.write(b, data);
        MagicBuffer restored = new MagicBuffer(aura, 100);
        MagicBuffer.CODEC.read(restored, data);
        assertEquals(b.balances(), restored.balances());
    }
}
