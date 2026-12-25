package com.shiver.mmceu.mixin.ae2;

import appeng.api.config.Upgrades;
import appeng.helpers.DualityInterface;
import appeng.helpers.IInterfaceHost;
import appeng.me.helpers.AENetworkProxy;
import appeng.tile.inventory.AppEngInternalInventory;
import com.shiver.mmceu.compat.ae2.pattern.PatternInterfaceHost;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DualityInterface.class, remap = false)
public class MixinDualityInterface {

    @Shadow
    @Final
    private IInterfaceHost iHost;

    @Shadow
    @Final
    @Mutable
    private AppEngInternalInventory patterns;

    @Inject(method = "<init>", at = @At("TAIL"))
    public void onInit(AENetworkProxy networkProxy, IInterfaceHost ih, CallbackInfo ci) {
        if (ih instanceof PatternInterfaceHost mep) {
            this.patterns = mep.patternInventory();
        }
    }

    @Inject(method = "getInstalledUpgrades", at = @At("RETURN"), cancellable = true)
    public void getInstalledUpgradesMixin(Upgrades u, CallbackInfoReturnable<Integer> cir) {
        if (iHost instanceof PatternInterfaceHost && u == Upgrades.CAPACITY) {
            cir.setReturnValue(3);
        }
    }

    @Inject(method = "getTermName", at = @At("HEAD"), cancellable = true)
    public void getTermNameMixin(CallbackInfoReturnable<String> cir) {
        TileEntity hostTile = this.iHost.getTileEntity();
        if (hostTile instanceof PatternInterfaceHost mep) {
            cir.setReturnValue(mep.terminalName());
        }
    }
}
