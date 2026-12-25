package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import net.minecraft.util.ResourceLocation;

public final class PreviewMachineBridge {
    private PreviewMachineBridge() {}

    public static MachineDefinition resolve(ResourceLocation id) {
        RegistrySnapshot snapshot = RegistryHolder.GLOBAL.current();
        return snapshot == null || id == null ? null : snapshot.machines.get(NamespaceAliases.normalize(id));
    }
}
