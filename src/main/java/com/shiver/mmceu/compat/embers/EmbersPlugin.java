package com.shiver.mmceu.compat.embers;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import teamroots.embers.api.capabilities.EmbersCapabilities;

public final class EmbersPlugin implements ICompatPlugin {
    private static final StorageBehavior.NbtCodec<EmberResourceType.Storage> CODEC =
            new StorageBehavior.NbtCodec<EmberResourceType.Storage>() {
                @Override
                public void write(EmberResourceType.Storage storage, NBTTagCompound tag) {
                    storage.writeToNbt(tag);
                }

                @Override
                public void read(EmberResourceType.Storage storage, NBTTagCompound tag) {
                    storage.readFromNbt(tag);
                }
            };

    @Override
    public String modId() {
        return "embers";
    }

    @Override
    public void registerResources(ResourceTypeRegistry resources) {
        if (resources.ordinalOf(EmberResourceType.INSTANCE) < 0) {
            resources.register(EmberResourceType.INSTANCE);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        for (EmbersTier tier : EmbersTier.values()) {
            HatchSpec.Builder spec = HatchSpec.builder(tier.hatchId())
                    .role(HatchRole.INPUT)
                    .fixedRole()
                    .preservesNbtOnDrop(true)
                    .strength(2.0F, 10.0F)
                    .model(tier.modelName())
                    .resource(EmberResourceType.INSTANCE)
                    .guiSchema(HatchGuiSchema.none())
                    .behavior(StorageBehaviors.custom(
                            EmberResourceType.INSTANCE, () -> new EmberResourceType.Storage(tier), CODEC))
                    .behavior(EmberCapabilityBehavior::new);
            GroupInputBehavior.addTo(spec);
            registry.register(spec.build());
        }
    }

    private static final class EmberCapabilityBehavior implements HatchBehavior {
        private EmberResourceType.Storage storage;

        @Override
        public EmberCapabilityBehavior newInstance() {
            return new EmberCapabilityBehavior();
        }

        @Override
        public void onAttach(HatchContext ctx) {
            List<EmberResourceType.Storage> list = new ArrayList<>(1);
            ctx.collectResourceHandlers(EmberResourceType.INSTANCE, list);
            if (!list.isEmpty()) {
                storage = list.get(0);
            }
        }

        @Override
        public boolean hasDropNbtData(HatchContext ctx) {
            return storage != null && storage.storedEmber() > 0.0D;
        }

        @Nullable
        @Override
        public <T> T getCapability(HatchContext ctx, Capability<T> cap, @Nullable EnumFacing facing) {
            if (cap != null && cap == EmbersCapabilities.EMBER_CAPABILITY && storage != null) {
                return EmbersCapabilities.EMBER_CAPABILITY.cast(storage.capability());
            }
            return null;
        }
    }
}
