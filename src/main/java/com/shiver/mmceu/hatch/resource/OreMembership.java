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
    private volatile int[] keys;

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
            active.keys = load(active.name);
        }
        GENERATION.incrementAndGet();
    }

    public static long generation() {
        return GENERATION.get();
    }

    private OreMembership(String name) {
        this.name = name;
        keys = load(name);
    }

    private static int[] load(String name) {
        List<ItemStack> ores = OreDictionary.getOres(name, false);
        int[] members = new int[ores.size()];
        int count = 0;
        for (int i = 0; i < members.length; i++) {
            ItemStack member = ores.get(i);
            if (member.isEmpty()) continue;
            int meta = member.getMetadata();
            members[count++] = FlatItemStorage.key(member.getItem(), meta);
        }
        if (count > 4) Arrays.sort(members, 0, count);
        return count == members.length ? members : Arrays.copyOf(members, count);
    }

    public void forEachKey(java.util.function.IntConsumer consumer) {
        for (int key : keys) consumer.accept(key);
    }

    boolean matches(int key) {
        int[] snapshot = keys;
        int wildcard = (key & 0xffff0000) | OreDictionary.WILDCARD_VALUE;
        if (snapshot.length > 4) {
            return Arrays.binarySearch(snapshot, key) >= 0 || Arrays.binarySearch(snapshot, wildcard) >= 0;
        }
        for (int member : snapshot) {
            if (key == member || wildcard == member) return true;
        }
        return false;
    }

    boolean containsItem(int id) {
        for (int member : keys) {
            if (member >>> 16 == id) return true;
        }
        return false;
    }
}
