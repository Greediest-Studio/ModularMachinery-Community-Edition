package com.shiver.mmceu.compat.magic;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.adapter.AspectResourceType;
import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.compat.magic.tile.TileAspectHatch;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.*;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IAspectContainer;
import thaumcraft.api.aspects.IEssentiaTransport;

public class MagicCompatPluginsTest {
    private static final List<String> MODS = Arrays.asList(
            "astralsorcery",
            "bloodmagic",
            "botania",
            "thaumcraft",
            "naturesaura",
            "extrautils2",
            "thaumicaugmentation");
    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final HatchRegistry hatches = new HatchRegistry();

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void missingModsDoNotEvenRequestAPluginClass() {
        Set<String> checked = new HashSet<>();
        ClassLoader spy = new ClassLoader() {
            @Override
            public Class<?> loadClass(String name) {
                throw new AssertionError("Unexpected loading " + name);
            }
        };
        CompatPluginManager plugins = new CompatPluginManager(
                        id -> {
                            checked.add(id);
                            return false;
                        },
                        spy)
                .registerDefaults();
        plugins.load(types, hatches);
        assertTrue(checked.containsAll(MODS));
        assertTrue(checked.containsAll(Arrays.asList("theoneprobe", "fluxnetworks", "redstoneflux")));
        assertFalse(checked.contains("gregtech"));
        assertTrue(plugins.failures().isEmpty());
        assertTrue(plugins.active().isEmpty());
        assertEquals(0, types.size() + hatches.size());
    }

