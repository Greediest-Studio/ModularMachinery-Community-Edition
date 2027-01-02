package com.shiver.mmceu.mixin;

import java.util.Arrays;
import java.util.List;
import net.minecraftforge.fml.common.Loader;
import zone.rong.mixinbooter.ILateMixinLoader;

@SuppressWarnings("unused")
public class MMCEULateMixinLoader implements ILateMixinLoader {

    @Override
    public List<String> getMixinConfigs() {
        return Arrays.asList(
                "mixins.mmceu_jei.json",
                "mixins.mmceu_ae2.json",
                "mixins.mmceu_nae2.json",
                "mixins.mmceu_iceandfire.json",
                "mixins.mmceu_nuclearcraft.json");
    }

    @Override
    public boolean shouldMixinConfigQueue(final String mixinConfig) {
        return switch (mixinConfig) {
            case "mixins.mmceu_jei.json" -> Loader.isModLoaded("jei");
            case "mixins.mmceu_ae2.json" -> Loader.isModLoaded("appliedenergistics2");
            case "mixins.mmceu_nae2.json" -> Loader.isModLoaded("appliedenergistics2") && Loader.isModLoaded("nae2");
            case "mixins.mmceu_iceandfire.json" -> Loader.isModLoaded("iceandfire");
            case "mixins.mmceu_nuclearcraft.json" -> Loader.isModLoaded("nuclearcraft");
            default -> true;
        };
    }
}
