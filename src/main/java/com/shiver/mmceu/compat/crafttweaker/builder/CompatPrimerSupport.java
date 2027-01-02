package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.hatch.HatchRole;
import java.util.Locale;

/**
 * Isolates direct references to optional mod API classes from CraftTweaker primer classes.
 * Each optional mod lives in its own nested holder class so linking one mod never loads another.
 */
final class CompatPrimerSupport {
    private CompatPrimerSupport() {}

    static final class Mekanism {
        private Mekanism() {}

        static void appendLaserInput(RecipePrimer primer, double power) {
            primer.appendRequirement(
                    com.shiver.mmceu.compat.mekanism.LaserResourceType.INSTANCE,
                    HatchRole.INPUT,
                    com.shiver.mmceu.compat.mekanism.LaserResourceType.INSTANCE.cost(power),
                    false,
                    false);
        }
    }

    static final class Embers {
        private Embers() {}

        static void appendEmber(RecipePrimer primer, int amount, HatchRole role) {
            primer.appendRequirement(
                    com.shiver.mmceu.compat.embers.EmberResourceType.INSTANCE,
                    role,
                    com.shiver.mmceu.compat.embers.EmberResourceType.INSTANCE.cost((double) amount),
                    false,
                    false);
        }
    }

    static final class Thaumcraft {
        private Thaumcraft() {}

        static void appendAspect(RecipePrimer primer, int amount, String aspectName, HatchRole role) {
            thaumcraft.api.aspects.Aspect aspect = aspectName == null
                    ? null
                    : thaumcraft.api.aspects.Aspect.getAspect(aspectName.trim().toLowerCase(Locale.ROOT));
            if (aspect == null) {
                throw new IllegalArgumentException("Unknown Thaumcraft aspect: " + aspectName);
            }
            primer.appendRequirement(
                    com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.INSTANCE,
                    role,
                    new com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.Cost(aspect, amount),
                    false,
                    false);
        }
    }
}
