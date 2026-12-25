package com.shiver.mmceu.core.registry;

import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import java.lang.reflect.Proxy;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;

public class ResourceTypeRegistryTest {
    @Test
    public void independentRegistriesAssignContiguousOrdinals() {
        ResourceTypeRegistry a = new ResourceTypeRegistry();
        ResourceTypeRegistry b = new ResourceTypeRegistry();
        BuiltinResources.registerAll(a);
        assertEquals(3, a.size());
        assertEquals(0, a.ordinalOf(ITEM));
        assertEquals(1, a.ordinalOf(FLUID.id()));
        assertSame(ENERGY, a.getByOrdinal(2));
        assertEquals(0, b.register(ENERGY));
        assertEquals(-1, b.ordinalOf(ITEM));
        assertNull(b.getById(ITEM.id()));
        assertThrows(UnsupportedOperationException.class, () -> a.all().clear());
        assertThrows(IllegalStateException.class, () -> a.register(ITEM));
        assertEquals(3, a.size());
    }

    @Test
    public void aliasesNormalizeOnBothRegistrationAndLookup() {
        ResourceTypeRegistry registry = new ResourceTypeRegistry();
        ResourceType<?, ?, ?> alias = (ResourceType<?, ?, ?>) Proxy.newProxyInstance(
                ResourceType.class.getClassLoader(),
                new Class<?>[] {ResourceType.class},
                (proxy, method, args) -> new ResourceLocation("modularmagic:item"));
        registry.register(alias);
        assertSame(alias, registry.getById(new ResourceLocation("mmceu:item")));
        assertSame(alias, registry.getById(new ResourceLocation("modularmachinery:item")));
        assertNull(registry.getById(new ResourceLocation("minecraft:item")));
        assertThrows(IllegalStateException.class, () -> registry.register(ITEM));
        assertEquals(1, registry.register(FLUID));
    }
}
