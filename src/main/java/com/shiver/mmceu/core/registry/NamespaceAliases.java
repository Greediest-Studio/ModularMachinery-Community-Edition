package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.MMCEUConstants;
import net.minecraft.util.ResourceLocation;

public final class NamespaceAliases {
    private NamespaceAliases() {}

    public static ResourceLocation parse(String id) {
        int separator = id.indexOf(':');
        if (separator < 0) {
            return new ResourceLocation(MMCEUConstants.MODID, id);
        }
        String domain = id.substring(0, separator);
        return new ResourceLocation(
                domain.isEmpty() || isLegacy(domain) ? MMCEUConstants.MODID : domain, id.substring(separator + 1));
    }

    public static ResourceLocation normalize(ResourceLocation id) {
        return isLegacy(id.getNamespace()) ? new ResourceLocation(MMCEUConstants.MODID, id.getPath()) : id;
    }

    private static boolean isLegacy(String domain) {
        return "modularmachinery".equalsIgnoreCase(domain) || "modularmagic".equalsIgnoreCase(domain);
    }
}
