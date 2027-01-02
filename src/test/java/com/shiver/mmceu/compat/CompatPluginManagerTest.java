package com.shiver.mmceu.compat;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class CompatPluginManagerTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void absentModsNeverReachClassLoader() {
        AtomicInteger attempts = new AtomicInteger();
        ClassLoader spy = new ClassLoader(getClass().getClassLoader()) {
            @Override
            public Class<?> loadClass(String name) throws ClassNotFoundException {
                attempts.incrementAndGet();
                throw new ClassNotFoundException(name);
            }
        };
        CompatPluginManager manager = new CompatPluginManager(id -> false, spy)
                .registerDefaults()
                .register("absent", "missing.NonexistentPlugin");
        manager.load(new ResourceTypeRegistry(), new HatchRegistry());
        assertEquals(0, attempts.get());
        assertTrue(manager.failures().isEmpty());
        assertTrue(manager.active().isEmpty());
    }

    public static final class Broken implements ICompatPlugin {
        @Override
        public String modId() {
            return "broken";
        }

        @Override
        public void registerResources(ResourceTypeRegistry resources) {
            resources.register(BuiltinResources.ITEM);
        }

        @Override
        public void registerHatches(HatchRegistry hatches) {
            hatches.register(HatchSpec.builder("partial").build());
        }

        @Override
        public void init() {
            throw new IllegalStateException("injected failure");
        }
    }

    @Test
    public void failedInitAndMissingClassAreIsolatedAndSuccessfulPluginsLoadOnce() {
        ResourceTypeRegistry resources = new ResourceTypeRegistry();
        BuiltinResources.registerAll(resources);
        HatchRegistry hatches = new HatchRegistry();
        com.shiver.mmceu.hatch.builtin.BuiltinHatches.registerAll(hatches);
        CompatPluginManager manager = new CompatPluginManager(
                        id -> java.util.Arrays.asList("bad", "broken", "mekanism", "appliedenergistics2")
                                .contains(id))
                .register("bad", "missing.MissingPlugin")
                .register("broken", Broken.class.getName())
                .registerDefaults();
        manager.load(resources, hatches);
        manager.load(resources, hatches);
        assertTrue(manager.failures().get("bad") instanceof ClassNotFoundException);
        assertTrue(manager.failures().get("broken") instanceof IllegalStateException);
        assertEquals(manager.failures().toString(), 2, manager.failures().size());
        assertEquals(2, manager.active().size());
        assertNull(hatches.getById("mmceu:partial"));
        assertEquals(8, resources.size());
        assertNotNull(resources.getById(new ResourceLocation("mmceu:gas")));
        assertNotNull(resources.getById(new ResourceLocation("mmceu:laser")));
        assertEquals(98, hatches.size());
        assertNotNull(hatches.getById("mmceu:muffler_hatch_me"));
        assertNull(hatches.getById("mmceu:gas_input_normal"));
        assertTrue(hatches.getById("mmceu:fluid_input_vacuum")
                .resources()
                .contains(resources.getById(new ResourceLocation("mmceu:gas"))));
        assertNotNull(hatches.getById("mmceu:me_pattern_provider"));
        assertNotNull(hatches.getById("mmceu:me_pattern_mirror_image"));
        assertNotNull(hatches.getById("mmceu:me_gas_input"));
        assertNotNull(hatches.getById("mmceu:me_gas_output"));
    }

    @Test
    public void optionalPluginsAreIndependentlySelectable() {
        for (String mod : new String[] {"appliedenergistics2", "mekanism"}) {
            CompatPluginManager manager = new CompatPluginManager(mod::equals).registerDefaults();
            ResourceTypeRegistry types = new ResourceTypeRegistry();
            BuiltinResources.registerAll(types);
            HatchRegistry hatches = new HatchRegistry();
            com.shiver.mmceu.hatch.builtin.BuiltinHatches.registerAll(hatches);
            manager.load(types, hatches);
            assertTrue(manager.failures().toString(), manager.failures().isEmpty());
            assertEquals(1, manager.active().size());
            assertTrue(manager.active().containsKey(mod));
            assertEquals(mod.equals("mekanism") ? 89 : 95, hatches.size());
            assertEquals(mod.equals("appliedenergistics2"), hatches.getById("mmceu:muffler_hatch_me") != null);
            assertNull(hatches.getById("mmceu:me_gas_input"));
            assertNull(hatches.getById("mmceu:me_gas_output"));
            assertSame(BuiltinResources.ITEM, types.getByOrdinal(0));
            assertEquals(mod.equals("mekanism") ? 8 : 6, types.size());
        }
    }

    public static final class LifecycleProbe implements ICompatPlugin {
        static int tilesCalls;
        static int clientCalls;

        @Override
        public String modId() {
            return "probe";
        }

        @Override
        public void registerResources(ResourceTypeRegistry resources) {}

        @Override
        public void registerHatches(HatchRegistry hatches) {}

        @Override
        public void registerTiles(HatchRegistry hatches) {
            tilesCalls++;
        }

        @Override
        public void registerClient() {
            clientCalls++;
        }
    }

    public static final class CrashingLifecyclePlugin implements ICompatPlugin {
        @Override
        public String modId() {
            return "crashing_hook";
        }

        @Override
        public void registerResources(ResourceTypeRegistry resources) {}

        @Override
        public void registerHatches(HatchRegistry hatches) {}

        @Override
        public void registerTiles(HatchRegistry hatches) {
            throw new NoClassDefFoundError("simulated tile linkage failure");
        }

        @Override
        public void registerClient() {
            throw new IllegalStateException("simulated client failure");
        }
    }

    @Test
    public void managerDispatchesRegisterTilesAndRegisterClientToActivePluginsOnly() {
        LifecycleProbe.tilesCalls = 0;
        LifecycleProbe.clientCalls = 0;
        CompatPluginManager manager = new CompatPluginManager(id -> id.equals("crashing_hook") || id.equals("probe"))
                .register("crashing_hook", CrashingLifecyclePlugin.class.getName())
                .register("probe", LifecycleProbe.class.getName())
                .register("inactive", "missing.NeverLoadedPlugin");
        HatchRegistry hatches = new HatchRegistry();
        manager.load(new ResourceTypeRegistry(), hatches);
        manager.registerTiles(hatches);
        manager.registerClient();
        assertEquals(1, LifecycleProbe.tilesCalls);
        assertEquals(1, LifecycleProbe.clientCalls);
        assertTrue(manager.failures().get("crashing_hook") instanceof LinkageError);
    }
}
