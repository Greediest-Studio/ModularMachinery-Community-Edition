package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import net.minecraft.util.ResourceLocation;

import java.util.Locale;

/**
 * The One Probe native client-side localization token helper.
 * TOP expands {@code {*lang.key*}} on the client with the client's active language using zero-argument lookup.
 */
public final class TopLang {
    public static final String STARTLOC = "{*";
    public static final String ENDLOC = "*}";

    private TopLang() {}

    public static String loc(String key) {
        return STARTLOC + key + ENDLOC;
    }

    public static String structureStateKey(StructureState state) {
        if (state == null) return "top.machine.structure.none";
        switch (state) {
            case FORMED: return "top.machine.structure.found";
            case PARTIAL_UNLOADED: return "top.mmceu.structure.partial_unloaded";
            default: return "top.machine.structure.none";
        }
    }

    public static String machineStateKey(MachineState state) {
        if (state == null) return "top.mmceu.state.unformed";
        return "top.mmceu.state." + state.name().toLowerCase(Locale.ROOT);
    }

    public static String bottleneckKey(BlockingReason reason) {
        if (reason == null) return "gui.diagnostic.bottleneck.none";
        return "gui.diagnostic.bottleneck." + reason.name().toLowerCase(Locale.ROOT);
    }

    public static String faultKindKey(StructureDiagnostic.FaultKind kind) {
        return "mmce.world_preview.fault." + kind.name();
    }

    public static String roleKey(HatchRole role) {
        return "top.mmceu.role." + role.name().toLowerCase(Locale.ROOT);
    }

    public static String hatchBlockKey(ResourceLocation specId) {
        ResourceLocation id = NamespaceAliases.normalize(specId);
        return "tile." + id.getNamespace() + "." + id.getPath() + ".name";
    }
}
