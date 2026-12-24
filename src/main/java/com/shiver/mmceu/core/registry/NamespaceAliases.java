package com.shiver.mmceu.core.registry;

import hellfirepvp.modularmachinery.ModularMachinery;
import net.minecraft.util.ResourceLocation;

/** Parse script and JSON identifiers before Minecraft can default an omitted domain to minecraft. */
public final class NamespaceAliases {
    private NamespaceAliases() {}

    public static ResourceLocation parse(String id) {
        int separator = id.indexOf(':');
        if (separator < 0) {
            return new ResourceLocation(ModularMachinery.MODID, id);
        }
        String domain = id.substring(0, separator);
        return new ResourceLocation(domain.isEmpty() || isLegacy(domain) ? ModularMachinery.MODID : domain,
                id.substring(separator + 1));
    }

    /** Registry keys already have a domain. Preserve explicit vanilla and third-party keys. */
    public static ResourceLocation normalize(ResourceLocation id) {
        return isLegacy(id.getNamespace()) ? new ResourceLocation(ModularMachinery.MODID, id.getPath()) : id;
    }

    private static boolean isLegacy(String domain) {
        return "modularmachinery".equalsIgnoreCase(domain) || "modularmagic".equalsIgnoreCase(domain);
    }
}
