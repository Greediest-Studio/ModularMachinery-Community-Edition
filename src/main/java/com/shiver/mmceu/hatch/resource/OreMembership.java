package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.oredict.OreDictionary;

/** Immutable item/meta keys. Forge additions invalidate both worker estimates and negative caches. */
@Mod.EventBusSubscriber(modid = "mmceu")
public final class OreMembership {
    private static final AtomicLong GENERATION = new AtomicLong();
    final long generation;
    private final int[] keys;
    private final boolean wildcard;

    @SubscribeEvent
    public static void registered(OreDictionary.OreRegisterEvent event) {
        GENERATION.incrementAndGet();
    }

    public static long generation() {
        return GENERATION.get();
    }

    OreMembership(String name, long generation) {
        this.generation = generation;
        List<ItemStack> ores = OreDictionary.getOres(name, false);
        int[] members = new int[ores.size()];
        boolean any = false;
        int count = 0;
        for (int i = 0; i < members.length; i++) {
            ItemStack member = ores.get(i);
            if (member.isEmpty()) continue;
            int meta = member.getMetadata();
            members[count++] = FlatItemStorage.key(member.getItem(), meta);
            any |= meta == OreDictionary.WILDCARD_VALUE;
        }
        keys = count == members.length ? members : Arrays.copyOf(members, count);
        if (count > 4) Arrays.sort(keys);
        wildcard = any;
    }

    boolean matches(int key) {
        return contains(key) || (wildcard && contains((key & 0xffff0000) | OreDictionary.WILDCARD_VALUE));
    }

    private boolean contains(int key) {
        if (keys.length > 4) return Arrays.binarySearch(keys, key) >= 0;
        for (int member : keys) if (key == member) return true;
        return false;
    }
}
