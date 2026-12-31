package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.oredict.OreDictionary;

/** Immutable item/meta keys. Forge additions invalidate both worker estimates and negative caches. */
@Mod.EventBusSubscriber(modid = "mmceu")
public final class OreMembership {
    private static final AtomicLong GENERATION = new AtomicLong();
    // Only active recipes retain the name and its membership. Neither lookup nor event handling
    // touches a published array in place.
    private static final Map<String, WeakReference<OreMembership>> ACTIVE = new WeakHashMap<>();
    private final String name;
    private volatile Members members;
    private volatile long lastChange;

    private static final class Members {
        final int[] keys;
        final boolean hasWildcard;

        Members(int[] keys, boolean hasWildcard) {
            this.keys = keys;
            this.hasWildcard = hasWildcard;
        }
    }

    public long lastChange() {
        return lastChange;
    }

    static synchronized OreMembership acquire(String name) {
        OreMembership active = lookup(name);
        if (active == null) {
            active = new OreMembership(name);
            ACTIVE.remove(name);
            ACTIVE.put(name, new WeakReference<>(active));
        }
        return active;
    }

    private static OreMembership lookup(String name) {
        WeakReference<OreMembership> ref = ACTIVE.get(name);
        return ref == null ? null : ref.get();
    }

    @SubscribeEvent
    public static synchronized void registered(OreDictionary.OreRegisterEvent event) {
        OreMembership active = lookup(event.getName());
        if (active != null) {
            active.members = load(active.name);
            active.lastChange = GENERATION.get() + 1;
        }
        GENERATION.incrementAndGet();
    }

    public static long generation() {
        return GENERATION.get();
    }

    private OreMembership(String name) {
        this.name = name;
        members = load(name);
    }

    private static Members load(String name) {
        List<ItemStack> ores = OreDictionary.getOres(name, false);
        int[] members = new int[ores.size()];
        int count = 0;
        boolean wildcard = false;
        for (int i = 0; i < members.length; i++) {
            ItemStack member = ores.get(i);
            if (member.isEmpty()) continue;
            int meta = member.getMetadata();
            wildcard |= meta == OreDictionary.WILDCARD_VALUE;
            members[count++] = FlatItemStorage.key(member.getItem(), meta);
        }
        if (count > 4) Arrays.sort(members, 0, count);
        return new Members(count == members.length ? members : Arrays.copyOf(members, count), wildcard);
    }

    public void forEachKey(java.util.function.IntConsumer consumer) {
        for (int key : members.keys) consumer.accept(key);
    }

    boolean matches(int key) {
        Members snapshot = members;
        int[] keys = snapshot.keys;
        if (keys.length > 4) {
            return Arrays.binarySearch(keys, key) >= 0
                    || snapshot.hasWildcard
                            && Arrays.binarySearch(keys, (key & 0xffff0000) | OreDictionary.WILDCARD_VALUE) >= 0;
        }
        if (!snapshot.hasWildcard) {
            for (int member : keys) if (key == member) return true;
        } else {
            int wildcard = (key & 0xffff0000) | OreDictionary.WILDCARD_VALUE;
            for (int member : keys) if (key == member || wildcard == member) return true;
        }
        return false;
    }

    boolean containsItem(int id) {
        for (int member : members.keys) {
            if (member >>> 16 == id) return true;
        }
        return false;
    }
}
