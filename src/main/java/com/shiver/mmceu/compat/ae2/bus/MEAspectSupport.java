package com.shiver.mmceu.compat.ae2.bus;

import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageGrid;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import thaumcraft.api.aspects.AspectList;

/**
 * Classloading-isolated entry point for ME Essentia Input/Output buses.
 * Referenced strictly under {@code thaumcraft} + {@code thaumicenergistics} guards from
 * {@link com.shiver.mmceu.compat.ae2.AE2CompatPlugin} and {@link MEHatchTile}.
 */
public final class MEAspectSupport {
    private static final StorageBehavior.NbtCodec<AspectList> INPUT_CODEC = new StorageBehavior.NbtCodec<AspectList>() {
        @Override
        public void write(AspectList handler, NBTTagCompound tag) {
            ((MEAspectInputBehavior.Buffer) handler).refunds().write(tag);
        }

        @Override
        public void read(AspectList handler, NBTTagCompound tag) {
            ((MEAspectInputBehavior.Buffer) handler).refunds().read(tag);
        }
    };

    private static final StorageBehavior.NbtCodec<AspectList> OUTPUT_CODEC =
            new StorageBehavior.NbtCodec<AspectList>() {
                @Override
                public void write(AspectList handler, NBTTagCompound tag) {
                    if (handler instanceof MEAspectOutputBehavior.Buffer buffer) {
                        buffer.writeBufferToNbt(tag);
                    } else {
                        handler.writeToNBT(tag);
                    }
                }

                @Override
                public void read(AspectList handler, NBTTagCompound tag) {
                    if (handler instanceof MEAspectOutputBehavior.Buffer buffer) {
                        buffer.readBufferFromNbt(tag);
                    } else {
                        handler.readFromNBT(tag);
                    }
                }
            };

    private MEAspectSupport() {}

    public static void registerHatches(HatchRegistry hatches) {
        HatchSpec.Builder input = HatchSpec.builder("me_aspect_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .resource(AspectResourceType.INSTANCE)
                .model("blockmeaspectinputbus")
                .preservesNbtOnDrop(true)
                .dropNbtTooltip("gui.measpectbus.nbt_stored")
                .behavior(() -> new MEGridNodeBehavior(MEGridNodeBehavior.Connection.ESSENTIA_BUS))
                .behavior(StorageBehaviors.custom(
                                AspectResourceType.INSTANCE, MEAspectInputBehavior.Buffer::new, INPUT_CODEC)
                        .internalOnly())
                .behavior(MEAspectInputBehavior::new)
                .guiSchema(HatchGuiSchema.none());
        hatches.register(GroupInputBehavior.addTo(input).build());

        HatchSpec.Builder output = HatchSpec.builder("me_aspect_output")
                .role(HatchRole.OUTPUT)
                .fixedRole()
                .resource(AspectResourceType.INSTANCE)
                .model("blockmeaspectoutputbus")
                .preservesNbtOnDrop(true)
                .dropNbtTooltip("gui.measpectbus.nbt_stored")
                .behavior(() -> new MEGridNodeBehavior(MEGridNodeBehavior.Connection.ESSENTIA_BUS))
                .behavior(StorageBehaviors.custom(
                                AspectResourceType.INSTANCE, MEAspectOutputBehavior.Buffer::new, OUTPUT_CODEC)
                        .internalOnly())
                .behavior(MEAspectOutputBehavior::new)
                .guiSchema(HatchGuiSchema.none());
        hatches.register(output.build());
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "me_aspect_input"), MEHatchTile::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "me_aspect_output"), MEHatchTile::new);
    }

    public static void registerClient() {
        // ME Aspect buses require no manual filter GUI; GroupInputBehavior opens the built-in group config screen.
    }

    @Nullable
    public static MENetworkTransferEndpoint createEndpoint(IActionSource source, IStorageGrid storageGrid) {
        return ThEEssentiaBridge.create(source, storageGrid);
    }
}
