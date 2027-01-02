package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.compat.embers.EmberResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.mekanism.LaserResourceType;
import thaumcraft.api.aspects.Aspect;

/** Isolates direct references to optional mod API classes from CraftTweaker primer classes. */
final class CompatPrimerSupport {
    private CompatPrimerSupport() {}

    static void appendLaserInput(RecipePrimer primer, double power) {
        primer.appendRequirement(
                LaserResourceType.INSTANCE, HatchRole.INPUT, LaserResourceType.INSTANCE.cost(power), false, false);
    }

    static void appendEmber(RecipePrimer primer, int amount, HatchRole role) {
        primer.appendRequirement(
                EmberResourceType.INSTANCE, role, EmberResourceType.INSTANCE.cost((double) amount), false, false);
    }

    static void appendAspect(RecipePrimer primer, int amount, String aspectName, HatchRole role) {
        Aspect aspect = aspectName == null ? null : Aspect.getAspect(aspectName.trim().toLowerCase(java.util.Locale.ROOT));
        if (aspect == null) {
            throw new IllegalArgumentException("Unknown Thaumcraft aspect: " + aspectName);
        }
        primer.appendRequirement(
                AspectResourceType.INSTANCE, role, new AspectResourceType.Cost(aspect, amount), false, false);
    }
}
