package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import java.util.Locale;

public final class TopLang {
    public static final String STARTLOC = "{*";
    public static final String ENDLOC = "*}";

    private TopLang() {}

    public static String loc(String key) {
        return STARTLOC + key + ENDLOC;
    }

    public static String bottleneckKey(BlockingReason reason) {
        if (reason == null) {
            return "gui.diagnostic.bottleneck.none";
        }
        return "gui.diagnostic.bottleneck." + reason.name().toLowerCase(Locale.ROOT);
    }

    public static String faultKindKey(StructureDiagnostic.FaultKind kind) {
        return "mmce.world_preview.fault." + kind.name();
    }
}
