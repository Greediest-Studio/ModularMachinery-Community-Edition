package com.shiver.mmceu.compat.magic;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType;
import com.shiver.mmceu.compat.magic.bloodmagic.MeteorResourceType;
import com.shiver.mmceu.compat.magic.naturesaura.AuraResourceType;
import com.shiver.mmceu.compat.magic.naturesaura.NaturesAuraPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.loader.RecipeDefinitionIR;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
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
    private static final List<String> MODS =
            Arrays.asList("astralsorcery", "bloodmagic", "botania", "thaumcraft", "naturesaura", "thaumicaugmentation");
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
        assertFalse(checked.contains("extrautils2"));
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
                                || name.startsWith("hellfirepvp.astralsorcery.")
                                || name.startsWith("thecodex6824.thaumicaugmentation.")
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
                    "api.hatch.HatchSpec",
                    "hatch.BlockHatch",
                    "hatch.TileHatch",
                    "hatch.TileHatchTickable",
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
    public void sixIndependentPluginsTenResourcesAndTwentyHatches() throws Exception {
        String[] groups = {"starlight", "life_essence will meteor", "mana", "aspect vis flux", "aura", "impetus"};
        load();
        assertEquals(10, types.size());
        assertEquals(20, hatches.size());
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
                if ("starlight".equals(id)) {
                    assertTrue(hatches.getById("starlight_input_basic").resources().contains(type));
                    assertTrue(hatches.getById("starlight_input_trait").resources().contains(type));
                    assertTrue(hatches.getById("starlight_input_brilliant").resources().contains(type));
                } else if ("meteor".equals(id)) {
                    assertTrue(hatches.getById("meteor_output").resources().contains(type));
                } else {
                    assertTrue(hatches.getById(id + "_input").resources().contains(type));
                    assertTrue(hatches.getById(id + "_output").resources().contains(type));
                }
            }
        }
        assertSame(AspectResourceType.INSTANCE, types.getById(new ResourceLocation("mmceu:aspect")));
        assertSame(AuraResourceType.INSTANCE, types.getById(new ResourceLocation("mmceu:aura")));
        assertSame(StarlightResourceType.INSTANCE, types.getById(new ResourceLocation("mmceu:starlight")));
        assertSame(MeteorResourceType.INSTANCE, types.getById(new ResourceLocation("mmceu:meteor")));
        assertSame(CompatResourceTypes.WILL, types.getById(new ResourceLocation("mmceu:will")));
        assertSame(CompatResourceTypes.VIS, types.getById(new ResourceLocation("mmceu:vis")));
        assertSame(CompatResourceTypes.FLUX, types.getById(new ResourceLocation("mmceu:flux")));
    }

    @Test
    public void everySpecAttachesToARealHatchAndSuppliesProbeInformation() {
        load();
        TopSectionChain chain = TopSectionChain.defaults();
        hatches.all().forEach(spec -> {
            TileHatch hatch = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
            List<String> lines = new ArrayList<>();
            var context = new TopContext(false, false, false, null, "thaumcraft"::equals);
            chain.appendHatch(hatch, context, lines::add);
            if (spec.resource() == AspectResourceType.INSTANCE) {
                assertTrue(lines.toString(), lines.isEmpty());
                hatch.findStorageHandler(thaumcraft.api.aspects.AspectList.class)
                        .add(thaumcraft.api.aspects.Aspect.FIRE, 5);
                chain.appendHatch(hatch, context, lines::add);
                assertEquals(java.util.Collections.singletonList("{*tc.aspect.ignis*} ×5"), lines);
            } else if (spec.resource() == AuraResourceType.INSTANCE) {
                assertEquals(
                        Collections.singletonList("{*jei.mmceu.aura*} 0/" + NaturesAuraPlugin.MAX_AURA), lines);
            } else if (spec.resource() == StarlightResourceType.INSTANCE) {
                var handler = hatch.findStorageHandler(StarlightResourceType.Handler.class);
                assertEquals(
                        Collections.singletonList("{*jei.mmceu.starlight*} 0/" + handler.maxStarlight()), lines);
            } else if (spec.resource() == MeteorResourceType.INSTANCE
                    || spec.resource() instanceof MultiChunkResourceType) {
                assertFalse(spec.id().toString(), lines.isEmpty());
                assertTrue(spec.id() + ": " + lines, lines.get(0).startsWith("{*top.mmceu.next_refresh*}"));
            } else {
                MagicResourceType type = (MagicResourceType) spec.resource();
                String label = "{*jei.mmceu." + type.id().getPath() + "*} ";
                var buffer = hatch.findStorageHandler(MagicBuffer.class);
                assertEquals(
                        java.util.Collections.singletonList(label + "0/" + type.format(buffer.capacity())),
                        lines);
                lines.clear();
                if ("life_essence".equals(type.id().getPath())) {
                    assertEquals(0L, buffer.capacity());
                    assertEquals(0L, buffer.fill("", type.scale, false));
                } else {
                    assertEquals(type.scale, buffer.fill("", type.scale, false));
                }
                chain.appendHatch(hatch, context, lines::add);
                assertEquals(
                        Collections.singletonList(label
                                + ("life_essence".equals(type.id().getPath()) ? "0" : "1")
                                + "/" + type.format(buffer.capacity())),
                        lines);
            }
        });
    }

    @Test
    public void magicExpansionsAreExecutableThroughTheRegisteredTypes() throws Exception {
        load();
        RecipePrimer p = RecipeBuilder.newBuilder("arcane", "mmceu:test", 2)
                .setParallelized(true)
                .setMaxParallelism(4);
        MagicPrimer.addAuraInput(p, 100);
        MagicPrimer.addAuraOutput(p, 50);
        MagicPrimer.addStarlightInput(p, 500, "armara");
        MagicPrimer.addLifeEssenceInput(p, 9, false);
        MagicPrimer.addLifeEssenceOutput(p, 10, false);
        MagicPrimer.addWillInput(p, 0, 10, 0, 100, "raw");
        MagicPrimer.addWillOutput(p, 0, 5, 0, 100, "raw");
        MagicPrimer.addManaInput(p, 17, false);
        MagicPrimer.addManaOutput(p, 18, false);
        MagicPrimer.addImpetusInput(p, 19);
        MagicPrimer.addImpetusOutput(p, 20);
        String[] expected =
                "aura aura starlight life_essence life_essence will will mana mana impetus impetus".split(" ");
        RecipeDefinitionIR ir = p.definition();
        assertEquals(expected.length, ir.requirements.size());
        for (int i = 0; i < expected.length; i++) {
            RecipeRequirement<?, ?, ?> r = ir.requirements.get(i);
            assertSame("line " + i, types.getById(new ResourceLocation("mmceu", expected[i])), r.type);
        }
        CompiledRecipeBook book =
                new CompiledRecipeBook(types, ir.machineId, Collections.singletonList(ir.compile(types)));
        RecipeInventory.Builder inventory = new RecipeInventory.Builder(types);

        // MagicResourceType buffers (life_essence, mana, impetus)
        Map<String, MagicBuffer> in = new HashMap<>(), out = new HashMap<>();
        for (String id : Arrays.asList("life_essence", "mana", "impetus")) {
            MagicResourceType type = MagicResourceType.of(id);
            MagicBuffer inBuf = type.createBuffer(100000000);
            MagicBuffer outBuf = type.createBuffer(100000000);
            inBuf.fill("", 100, false);
            in.put(id, inBuf);
            out.put(id, outBuf);
            inventory.add(type, HatchRole.INPUT, "", 0, inBuf);
            inventory.add(type, HatchRole.OUTPUT, "", 0, outBuf);
        }

        // Gugu Aura buffers
        TileHatch auraInTile = createHatch(hatches.getById("aura_input"));
        TileHatch auraOutTile = createHatch(hatches.getById("aura_output"));
        AuraResourceType.Handler auraIn = auraInTile.findStorageHandler(AuraResourceType.Handler.class);
        AuraResourceType.Handler auraOut = auraOutTile.findStorageHandler(AuraResourceType.Handler.class);
        auraIn.storeBuffered(5000, false);
        inventory.add(AuraResourceType.INSTANCE, HatchRole.INPUT, "", 0, auraIn);
        inventory.add(AuraResourceType.INSTANCE, HatchRole.OUTPUT, "", 0, auraOut);

        // Gugu Starlight buffer
        final String[] starConst = {null};
        final int[] starAmt = {1000};
        StarlightResourceType.Handler starIn = new StarlightResourceType.Handler() {
            private long rev = 1;

            public int starlightStored() {
                return starAmt[0];
            }

            public int maxStarlight() {
                return 2000;
            }

            public String focusedConstellationKey() {
                return starConst[0];
            }

            public void recordRequirement(int required, boolean consuming) {}

            public long amount() {
                return starAmt[0];
            }

            public long capacity() {
                return 2000;
            }

            public String unit() {
                return "starlight";
            }

            public long getRevision() {
                return rev;
            }

            public void setChangeListener(Runnable callback) {}
        };
        inventory.add(StarlightResourceType.INSTANCE, HatchRole.INPUT, "", 0, starIn);

        // Multi-chunk Will backend
        double[] chunkWill = {35.0D};
        MultiChunkResourceType.Backend willBackend = new MultiChunkResourceType.Backend() {
            public Object worldKey() {
                return "test";
            }

            public int centerChunkX() {
                return 0;
            }

            public int centerChunkZ() {
                return 0;
            }

            public Iterable<String> variants() {
                return Collections.singletonList("default");
            }

            public double readChunk(int cx, int cz, String variant) {
                return chunkWill[0];
            }

            public double drainChunk(int cx, int cz, String variant, double amount) {
                double d = Math.min(chunkWill[0], amount);
                chunkWill[0] -= d;
                return d;
            }

            public double addChunk(int cx, int cz, String variant, double amount, double maxPerChunk) {
                double a = Math.min(amount, Math.max(0.0D, maxPerChunk - chunkWill[0]));
                chunkWill[0] += a;
                return a;
            }
        };
        MultiChunkResourceType.SnapshotBuffer willIn = new MultiChunkResourceType.SnapshotBuffer(CompatResourceTypes.WILL);
        MultiChunkResourceType.SnapshotBuffer willOut = new MultiChunkResourceType.SnapshotBuffer(CompatResourceTypes.WILL);
        willIn.attach(willBackend);
        willOut.attach(willBackend);
        willIn.refresh();
        willOut.refresh();
        inventory.add(CompatResourceTypes.WILL, HatchRole.INPUT, "", 0, willIn);
        inventory.add(CompatResourceTypes.WILL, HatchRole.OUTPUT, "", 0, willOut);

        RecipeInventory inv = inventory.build();
        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(types.size(), () -> {}).resolved(), 4, false, ConditionContext.EMPTY);
        assertNull(book.find(query, null));
        starConst[0] = "armara";
        ParallelRecipeSolver.Match match = book.find(query, null);
        assertNotNull(match);
        assertEquals(3, match.parallel);
        RecipeExecution execution = match.execution();
        assertTrue(execution.start());
        assertEquals(5.0D, chunkWill[0], 1.0E-6D);
        assertTrue(execution.finish(inv));
        assertEquals(20.0D, chunkWill[0], 1.0E-6D);
        assertEquals(30, out.get("life_essence").stored(""));
        assertEquals(54, out.get("mana").stored(""));
        assertEquals(60, out.get("impetus").stored(""));
    }

    @Test
    public void boundedParallelReservationsRollbackAndPersist() {
        MagicResourceType aura = MagicResourceType.of("aura");
        StoredMagicBuffer b = new StoredMagicBuffer(aura, 100);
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
        StoredMagicBuffer second = new StoredMagicBuffer(aura, 100);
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
        StoredMagicBuffer restored = new StoredMagicBuffer(aura, 100);
        MagicBuffer.CODEC.read(restored, data);
        assertEquals(b.balances(), restored.balances());
    }

    private static TileHatch createHatch(HatchSpec spec) {
        return spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
    }

    @Test
    public void magicInputGroupsPersistAndOutputsRemainUngrouped() {
        load();
        for (String id : "life_essence mana impetus aura aspect will vis flux".split(" ")) {
            HatchSpec spec = hatches.getById(id + "_input");
            TileHatch tile = createHatch(spec);
            GroupInputBehavior group = tile.behavior(GroupInputBehavior.class);
            assertNotNull(id, group);
            group.setGroupId(4);
            group.setIsolated(true);
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            TileHatch restored = createHatch(spec);
            restored.readFromNBT(saved);
            assertEquals(id, 4, restored.behavior(GroupInputBehavior.class).groupId());
            assertTrue(id, restored.behavior(GroupInputBehavior.class).isolated());
            HatchSpec output = hatches.getById(id + "_output");
            if (output != null) {
                assertNull(id, createHatch(output).behavior(GroupInputBehavior.class));
            }
        }
        for (String id : new String[] {"starlight_input_basic", "starlight_input_trait", "starlight_input_brilliant"}) {
            assertNotNull(id, createHatch(hatches.getById(id)).behavior(GroupInputBehavior.class));
        }
        assertNull(createHatch(hatches.getById("meteor_output")).behavior(GroupInputBehavior.class));
    }

    @Test
    public void aspectInventoryOnlyAdvancesWhenContentsChangeIncludingBulkReplacement() {
        load();
        TileAspectHatch hatch = new TileAspectHatch(hatches.getById("aspect_input"));
        var tank = hatch.aspectList();
        var inventory = new RecipeInventory.Builder(types)
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, tank)
                .build();
        long version = inventory.refresh();
        assertEquals(version, inventory.refresh());
        tank.add(Aspect.FIRE, 7);
        assertEquals(++version, inventory.refresh());
        assertFalse(tank.reduce(Aspect.FIRE, 8));
        assertEquals(version, inventory.refresh());
        assertTrue(tank.reduce(Aspect.FIRE, 1));
        assertEquals(++version, inventory.refresh());
        hatch.setAspects(new AspectList().add(Aspect.WATER, 6));
        assertEquals(++version, inventory.refresh());
        hatch.setAspects(null);
        assertEquals(++version, inventory.refresh());
        assertEquals(version, inventory.refresh());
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
        assertEquals(128, pipe.getSuctionAmount(face));
        assertTrue(container.doesContainerAccept(Aspect.FIRE));
        long revision = in.getRevision();
        assertEquals(244, pipe.addEssentia(Aspect.FIRE, 244, face));
        assertEquals(revision + 1, in.getRevision());
        assertEquals(0, container.addToContainer(Aspect.WATER, 10));
        assertEquals(244, container.containerContains(Aspect.FIRE));
        assertEquals(10, container.containerContains(Aspect.WATER));
        assertEquals(0, pipe.takeEssentia(Aspect.FIRE, 1, face));
        assertFalse(container.takeFromContainer(Aspect.FIRE, 1));
        assertSame(Aspect.FIRE, pipe.getEssentiaType(face));
        assertEquals(244, pipe.getEssentiaAmount(face));

        assertTrue(out.isConnectable(face));
        assertTrue(out.canOutputTo(face));
        assertFalse(out.canInputFrom(face));
        assertFalse(out.doesContainerAccept(Aspect.FIRE));
        assertEquals(0, out.getSuctionAmount(face));
        assertEquals(3, out.addToContainer(Aspect.FIRE, 3));
        assertEquals(0, out.addEssentia(Aspect.FIRE, 10, face));
        out.setAspects(in.getAspects());
        AspectList request = new AspectList().add(Aspect.FIRE, 20).add(Aspect.WATER, 11);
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

    @Test
    public void guguAuraHonorsForceDrainAndRollback() {
        AuraResourceType aura = AuraResourceType.INSTANCE;
        int[] worldAura = {1000};
        int[] buf = {300};
        long[] rev = {1};
        AuraResourceType.Handler handler = new AuraResourceType.Handler() {
            public int storedAura() {
                return buf[0];
            }

            public int maxAura() {
                return 500_000;
            }

            public int drainBuffered(int amount, boolean simulate) {
                int moved = Math.min(amount, buf[0]);
                if (!simulate && moved > 0) {
                    buf[0] -= moved;
                    rev[0]++;
                }
                return moved;
            }

            public int storeBuffered(int amount, boolean simulate) {
                int moved = Math.min(amount, maxAura() - buf[0]);
                if (!simulate && moved > 0) {
                    buf[0] += moved;
                    rev[0]++;
                }
                return moved;
            }

            public boolean canForceDrain() {
                return true;
            }

            public void forceDrainWorld(int amount) {
                worldAura[0] -= amount;
            }

            public void forceRestoreWorld(int amount) {
                worldAura[0] += amount;
            }

            public long amount() {
                return buf[0];
            }

            public long capacity() {
                return maxAura();
            }

            public String unit() {
                return "aura";
            }

            public long getRevision() {
                return rev[0];
            }

            public void setChangeListener(Runnable callback) {}
        };

        var ledger = aura.createLedgerView();
        aura.accumulateIntoLedger(handler, ledger);
        assertEquals(1, aura.computeMaxInputParallel(aura.cost(200, false), 5, ledger));
        assertEquals(5, aura.computeMaxInputParallel(aura.cost(200, true), 5, ledger));

        // Non-force rejects > buffered
        assertFalse(aura.reserveInput(aura.cost(500, false), 1, Collections.singletonList(handler), new TransactionLog()));
        // Force drains buffer + world remainder, and rolls back both on downstream failure
        TransactionLog tx = new TransactionLog();
        assertTrue(aura.reserveInput(aura.cost(500, true), 1, Collections.singletonList(handler), tx));
        tx.record(new TransactionLog.Action() {
            public void commit() {
                throw new IllegalStateException("downstream failed");
            }

            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(300, buf[0]);
        assertEquals(1000, worldAura[0]);

        // Successful force commit
        TransactionLog ok = new TransactionLog();
        assertTrue(aura.reserveInput(aura.cost(500, true), 1, Collections.singletonList(handler), ok));
        ok.commit();
        assertEquals(0, buf[0]);
        assertEquals(800, worldAura[0]);
    }

    @Test
    public void guguStarlightChecksConstellationAndThresholdWithoutSpending() {
        StarlightResourceType type = StarlightResourceType.INSTANCE;
        StarlightResourceType.Handler a = new StarlightResourceType.Handler() {
            public int starlightStored() {
                return 2300;
            }

            public int maxStarlight() {
                return 8000;
            }

            public String focusedConstellationKey() {
                return "armara";
            }

            public void recordRequirement(int required, boolean consuming) {}

            public long amount() {
                return 2300;
            }

            public long capacity() {
                return 8000;
            }

            public String unit() {
                return "starlight";
            }

            public long getRevision() {
                return 1L;
            }

            public void setChangeListener(Runnable callback) {}
        };
        var ledger = type.createLedgerView();
        type.accumulateIntoLedger(a, ledger);
        assertEquals(4, type.computeMaxInputParallel(type.cost(2000, "armara"), 4, ledger));
        assertEquals(0, type.computeMaxInputParallel(type.cost(2000, "discidia"), 4, ledger));
        assertEquals(0, type.computeMaxInputParallel(type.cost(2500, null), 4, ledger));
        TransactionLog tx = new TransactionLog();
        assertTrue(type.reserveInput(type.cost(2000, "armara"), 2, Collections.singletonList(a), tx));
        tx.commit();
        assertEquals(2300, a.starlightStored());
    }

    public static final class FailingMagicPlugin extends MagicPlugin {
        static final MagicResourceType.Spec SPEC =
                MagicResourceType.Spec.builder("test_rollback_magic").scale(10).build();

        public FailingMagicPlugin() {
            super("failing_magic", SPEC);
        }

        @Override
        public void registerHatches(HatchRegistry hatches) {
            pair(hatches, "test_rollback_magic", 100, () -> new Exchange() {
                @Override
                protected void exchange(com.shiver.mmceu.api.hatch.HatchContext ctx, boolean input) {}
            });
        }

        @Override
        public void init() {
            throw new IllegalStateException("boom");
        }
    }

    public static final class VirtualEmberPlugin extends MagicPlugin {
        static final MagicResourceType.Spec SPEC = MagicResourceType.Spec.builder("test_virtual_ember")
                .scale(100)
                .mode(MagicResourceType.Mode.STORED)
                .normalizer(k -> k.startsWith("embers:") ? k.substring("embers:".length()) : k)
                .variantLabeler(k -> "ember:" + k)
                .defaultUnaffected(true)
                .build();
        static int tilesRegistered;
        static int clientRegistered;

        public VirtualEmberPlugin() {
            super("virtual_ember", SPEC);
        }

        @Override
        public void registerHatches(HatchRegistry hatches) {
            pair(
                    hatches,
                    "test_virtual_ember",
                    1000,
                    role -> new Exchange() {
                        @Override
                        protected void exchange(com.shiver.mmceu.api.hatch.HatchContext ctx, boolean input) {}
                    },
                    spec -> spec.model("blockvirtualember" + (spec.build().role() == HatchRole.INPUT ? "in" : "out"))
                            .guiFactoryKey("virtual_ember_gui")
                            .maxFilterTarget(4096)
                            .preservesNbtOnDrop(true)
                            .dropNbtTooltip("tooltip.test.ember"));
        }

        @Override
        public void registerTiles(HatchRegistry hatches) {
            tilesRegistered++;
        }

        @Override
        public void registerClient() {
            clientRegistered++;
        }
    }

    @Test
    public void virtualMagicPluginRunsEndToEndWithoutCoreEdits() throws Exception {
        VirtualEmberPlugin.tilesRegistered = 0;
        VirtualEmberPlugin.clientRegistered = 0;
        ResourceTypeRegistry regTypes = new ResourceTypeRegistry();
        HatchRegistry regHatches = new HatchRegistry();
        CompatPluginManager manager = new CompatPluginManager("virtual_ember"::equals)
                .register("virtual_ember", VirtualEmberPlugin.class.getName());
        manager.load(regTypes, regHatches);
        manager.registerTiles(regHatches);
        manager.registerClient();

        assertTrue(manager.failures().toString(), manager.failures().isEmpty());
        assertEquals(1, VirtualEmberPlugin.tilesRegistered);
        assertEquals(1, VirtualEmberPlugin.clientRegistered);

        MagicResourceType ember = MagicResourceType.of(regTypes, "  Test_Virtual_Ember  ");
        assertSame(ember, regTypes.getById(new ResourceLocation("mmceu", "test_virtual_ember")));
        assertTrue(ember.defaultUnaffected());
        // Built-in lookup also normalizes case and whitespace consistently with Spec.Builder
        assertSame(MagicResourceType.of("mana"), MagicResourceType.of("  MANA  "));
        assertTrue(MagicResourceType.isRegistered("  MANA  "));

        HatchSpec inSpec = regHatches.getById("test_virtual_ember_input");
        HatchSpec outSpec = regHatches.getById("test_virtual_ember_output");
        assertNotNull(inSpec);
        assertNotNull(outSpec);
        assertEquals(4096, inSpec.maxFilterTarget());
        assertTrue(inSpec.preservesNbtOnDrop());
        assertEquals("tooltip.test.ember", inSpec.dropNbtTooltipKey());
        assertEquals("virtual_ember_gui", inSpec.guiFactoryKey());
        var binding = com.shiver.mmceu.client.renderer.HatchModelMapper.resolve(inSpec);
        assertEquals("blockvirtualemberin", binding.blockState.getPath());
        assertEquals("normal", binding.blockState.getVariant());

        TileHatch inTile = createHatch(inSpec);
        TileHatch outTile = createHatch(outSpec);
        assertTrue(inTile.preservesNbtOnDrop());
        assertTrue(outTile.preservesNbtOnDrop());
        MagicBuffer inBuf = inTile.findStorageHandler(MagicBuffer.class);
        MagicBuffer outBuf = outTile.findStorageHandler(MagicBuffer.class);
        assertTrue(inBuf instanceof StoredMagicBuffer);
        assertEquals(500, inBuf.fill("embers:core", 500, false));

        // Verify TOP probe output through real hatch
        List<String> probe = new ArrayList<>();
        TopSectionChain.defaults()
                .appendHatch(inTile, new TopContext(false, false, false, null, id -> false), probe::add);
        assertEquals(Collections.singletonList("{*jei.mmceu.test_virtual_ember*} (ember:core) 5/1000"), probe);

        // Execute a real recipe bound to real hatches via RecipePrimer + CompiledRecipeBook
        RecipePrimer primer = RecipeBuilder.newBuilder("ember_test", "mmceu:ember_machine", 2);
        var magicMethod = RecipePrimer.class.getDeclaredMethod(
                "magic",
                MagicResourceType.class,
                String.class,
                double.class,
                int.class,
                int.class,
                HatchRole.class,
                boolean.class);
        magicMethod.setAccessible(true);
        magicMethod.invoke(
                primer, ember, "embers:core", 2.5d, Integer.MIN_VALUE, Integer.MAX_VALUE, HatchRole.INPUT, false);
        magicMethod.invoke(
                primer, ember, "embers:core", 1.25d, Integer.MIN_VALUE, Integer.MAX_VALUE, HatchRole.OUTPUT, false);
        RecipeDefinitionIR ir = primer.definition();
        assertTrue(ir.requirements.get(0).fixedAmount);

        CompiledRecipeBook book =
                new CompiledRecipeBook(regTypes, ir.machineId, Collections.singletonList(ir.compile(regTypes)));
        RecipeInventory inv = new RecipeInventory.Builder(regTypes)
                .add(ember, HatchRole.INPUT, "", 0, inBuf)
                .add(ember, HatchRole.OUTPUT, "", 0, outBuf)
                .build();
        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(regTypes.size(), () -> {}).resolved(), 1, false, ConditionContext.EMPTY);
        ParallelRecipeSolver.Match match = book.find(query, null);
        assertNotNull(match);
        RecipeExecution execution = match.execution();
        assertTrue(execution.start());
        assertTrue(execution.finish(inv));
        assertEquals(250, inBuf.stored("core"));
        assertEquals(125, outBuf.stored("core"));
    }

    @Test
    public void sharedWorldTransactionsIsolateDistinctResourcesAndRespectDebitCeiling() {
        MagicResourceType resA = MagicResourceType.create(MagicResourceType.Spec.builder("test_shared_a")
                .mode(MagicResourceType.Mode.SHARED_WORLD)
                .build());
        MagicResourceType resB = MagicResourceType.create(MagicResourceType.Spec.builder("test_shared_b")
                .mode(MagicResourceType.Mode.SHARED_WORLD)
                .build());

        final Object sameLocation = new Object();
        long[] balA = {100};
        long[] balB = {100};
        SharedWorldMagicBuffer.SharedWorldBackend backendA = new SharedWorldMagicBuffer.SharedWorldBackend() {
            public Object location() {
                return sameLocation;
            }

            public Iterable<String> variants() {
                return Collections.singleton("v");
            }

            public long balance(String key) {
                return balA[0];
            }

            public long move(String key, long delta, boolean execute) {
                if (execute) balA[0] += delta;
                return delta;
            }
        };
        SharedWorldMagicBuffer.SharedWorldBackend backendB = new SharedWorldMagicBuffer.SharedWorldBackend() {
            public Object location() {
                return sameLocation;
            }

            public Iterable<String> variants() {
                return Collections.singleton("v");
            }

            public long balance(String key) {
                return balB[0];
            }

            public long move(String key, long delta, boolean execute) {
                if (execute) balB[0] += delta;
                return delta;
            }
        };

        SharedWorldMagicBuffer bufA = (SharedWorldMagicBuffer) resA.createBuffer(1000);
        SharedWorldMagicBuffer bufB = (SharedWorldMagicBuffer) resB.createBuffer(1000);
        bufA.attach(backendA);
        bufB.attach(backendB);
        bufA.sample();
        bufB.sample();

        TransactionLog tx = new TransactionLog();
        assertTrue(resA.reserveInput(
                resA.cost("v", 10, Integer.MIN_VALUE, Integer.MAX_VALUE), 1, Collections.singletonList(bufA), tx));
        assertTrue(resB.reserveInput(
                resB.cost("v", 20, Integer.MIN_VALUE, Integer.MAX_VALUE), 1, Collections.singletonList(bufB), tx));
        tx.commit();
        assertEquals(90, balA[0]);
        assertEquals(80, balB[0]);

        // enforceCeilingOnDebit=true by default: balance 90, debit 5, ceiling 10 -> must reject in both ledger and
        // reserveInput
        MagicResourceType.Cost capped = resA.cost("v", 5, Integer.MIN_VALUE, 10);
        var ledger = resA.createLedgerView();
        resA.accumulateIntoLedger(bufA, ledger);
        assertEquals(0, resA.computeMaxInputParallel(capped, 1, ledger));
        assertFalse(resA.reserveInput(capped, 1, Collections.singletonList(bufA), new TransactionLog()));
    }

    @Test
    public void customMagicNormalizerNonTerminatingScaleAndPulseVariantBehaveCorrectly() {
        // Non-idempotent normalizer must not double-normalize on fill or NBT reload
        MagicResourceType tagged = MagicResourceType.create(MagicResourceType.Spec.builder("test_tagged_norm")
                .normalizer(s -> "tag:" + s)
                .build());
        StoredMagicBuffer buf = (StoredMagicBuffer) tagged.createBuffer(1000);
        assertEquals(50, buf.fill("alpha", 50, false));
        assertEquals(50, buf.fill("alpha", 50, false));
        assertEquals(100, buf.stored("alpha"));
        NBTTagCompound nbt = new NBTTagCompound();
        MagicBuffer.CODEC.write(buf, nbt);
        StoredMagicBuffer restored = (StoredMagicBuffer) tagged.createBuffer(1000);
        MagicBuffer.CODEC.read(restored, nbt);
        assertEquals(100, restored.stored("alpha"));

        // Non-terminating scale (e.g. 3) must format cleanly without ArithmeticException
        MagicResourceType thirds = MagicResourceType.create(
                MagicResourceType.Spec.builder("test_scale_three").scale(3).build());
        assertEquals("0.333333", thirds.format(1));
        assertEquals("1", thirds.format(3));

        // Pulse mode must preserve output variant instead of forcing ""
        MagicResourceType pulseType = MagicResourceType.create(MagicResourceType.Spec.builder("test_color_pulse")
                .mode(MagicResourceType.Mode.PULSE)
                .build());
        PulseMagicBuffer pulse = (PulseMagicBuffer) pulseType.createBuffer(1000);
        TransactionLog tx = new TransactionLog();
        assertTrue(pulseType.reserveOutput(
                pulseType.cost("blue", 42, Integer.MIN_VALUE, Integer.MAX_VALUE),
                1,
                Collections.singletonList(pulse),
                tx));
        tx.commit();
        assertEquals(42, pulse.stored("blue"));
        assertEquals(0, pulse.stored(""));
    }

    @Test
    public void freshClassLoaderGlobalRegistryCommitsCustomMagicAndIsolatesFailedPlugins() throws Exception {
        java.net.URL mainClasses = Paths.get("build/classes/java/main").toUri().toURL();
        java.net.URL testClasses = Paths.get("build/classes/java/test").toUri().toURL();
        try (java.net.URLClassLoader fresh =
                new java.net.URLClassLoader(
                        new java.net.URL[] {mainClasses, testClasses},
                        getClass().getClassLoader()) {
                    @Override
                    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (name.startsWith("com.shiver.mmceu.")) {
                            Class<?> found = findLoadedClass(name);
                            if (found == null) {
                                found = findClass(name);
                            }
                            if (resolve) {
                                resolveClass(found);
                            }
                            return found;
                        }
                        return super.loadClass(name, resolve);
                    }
                }) {
            Class<?> managerCls = Class.forName("com.shiver.mmceu.compat.CompatPluginManager", true, fresh);
            Class<?> typesCls = Class.forName("com.shiver.mmceu.core.registry.ResourceTypeRegistry", true, fresh);
            Class<?> hatchesCls = Class.forName("com.shiver.mmceu.hatch.HatchRegistry", true, fresh);
            Object globalTypes = typesCls.getField("GLOBAL").get(null);
            Object regHatches = hatchesCls.getDeclaredConstructor().newInstance();
            java.util.function.Predicate<String> pred =
                    id -> id.equals("failing_magic") || id.equals("virtual_ember") || id.equals("botania");
            Object manager = managerCls
                    .getDeclaredConstructor(java.util.function.Predicate.class, ClassLoader.class)
                    .newInstance(pred, fresh);
            managerCls
                    .getMethod("register", String.class, String.class)
                    .invoke(manager, "failing_magic", FailingMagicPlugin.class.getName());
            managerCls
                    .getMethod("register", String.class, String.class)
                    .invoke(manager, "virtual_ember", VirtualEmberPlugin.class.getName());
            managerCls
                    .getMethod("register", String.class, String.class)
                    .invoke(manager, "botania", "com.shiver.mmceu.compat.magic.botania.BotaniaPlugin");
            managerCls.getMethod("load", typesCls, hatchesCls).invoke(manager, globalTypes, regHatches);

            Map<?, ?> failures = (Map<?, ?>) managerCls.getMethod("failures").invoke(manager);
            Map<?, ?> active = (Map<?, ?>) managerCls.getMethod("active").invoke(manager);
            assertEquals(1, failures.size());
            assertTrue(failures.containsKey("failing_magic"));
            assertTrue(active.containsKey("virtual_ember"));
            assertTrue(active.containsKey("botania"));

            Class<?> magicTypeCls = Class.forName("com.shiver.mmceu.compat.magic.MagicResourceType", true, fresh);
            var isReg = magicTypeCls.getMethod("isRegistered", String.class);
            var ofMethod = magicTypeCls.getMethod("of", String.class);
            assertTrue((Boolean) isReg.invoke(null, "mana"));
            assertTrue((Boolean) isReg.invoke(null, "will"));
            assertTrue((Boolean) isReg.invoke(null, "starlight"));
            assertFalse((Boolean) isReg.invoke(null, "test_rollback_magic"));
            assertTrue((Boolean) isReg.invoke(null, "  TEST_VIRTUAL_EMBER "));
            assertNotNull(ofMethod.invoke(null, "test_virtual_ember"));
        }
    }

    @Test
    public void reloadingEmptyMagicInvalidatesStoredDetectorAndPulseRevisions() {
        for (String name : Arrays.asList("mana", "constellation", "starlight")) {
            MagicResourceType type = MagicResourceType.of(name);
            MagicBuffer buffer = type.createBuffer(100);
            if (buffer instanceof DetectorMagicBuffer detector) detector.detect(Collections.singleton("test"));
            else buffer.fill("test", 12, false);
            long revision = buffer.getRevision();
            MagicBuffer.CODEC.read(buffer, new NBTTagCompound());
            assertEquals(0, buffer.amount());
            assertTrue(buffer.getRevision() > revision);
            assertTrue(type.tracksInputRevision(buffer));
            assertTrue(type.reusableInputSnapshots());
        }
    }
}
