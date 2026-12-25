package com.shiver.mmceu.mixin.ae2;

import appeng.api.networking.*;
import appeng.container.implementations.ContainerInterfaceTerminal;
import com.shiver.mmceu.compat.ae2.pattern.PatternInterfaceHost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ContainerInterfaceTerminal.class)
public abstract class MixinContainerInterfaceTerminal {
    @Redirect(
            method = "detectAndSendChanges",
            at =
                    @At(
                            value = "INVOKE",
                            ordinal = 0,
                            remap = false,
                            target =
                                    "Lappeng/api/networking/IGrid;getMachines(Ljava/lang/Class;)Lappeng/api/networking/IMachineSet;"))
    private IMachineSet mmceu$count(IGrid grid, Class<? extends IGridHost> type) {
        return PatternInterfaceHost.includeProviders(grid, type);
    }

    @Redirect(
            method = "regenList",
            remap = false,
            at =
                    @At(
                            value = "INVOKE",
                            ordinal = 0,
                            target =
                                    "Lappeng/api/networking/IGrid;getMachines(Ljava/lang/Class;)Lappeng/api/networking/IMachineSet;"))
    private IMachineSet mmceu$populate(IGrid grid, Class<? extends IGridHost> type) {
        return PatternInterfaceHost.includeProviders(grid, type);
    }
}
