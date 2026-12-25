package com.shiver.mmceu.runtime;

import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class SharedHatchGroupResolverTest {
    @Test
    public void unrelatedMachinesDoNotShareQueuesAndSteadyLookupsDoNotRescanHatches() {
        SharedHatchGroupResolver groups = new SharedHatchGroupResolver();
        Host[] hosts = new Host[100];
        for (int i = 0; i < hosts.length; i++) {
            groups.register(hosts[i] = new Host(i, i, i));
        }
        assertEquals(100, groups.groupCount());
        Set<Integer> ids = new HashSet<>();
        for (Host host : hosts) {
            assertNull(groups.serialQueue(host.id));
            assertTrue(ids.add(groups.groupOf(host.id)));
            assertEquals(1, host.topologyReads);
        }
        assertThrows(IllegalStateException.class, () -> groups.register(new Host(0)));
    }

    @Test
    public void transitiveComponentsSplitOnRemovalAndTopologyChange() {
        SharedHatchGroupResolver groups = new SharedHatchGroupResolver();
        Host a = new Host(1, 1), b = new Host(2, 1, 2), c = new Host(3, 2), d = new Host(4, 3);
        groups.register(a);
        groups.register(b);
        groups.register(c);
        groups.register(d);
        assertEquals(2, groups.groupCount());
        assertEquals(groups.groupOf(1), groups.groupOf(3));
        assertSame(groups.serialQueue(1), groups.serialQueue(3));
        assertNotNull(groups.serialQueue(2));
        assertNull(groups.serialQueue(4));
        groups.unregister(b);
        assertEquals(3, groups.groupCount());
        assertNotEquals(groups.groupOf(1), groups.groupOf(3));
        c.hatches = new long[] {1};
        groups.topologyChanged();
        assertEquals(2, groups.groupCount());
        assertEquals(groups.groupOf(1), groups.groupOf(3));
        assertThrows(IllegalArgumentException.class, () -> groups.groupOf(2));
    }
}
