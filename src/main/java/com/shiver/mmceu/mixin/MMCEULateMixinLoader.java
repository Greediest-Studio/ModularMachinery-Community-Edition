package com.shiver.mmceu.mixin;

import net.minecraftforge.fml.common.Loader;
import zone.rong.mixinbooter.ILateMixinLoader;

import java.util.Arrays;
import java.util.List;

@SuppressWarnings("unused")
public class MMCEULateMixinLoader implements ILateMixinLoader {

    @Override
    public List<String> getMixinConfigs() {
        return Arrays.asList(
            "mixins.mmceu_jei.json",
            "mixins.mmceu_ae2.json",
            "mixins.mmceu_nae2.json"
        );
    }

    @Override
    public boolean shouldMixinConfigQueue(final String mixinConfig) {
        return switch (mixinConfig) {
            case "mixins.mmceu_jei.json" -> Loader.isModLoaded("jei");
            case "mixins.mmceu_ae2.json" -> Loader.isModLoaded("appliedenergistics2");
            case "mixins.mmceu_nae2.json" -> Loader.isModLoaded("appliedenergistics2") && Loader.isModLoaded("nae2");
            default -> true;
        };
    }
}