    @Test
    public void commonEntryPointsLinkWithoutClientOrOptionalApis() throws Exception {
        java.net.URL classes = Paths.get("build/classes/java/main").toUri().toURL();
        try (java.net.URLClassLoader loader =
                new java.net.URLClassLoader(
                        new java.net.URL[] {classes}, getClass().getClassLoader()) {
                    @Override
                    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (name.startsWith("net.minecraft.client.")
                                || name.startsWith("thaumcraft.")
                                || name.startsWith("de.ellpeck.naturesaura.")
                                || name.startsWith("crafttweaker.")
                                || name.startsWith("stanhebben.zenscript.")
                                || name.startsWith("com.shiver.mmceu.client.")
                                || name.startsWith("com.shiver.mmceu.compat.crafttweaker.")
                                || name.startsWith("com.shiver.mmceu.compat.magic.")) {
                            throw new AssertionError("Unexpected dependency " + name);
                        }
                        if (!name.startsWith("com.shiver.mmceu.")) {
                            return super.loadClass(name, resolve);
                        }
                        Class<?> found = findLoadedClass(name);
                        if (found == null) {
                            found = findClass(name);
                        }
                        if (resolve) {
                            resolveClass(found);
                        }
                        return found;
                    }
                }) {
            for (String name : Arrays.asList(
                    "MMCEUMod",
                    "MMCEUCommonProxy",
                    "core.block.ModContent",
                    "hatch.builtin.BuiltinHatches",
                    "hatch.behavior.UpgradeBehavior")) {
                Class<?> entry = Class.forName("com.shiver.mmceu." + name, false, loader);
                entry.getDeclaredFields();
                entry.getDeclaredMethods();
            }
        }
    }

    private void load() {
        CompatPluginManager plugins = new CompatPluginManager(MODS::contains).registerDefaults();
        plugins.load(types, hatches);
        plugins.load(types, hatches);
        assertTrue(plugins.failures().toString(), plugins.failures().isEmpty());
        assertEquals(new HashSet<>(MODS), plugins.active().keySet());
    }

    @Test
    public void sevenIndependentPluginsTenResourcesAndEighteenHatches() throws Exception {
        try (Stream<Path> files = Files.walk(Paths.get("src/main/java/com/shiver/mmceu/compat/magic"))) {
            long n = files.filter(p -> p.toString().endsWith(".java")).count();
            assertTrue("magic source files " + n, n > 0 && n <= 20);
        }
        String[] groups = {
            "starlight constellation", "life_essence will", "mana", "aspect", "aura", "grid_power rainbow", "impetus"
        };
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
                if (!id.equals("rainbow") && !id.equals("constellation")) {
                    assertTrue(hatches.getById(id + "_output").resources().contains(type));
                }
            }
        }
        assertSame(AspectResourceType.INSTANCE, types.getById(new ResourceLocation("mmceu:aspect")));
    }

    @Test
    public void everySpecAttachesToARealHatchAndSuppliesProbeInformation() {
        load();
        TopSectionChain chain = TopSectionChain.defaults();
        hatches.all().forEach(spec -> {
            TileHatch hatch = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
            List<String> lines = new ArrayList<>();
            var context = new TopContext(false, false, false, null, false, false, "thaumcraft"::equals);
            chain.appendHatch(hatch, context, lines::add);
            if (spec.resource() == AspectResourceType.INSTANCE) {
                assertTrue(lines.toString(), lines.isEmpty());
                hatch.findStorageHandler(thaumcraft.api.aspects.AspectList.class)
                        .add(thaumcraft.api.aspects.Aspect.FIRE, 5);
                chain.appendHatch(hatch, context, lines::add);
                assertEquals(java.util.Collections.singletonList("{*tc.aspect.ignis*} ×5"), lines);
            } else {
                MagicResourceType type = (MagicResourceType) spec.resource();
                String label = "{*jei.mmceu." + type.id().getPath() + "*} ";
                var buffer = hatch.findStorageHandler(MagicBuffer.class);
                assertEquals(
                        java.util.Collections.singletonList(label
                                + (type.detector
                                        ? "{*top.mmceu.magic.inactive*}"
                                        : "0/" + type.format(buffer.capacity()))),
                        lines);
                lines.clear();
                if (buffer.live()) {
                    buffer.attach(new MagicBuffer.LiveBackend() {
                        public String variant() {
                            return "naturesaura:overworld";
                        }

                        public long balance() {
                            return 1;
                        }

                        public void change(long delta) {
                            fail("Probe changed world aura");
                        }
                    });
                    buffer.sample();
                    label += "({*top.mmceu.aura.overworld*}) ";
                } else if (type.detector) {
                    buffer.detect(Collections.singleton(""));
                } else if ("life_essence".equals(type.id().getPath())) {
                    assertEquals(0L, buffer.capacity());
                    assertEquals(0L, buffer.fill("", type.scale, false));
                } else {
                    assertEquals(type.scale, buffer.fill("", type.scale, false));
                }
                chain.appendHatch(hatch, context, lines::add);
                assertEquals(
                        Collections.singletonList(label
                                + (type.detector
                                        ? "{*top.mmceu.magic.active*}"
                                        : ("life_essence".equals(type.id().getPath()) ? "0" : "1") + "/"
                                                + type.format(buffer.capacity()))),
                        lines);
            }
        });
    }

    @Test
    public void twentyExpansionsAreExecutableThroughTheRegisteredTypes() {
        load();
        RecipePrimer p = RecipeBuilder.newBuilder("arcane", "mmceu:test", 2)
                .setParallelized(true)
                .setMaxParallelism(4);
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
        String[] expected =
                ("aura aura aura aura constellation grid_power grid_power rainbow life_essence life_essence "
                                + "starlight starlight will will will will mana mana impetus impetus")
                        .split(" ");
        RecipeDefinitionIR ir = p.definition();
        assertEquals(20, ir.requirements.size());
        for (int i = 0; i < expected.length; i++) {
            RecipeRequirement<?, ?, ?> r = ir.requirements.get(i);
            assertSame("line " + i, types.getById(new ResourceLocation("mmceu", expected[i])), r.type);
        }
        CompiledRecipeBook book =
                new CompiledRecipeBook(types, ir.machineId, Collections.singletonList(ir.compile(types)));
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
        for (String key : Arrays.asList("grid_power", "life_essence", "mana", "impetus")) {
            in.get(key).fill("", 100, false);
        }
        in.get("aura").fill("overworld", 10, false);
        in.get("aura").fill("nether", 10, false);
        in.get("will").fill("default", 35, false);
        in.get("starlight").fill("", 23000000, false);
        in.get("constellation").detect(Collections.singleton("constellation.armara"));
        RecipeInventory inv = inventory.build();
        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(types.size(), () -> {}).resolved(), 4, false, ConditionContext.EMPTY);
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

    @Test
    public void boundedParallelReservationsRollbackAndPersist() {
        MagicResourceType aura = MagicResourceType.of("aura");
        MagicBuffer b = new MagicBuffer(aura, 100);
        b.fill("overworld", 19, false);
        MagicResourceType.Cost c = aura.cost("naturesaura:overworld", 3, 5, 26);
        com.shiver.mmceu.api.resource.ResourceLedgerView<String, MagicResourceType.Cost> ledger =
                aura.createLedgerView();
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

    private static TileHatch createHatch(HatchSpec spec) {
        return spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
    }

    @Test
    public void magicInputGroupsAppendAfterTheOriginalStorageAndExchange() {
        load();
        for (String id : "starlight constellation life_essence will mana aura grid_power rainbow impetus".split(" ")) {
            HatchSpec spec = hatches.getById(id + "_input");
            int storageIndex = id.equals("life_essence") ? 1 : 0;
            int groupIndex = storageIndex + 2;
            assertEquals(id, groupIndex + 1, spec.createBehaviors().length);
            assertTrue(id, spec.createBehaviors()[groupIndex] instanceof GroupInputBehavior);
            TileHatch tile = createHatch(spec);
            GroupInputBehavior group = tile.behavior(GroupInputBehavior.class);
            group.setGroupId(4);
            group.setIsolated(true);
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            NBTTagCompound parts = saved.getCompoundTag("Behaviors");
            assertEquals(
                    id, 4, parts.getCompoundTag(Integer.toString(groupIndex)).getInteger("Group"));
            assertTrue(id, parts.hasKey(Integer.toString(storageIndex)));
            parts.removeTag(Integer.toString(groupIndex));
            TileHatch legacy = createHatch(spec);
            legacy.readFromNBT(saved);
            assertEquals(
                    id,
                    spec.defaultGroupId(),
                    legacy.behavior(GroupInputBehavior.class).groupId());
            assertNotNull(id, legacy.findStorageHandler(MagicBuffer.class));
            HatchSpec output = hatches.getById(id + "_output");
            if (output != null) {
                assertNull(createHatch(output).behavior(GroupInputBehavior.class));
            }
        }
    }

    @Test
    public void aspectTubesRespectDirectionCapacityAndAtomicContainerRequests() {
        load();
        TileAspectHatch in = new TileAspectHatch(hatches.getById("aspect_input"));
        TileAspectHatch out = new TileAspectHatch(hatches.getById("aspect_output"));
        IEssentiaTransport pipe = in;
        IAspectContainer container = in;
        EnumFacing face = EnumFacing.WEST;
        assertTrue(pipe.isConnectable(face));
        assertTrue(pipe.canInputFrom(face));
        assertFalse(pipe.canOutputTo(face));
        assertEquals(64, pipe.getSuctionAmount(face));
        assertTrue(container.doesContainerAccept(Aspect.FIRE));
        long revision = in.getRevision();
        assertEquals(244, pipe.addEssentia(Aspect.FIRE, 244, face));
        assertEquals(revision + 1, in.getRevision());
        assertEquals(4, container.addToContainer(Aspect.WATER, 10));
        assertEquals(0, pipe.getSuctionAmount(face));
        assertEquals(0, pipe.addEssentia(Aspect.FIRE, 1, face));
        assertEquals(0, pipe.takeEssentia(Aspect.FIRE, 1, face));
        assertFalse(container.takeFromContainer(Aspect.FIRE, 1));
        assertSame(Aspect.FIRE, pipe.getEssentiaType(face));
        assertEquals(244, pipe.getEssentiaAmount(face));
        assertEquals(revision + 2, in.getRevision());
        container.getAspects().reduce(Aspect.FIRE, 1);
        assertEquals(244, container.containerContains(Aspect.FIRE));

        assertTrue(out.isConnectable(face));
        assertTrue(out.canOutputTo(face));
        assertFalse(out.canInputFrom(face));
        assertFalse(out.doesContainerAccept(Aspect.FIRE));
        assertEquals(0, out.getSuctionAmount(face));
        assertEquals(3, out.addToContainer(Aspect.FIRE, 3));
        assertEquals(0, out.addEssentia(Aspect.FIRE, 10, face));
        out.setAspects(in.getAspects());
        AspectList request = new AspectList().add(Aspect.FIRE, 20).add(Aspect.WATER, 7);
        assertFalse(out.doesContainerContain(request));
        assertFalse(out.takeFromContainer(request));
        assertEquals(244, out.containerContains(Aspect.FIRE));
        request.reduce(Aspect.WATER, 1);
        assertTrue(out.doesContainerContain(request));
        revision = out.getRevision();
        assertTrue(out.takeFromContainer(request));
        assertEquals(revision + 1, out.getRevision());
        assertTrue(out.takeFromContainer(Aspect.FIRE, 10));
        assertEquals(214, out.takeEssentia(Aspect.FIRE, Integer.MAX_VALUE, face));
        assertNull(out.getEssentiaType(face));
        assertEquals(0, out.getEssentiaAmount(face));
        assertEquals(revision + 3, out.getRevision());
    }

    private static final class AuraSource extends NaturesAuraPlugin.AuraSource {
        int raw = 300_001;
        int drains, stores, samples, lastDrain, lastStore;
        int drainLimit = Integer.MAX_VALUE;
        String type = "naturesaura:overworld";

        public String variant() {
            return type;
        }

        int rawBalance() {
            samples++;
            return raw;
        }

        int drainAura(int amount) {
            drains++;
            lastDrain = Math.min(amount, drainLimit);
            raw -= lastDrain;
            return lastDrain;
        }

        int storeAura(int amount) {
            stores++;
            raw += amount;
            return lastStore = amount;
        }
    }

    private static TileHatchTickable auraHatch(HatchRole role, AuraSource source) {
        MagicResourceType aura = MagicResourceType.of("aura");
        HatchSpec spec = HatchSpec.builder("live_aura")
                .role(role)
                .resource(aura)
                .behavior(StorageBehaviors.custom(aura, () -> new MagicBuffer(aura, 1000), MagicBuffer.CODEC))
                .behavior(() -> new NaturesAuraPlugin.Ambient(source))
                .build();
        TileHatchTickable hatch = new TileHatchTickable(spec);
        hatch.setWorld(
                new World(
                        null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false) {
                    @Override
                    protected IChunkProvider createChunkProvider() {
                        return null;
                    }

                    @Override
                    protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
                        return true;
                    }

                    @Override
                    public net.minecraft.block.state.IBlockState getBlockState(net.minecraft.util.math.BlockPos pos) {
                        return net.minecraft.init.Blocks.AIR.getDefaultState();
                    }

                    @Override
                    public void markChunkDirty(
                            net.minecraft.util.math.BlockPos pos, net.minecraft.tileentity.TileEntity tile) {}
                });
        return hatch;
    }

    @Test
    public void idleAuraOnlySamplesAndCommitHonorsNegativeFloorAndRollback() {
        MagicResourceType aura = MagicResourceType.of("aura");
        AuraSource source = new AuraSource();
        TileHatchTickable hatch = auraHatch(HatchRole.INPUT, source);
        MagicBuffer buffer = hatch.findStorageHandler(MagicBuffer.class);
        for (int t = 0; t < 1000; t++) {
            hatch.getWorld().setTotalWorldTime(t);
            hatch.update();
        }
        assertEquals(100, source.samples);
        assertEquals(0, source.drains + source.stores);
        assertEquals(1, buffer.getRevision());
        assertEquals(3, buffer.stored("overworld"));
        NBTTagCompound saved = new NBTTagCompound();
        MagicBuffer.CODEC.write(buffer, saved);
        assertFalse(saved.hasKey("Balances"));
        MagicResourceType.Cost plain = aura.cost("overworld", 1, Integer.MIN_VALUE, Integer.MAX_VALUE);
        MagicResourceType.Cost bounded = aura.cost("overworld", 1, -2, Integer.MAX_VALUE);
        var ledger = aura.createLedgerView();
        aura.accumulateIntoLedger(buffer, ledger);
        assertEquals(3, aura.computeMaxInputParallel(plain, 20, ledger));
        assertEquals(5, aura.computeMaxInputParallel(bounded, 20, ledger));
        MagicResourceType.Cost wide = aura.cost("overworld", 1, -100_000, 100_000);
        assertEquals(21_474, aura.computeMaxInputParallel(wide, 100_000, ledger));
        assertEquals(21_471, aura.computeMaxOutputParallel(wide, 100_000, Collections.singletonList(buffer)));
        var copy = aura.createLedgerView();
        ledger.copyResidualsTo(copy);
        assertTrue(copy.tryDeduct(bounded, 5));
        assertFalse(copy.tryDeduct(bounded, 1));
        List<MagicBuffer> handlers = Collections.singletonList(buffer);
        TransactionLog tx = new TransactionLog();
        assertTrue(aura.reserveInput(bounded, 5, handlers, tx));
        assertEquals(0, source.drains);
        tx.rollback();
        assertEquals(0, source.drains + source.stores);
        tx.clear();
        assertTrue(aura.reserveInput(bounded, 5, handlers, tx));
        tx.commit();
        assertEquals(1, source.drains);
        assertEquals(500_000, source.lastDrain);
        assertEquals(-199_999, source.raw);
        assertEquals(-2, buffer.stored("overworld"));
        tx.clear();
        assertFalse(aura.reserveInput(bounded, 1, handlers, tx));
        source.raw = 100_000;
        buffer.sample();
        tx.clear();
        assertTrue(aura.reserveInput(bounded, 2, handlers, tx));
        tx.record(new TransactionLog.Action() {
            public void commit() {
                throw new IllegalStateException("later resource failed");
            }

            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(100_000, source.raw);
        assertEquals(200_000, source.lastStore);
        assertEquals(1, buffer.stored("overworld"));
        assertEquals(2, source.drains);
        assertEquals(1, source.stores);
        tx.clear();
        assertTrue(aura.reserveInput(bounded, 1, handlers, tx));
        source.raw = -200_000;
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(2, source.drains);
    }

    @Test
    public void liveAuraOutputRejectsWrongTypeAndWritesOnlyAtCommit() {
        MagicResourceType aura = MagicResourceType.of("aura");
        AuraSource source = new AuraSource();
        TileHatchTickable hatch = auraHatch(HatchRole.OUTPUT, source);
        hatch.update();
        MagicBuffer buffer = hatch.findStorageHandler(MagicBuffer.class);
        MagicResourceType.Cost cost = aura.cost("overworld", 2, -2, 9);
        List<MagicBuffer> handlers = Collections.singletonList(buffer);
        assertEquals(3, aura.computeMaxOutputParallel(cost, 100, handlers));
        TransactionLog tx = new TransactionLog();
        assertTrue(aura.reserveOutput(cost, 3, handlers, tx));
        assertEquals(0, source.stores);
        tx.commit();
        assertEquals(600_000, source.lastStore);
        assertEquals(900_001, source.raw);
        assertEquals(1, source.stores);
        source.type = "naturesaura:nether";
        hatch.update();
        assertEquals(9, buffer.stored("nether"));
        assertEquals(0, aura.computeMaxOutputParallel(cost, 1, handlers));
        assertEquals(1, source.stores);
    }

    @Test
    public void partialAuraDebitIsCompensatedInRawUnits() {
        MagicResourceType aura = MagicResourceType.of("aura");
        AuraSource source = new AuraSource();
        source.drainLimit = 51_234;
        TileHatchTickable hatch = auraHatch(HatchRole.INPUT, source);
        hatch.update();
        MagicBuffer buffer = hatch.findStorageHandler(MagicBuffer.class);
        TransactionLog tx = new TransactionLog();
        assertTrue(aura.reserveInput(aura.cost("overworld", 2, 0, 5), 1, Collections.singletonList(buffer), tx));
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(1, source.drains);
        assertEquals(1, source.stores);
        assertEquals(51_234, source.lastStore);
        assertEquals(300_001, source.raw);
        assertEquals(3, buffer.stored("overworld"));
    }
}
