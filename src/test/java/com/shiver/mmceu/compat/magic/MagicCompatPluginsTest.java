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
import com.shiver.mmceu.compat.magic.naturesaura.NaturesAuraPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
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
    public void sixIndependentPluginsEightResourcesAndFifteenHatches() throws Exception {
        String[] groups = {"starlight constellation", "life_essence will", "mana", "aspect", "aura", "impetus"};
        load();
        assertEquals(8, types.size());
        assertEquals(15, hatches.size());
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
                assertTrue(hatches.getById(id + "_input").resources().contains(type));
                if (!id.equals("constellation")) {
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
            var context = new TopContext(false, false, false, null, false, "thaumcraft"::equals);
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
                if (buffer instanceof LiveMagicBuffer liveBuffer) {
                    liveBuffer.attach(new LiveMagicBuffer.LiveBackend() {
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
                    liveBuffer.sample();
                    label += "({*top.mmceu.aura.overworld*}) ";
                } else if (buffer instanceof DetectorMagicBuffer detectorBuffer) {
                    detectorBuffer.detect(Collections.singleton(""));
                } else if ("life_essence".equals(type.id().getPath()) || buffer instanceof SharedWorldMagicBuffer) {
                    if (!(buffer instanceof SharedWorldMagicBuffer)) assertEquals(0L, buffer.capacity());
                    assertEquals(0L, buffer.fill("", type.scale, false));
                } else {
                    assertEquals(type.scale, buffer.fill("", type.scale, false));
                }
                chain.appendHatch(hatch, context, lines::add);
                assertEquals(
                        Collections.singletonList(label
                                + (type.detector
                                        ? "{*top.mmceu.magic.active*}"
                                        : ("life_essence".equals(type.id().getPath())
                                                                || buffer instanceof SharedWorldMagicBuffer
                                                        ? "0"
                                                        : "1")
                                                + "/" + type.format(buffer.capacity()))),
                        lines);
            }
        });
    }

    @Test
    public void seventeenExpansionsAreExecutableThroughTheRegisteredTypes() throws Exception {
        load();
        RecipePrimer p = RecipeBuilder.newBuilder("arcane", "mmceu:test", 2)
                .setParallelized(true)
                .setMaxParallelism(4);
        MagicPrimer.addAuraInput(p, "naturesaura:overworld", 1);
        MagicPrimer.addAuraOutput(p, "overworld", 2);
        MagicPrimer.addAuraInput(p, "nether", 3, 20, 1);
        MagicPrimer.addAuraOutput(p, "nether", 4, 20, 1);
        MagicPrimer.addConstellationInput(p, "armara");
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
        String[] expected = ("aura aura aura aura constellation life_essence life_essence "
                        + "starlight starlight will will will will mana mana impetus impetus")
                .split(" ");
        RecipeDefinitionIR ir = p.definition();
        assertEquals(expected.length, ir.requirements.size());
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
            MagicBuffer inBuf =
                    type.mode() == MagicResourceType.Mode.LIVE || type.mode() == MagicResourceType.Mode.SHARED_WORLD
                            ? new StoredMagicBuffer(type, 100000000)
                            : type.createBuffer(100000000);
            in.put(id, inBuf);
            inventory.add(type, HatchRole.INPUT, "", 0, inBuf);
            if (!type.detector) {
                MagicBuffer outBuf =
                        type.mode() == MagicResourceType.Mode.LIVE || type.mode() == MagicResourceType.Mode.SHARED_WORLD
                                ? new StoredMagicBuffer(type, 100000000)
                                : type.createBuffer(100000000);
                out.put(id, outBuf);
                inventory.add(type, HatchRole.OUTPUT, "", 0, outBuf);
            }
        }
        for (String key : Arrays.asList("life_essence", "mana", "impetus")) {
            in.get(key).fill("", 100, false);
        }
        in.get("aura").fill("overworld", 10, false);
        in.get("aura").fill("nether", 10, false);
        in.get("will").fill("default", 35_000_000, false);
        in.get("starlight").fill("", 23000000, false);
        RecipeInventory inv = inventory.build();
        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(types.size(), () -> {}).resolved(), 4, false, ConditionContext.EMPTY);
        assertNull(book.find(query, null));
        ((DetectorMagicBuffer) in.get("constellation")).detect(Collections.singleton("constellation.armara"));
        ParallelRecipeSolver.Match match = book.find(query, null);
        assertNotNull(match);
        assertEquals(1, match.parallel);
        RecipeExecution execution = match.execution();
        assertTrue(execution.start());
        assertEquals(0L, out.get("starlight").amount());
        var tick = RecipeExecution.class.getDeclaredMethod("bind", RecipeInventory.class);
        tick.setAccessible(true);
        var cost = (com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost) tick.invoke(execution, inv);
        assertEquals("NONE", cost.debit().name());
        assertTrue(execution.finish(inv));
        assertEquals(7_000_000, in.get("will").stored("raw"));
        assertEquals(30_000_000, out.get("will").stored("raw"));
        assertEquals(1, in.get("constellation").amount());
        assertEquals(23000000, in.get("starlight").amount());
        assertEquals(12500000, out.get("starlight").amount());
        assertEquals(4, out.get("aura").stored("nether"));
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
    public void magicInputGroupsAppendAfterTheOriginalStorageAndExchange() {
        load();
        for (String id : "starlight constellation life_essence will mana aura impetus".split(" ")) {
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
            TileHatch restored = createHatch(spec);
            restored.readFromNBT(saved);
            assertEquals(id, 4, restored.behavior(GroupInputBehavior.class).groupId());
            assertTrue(id, restored.behavior(GroupInputBehavior.class).isolated());
            assertNotNull(id, restored.findStorageHandler(MagicBuffer.class));
            parts.removeTag(Integer.toString(groupIndex));
            TileHatch defaults = createHatch(spec);
            defaults.readFromNBT(saved);
            assertEquals(
                    id,
                    spec.defaultGroupId(),
                    defaults.behavior(GroupInputBehavior.class).groupId());
            assertNotNull(id, defaults.findStorageHandler(MagicBuffer.class));
            HatchSpec output = hatches.getById(id + "_output");
            if (output != null) {
                assertNull(createHatch(output).behavior(GroupInputBehavior.class));
            }
        }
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
        assertEquals(32, pipe.getSuctionAmount(face));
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

        @Override
        protected int rawBalance() {
            samples++;
            return raw;
        }

        @Override
        protected int drainAura(int amount) {
            drains++;
            lastDrain = Math.min(amount, drainLimit);
            raw -= lastDrain;
            return lastDrain;
        }

        @Override
        protected int storeAura(int amount) {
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
                .behavior(StorageBehaviors.custom(aura, () -> aura.createBuffer(1000), MagicBuffer.CODEC))
                .behavior(() -> new NaturesAuraPlugin.Ambient(source))
                .build();
        return tickingHatch(spec);
    }

    private static TileHatchTickable tickingHatch(HatchSpec spec) {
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
        LiveMagicBuffer buffer = (LiveMagicBuffer) hatch.findStorageHandler(MagicBuffer.class);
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
        long revision = buffer.getRevision();
        MagicBuffer.CODEC.read(buffer, saved);
        assertTrue(buffer.getRevision() > revision);
        assertTrue(buffer.balances().isEmpty());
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

    @Test
    public void idleWillSamplesOnTheStaggeredExchangeTickAndReusesChunkAddresses() {
        load();
        var hatch = tickingHatch(hatches.getById("will_input"));
        var backend = (SharedWorldMagicBuffer.SharedWorldBackend) hatch.behavior(MagicPlugin.Exchange.class);
        var buffer = (SharedWorldMagicBuffer) hatch.findStorageHandler(MagicBuffer.class);
        hatch.setPos(new BlockPos(3201, 7, -512));
        var address = backend.location();
        hatch.setPos(new BlockPos(3202, 9, -511));
        assertSame(address, backend.location());
        hatch.setPos(new BlockPos(3216, 9, -511));
        assertNotEquals(address, backend.location());
        hatch.setPos(new BlockPos(3201, 7, -512));
        assertEquals(address, backend.location());

        class Probe implements SharedWorldMagicBuffer.SharedWorldBackend {
            int samples;
            List<String> keys = Arrays.asList(" RAW ", "vengeful");

            public Object location() {
                return backend.location();
            }

            public Iterable<String> variants() {
                samples++;
                return keys;
            }

            public long balance(String key) {
                return 1_000_000;
            }

            public long move(String key, long delta, boolean execute) {
                throw new AssertionError();
            }
        }
        var probe = new Probe();
        buffer.attach(probe);
        for (int tick = 0; tick < 1000; tick++) {
            int previous = probe.samples;
            hatch.getWorld().setTotalWorldTime(tick);
            hatch.update();
            assertEquals((tick + hatch.getPos().toLong()) % 10 == 0 ? 1 : 0, probe.samples - previous);
        }
        assertEquals(100, probe.samples);
        assertEquals(1, buffer.getRevision());
        assertEquals(1_000_000, buffer.stored("default"));
        probe.keys = Collections.singletonList("vengeful");
        buffer.sample();
        assertEquals(0, buffer.stored("default"));
        assertEquals(2, buffer.getRevision());
    }

    @Test
    public void willBalancesAreLiveTypedAndRecheckedWithCompensation() {
        MagicResourceType type = MagicResourceType.of("will");
        class WorldWill implements SharedWorldMagicBuffer.SharedWorldBackend {
            long raw = 3_000_000, vengeful = 2_500_000;
            boolean partial;

            public Object location() {
                return this;
            }

            public Iterable<String> variants() {
                return Arrays.asList("default", "vengeful");
            }

            public long balance(String key) {
                return key.equals("default") ? raw : vengeful;
            }

            public long move(String key, long change, boolean execute) {
                if (execute) {
                    if (partial) {
                        change /= 2;
                        partial = false;
                    }
                    if (key.equals("default")) raw += change;
                    else vengeful += change;
                }
                return change;
            }
        }
        WorldWill world = new WorldWill();
        SharedWorldMagicBuffer a = new SharedWorldMagicBuffer(type, 20_000_000);
        SharedWorldMagicBuffer b = new SharedWorldMagicBuffer(type, 20_000_000);
        a.attach(world, Arrays.asList("default", "vengeful"));
        b.attach(world);
        a.sample();
        var published = a.values;
        for (int i = 0; i < 20; i++) {
            a.sample();
            b.sample();
        }
        assertSame(published, a.values);
        assertEquals(1, a.getRevision());
        var ledger = type.createLedgerView();
        type.accumulateIntoLedger(a, ledger);
        type.accumulateIntoLedger(b, ledger);
        assertEquals(3_000_000, ledger.available("default"));
        assertEquals(2_500_000, ledger.available("vengeful"));
        List<MagicBuffer> handlers = Arrays.asList(a, b);
        var cost = type.cost("raw", 2, 1, 10);
        assertFalse(type.reserveInput(type.cost("vengeful", 2, 1, 10), 1, handlers, new TransactionLog()));
        TransactionLog tx = new TransactionLog();
        assertTrue(type.reserveInput(cost, 1, handlers, tx));
        tx.commit();
        assertEquals(1_000_000, world.raw);
        assertEquals(1_000_000, a.stored("raw"));
        assertEquals(3_000_000L, (long) published.get("default"));
        assertEquals(2_500_000, world.vengeful);
        world.raw = 8_000_000;
        tx.clear();
        assertTrue(type.reserveOutput(cost, 1, handlers, tx));
        world.raw = 9_000_000;
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertFalse(type.reserveOutput(cost, 1, handlers, new TransactionLog()));
        assertEquals(9_000_000, world.raw);
        world.raw = 8_000_000;
        tx.clear();
        assertTrue(type.reserveOutput(cost, 1, handlers, tx));
        world.partial = true;
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertEquals(8_000_000, world.raw);
        tx.clear();
        assertTrue(type.reserveOutput(cost, 1, handlers, tx));
        tx.commit();
        assertEquals(10_000_000, world.raw);
        var highBalance = type.createLedgerView();
        type.accumulateIntoLedger(a, highBalance);
        var input = type.cost("raw", 2, 1, 4);
        assertEquals(1, type.computeMaxInputParallel(input, 1, highBalance));
        tx.clear();
        assertTrue(type.reserveInput(input, 1, handlers, tx));
        tx.commit();
        assertEquals(8_000_000, world.raw);
        assertEquals(0, MagicResourceType.of("aura").cost("overworld", 2, 1, 4).debit(10, 2, 0));
    }

    @Test
    public void starlightThresholdAdmitsOnlyParallelismSupportedByOneHatchWithoutSpending() {
        MagicResourceType type = MagicResourceType.of("starlight");
        PulseMagicBuffer a = new PulseMagicBuffer(type, 100_000_000);
        PulseMagicBuffer b = new PulseMagicBuffer(type, 100_000_000);
        a.fill("", 23_000_000, false);
        b.fill("", 10_000_000, false);
        var ledger = type.createLedgerView();
        type.accumulateIntoLedger(a, ledger);
        type.accumulateIntoLedger(b, ledger);
        var cost = type.cost("", 11, Integer.MIN_VALUE, Integer.MAX_VALUE);
        assertEquals(2, type.computeMaxInputParallel(cost, 4, ledger));
        assertFalse(ledger.tryDeduct(cost, 3));
        assertTrue(ledger.tryDeduct(cost, 2));
        assertTrue(ledger.tryDeduct(cost, 2));
        assertEquals(23_000_000, a.amount());
        assertEquals(10_000_000, b.amount());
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
                .appendHatch(inTile, new TopContext(false, false, false, null, false, id -> false), probe::add);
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
