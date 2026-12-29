package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class HatchGuiRegistry {
    private static final Map<String, Function<HatchContainer, Object>> FACTORIES = new ConcurrentHashMap<>();

    private HatchGuiRegistry() {}

    public static void register(String key, Function<HatchContainer, Object> factory) {
        FACTORIES.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(factory, "factory"));
    }

    @Nullable
    public static Object create(HatchContainer container) {
        String key = container.hatch().spec().guiFactoryKey();
        if (key == null) {
            return null;
        }
        Function<HatchContainer, Object> factory = FACTORIES.get(key);
        return factory == null ? null : factory.apply(container);
    }
}
