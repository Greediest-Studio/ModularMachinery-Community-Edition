package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.compat.ae2.bus.MEAspectSupport;
import com.shiver.mmceu.compat.ae2.bus.MEGasSupport;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTile;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior;
import com.shiver.mmceu.compat.ae2.bus.MEMufflerBehavior;
import com.shiver.mmceu.compat.ae2.network.AE2MemoryCardHandler;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternMirrorBehavior;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternMirrorTile;
import com.shiver.mmceu.compat.ae2.pattern.PatternProviderTile;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.util.text.TextFormatting;

public final class AE2CompatPlugin implements ICompatPlugin {
    private boolean mekanismGasPresent;
    private boolean thaumicAspectPresent;
    private Predicate<String> modLoaded = AE2CompatPlugin::isModLoadedSafe;

    public AE2CompatPlugin() {}

    public AE2CompatPlugin(boolean mekanismGasPresent) {
        this(mekanismGasPresent, false);
    }

    public AE2CompatPlugin(boolean mekanismGasPresent, boolean thaumicAspectPresent) {
        this.mekanismGasPresent = mekanismGasPresent;
        this.thaumicAspectPresent = thaumicAspectPresent;
    }

    private static boolean isModLoadedSafe(String modId) {
        try {
            return net.minecraftforge.fml.common.Loader.isModLoaded(modId);
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    @Override
    public void setModLoadedPredicate(Predicate<String> modLoaded) {
        this.modLoaded = Objects.requireNonNull(modLoaded);
    }

    @Override
    public String modId() {
        return "appliedenergistics2";
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        boolean gas = mekanismGasPresent || modLoaded.test("mekanism");
        boolean aspect = thaumicAspectPresent && hatches.getById("me_aspect_input") != null;
        registerTile(gas, aspect);
    }

    @Override
    public void registerClient() {
        ClientHooks.register(mekanismGasPresent || modLoaded.test("mekanism"), thaumicAspectPresent);
    }

    private static final class ClientHooks {
        static void register(boolean gas, boolean aspect) {
            com.shiver.mmceu.client.gui.HatchGuiRegistry.register(
                    "me_pattern_provider", com.shiver.mmceu.client.gui.me.GuiMEPatternProvider::new);
            com.shiver.mmceu.client.gui.HatchGuiRegistry.register(
                    "me_item", com.shiver.mmceu.client.gui.me.GuiMEItemBus::new);
            com.shiver.mmceu.client.gui.HatchGuiRegistry.register(
                    "me_fluid", com.shiver.mmceu.client.gui.me.GuiMEFluidBus::new);
            if (gas) {
                GasClientHooks.register();
            }
            if (aspect) {
                AspectClientHooks.register();
            }
        }
    }

    private static final class GasClientHooks {
        static void register() {
            com.shiver.mmceu.client.gui.HatchGuiRegistry.register(
                    "me_gas", com.shiver.mmceu.client.gui.me.GuiMEGasBus::new);
        }
    }

    private static final class AspectClientHooks {
        static void register() {
            MEAspectSupport.registerClient();
        }
    }

    public static void registerTile() {
        boolean aspect = isModLoadedSafe("thaumcraft")
                && isModLoadedSafe("thaumicenergistics")
                && ResourceTypeRegistry.GLOBAL.getById(new net.minecraft.util.ResourceLocation("mmceu", "aspect"))
                        != null
                && HatchRegistry.GLOBAL.getById("me_aspect_input") != null;
        registerTile(isModLoadedSafe("mekanism"), aspect);
    }

    private static void registerTile(boolean gas, boolean aspect) {
        net.minecraft.util.ResourceLocation providerId =
                new net.minecraft.util.ResourceLocation("mmceu", "me_pattern_provider");
        com.shiver.mmceu.hatch.BlockHatch.registerFactory(providerId, PatternProviderTile::new);
        net.minecraftforge.fml.common.registry.GameRegistry.registerTileEntity(PatternProviderTile.class, providerId);

        net.minecraft.util.ResourceLocation mirrorId =
                new net.minecraft.util.ResourceLocation("mmceu", "me_pattern_mirror_image");
        com.shiver.mmceu.hatch.BlockHatch.registerFactory(mirrorId, PatternMirrorTile::new);
        net.minecraftforge.fml.common.registry.GameRegistry.registerTileEntity(PatternMirrorTile.class, mirrorId);

        for (String name :
                new String[] {"me_item_input", "me_item_output", "me_fluid_input", "me_fluid_output", "muffler_hatch_me"
                }) {
            com.shiver.mmceu.hatch.BlockHatch.registerFactory(
                    new net.minecraft.util.ResourceLocation("mmceu", name), MEHatchTile::new);
        }
        if (gas) {
            MEGasSupport.registerTiles();
        }
        if (aspect) {
            MEAspectSupport.registerTiles();
        }
        net.minecraftforge.fml.common.registry.GameRegistry.registerTileEntity(
                MEHatchTile.class, new net.minecraft.util.ResourceLocation("mmceu", "me_hatch"));
        AE2MemoryCardHandler.registerOnce();
    }

    @Override
    public void registerResources(ResourceTypeRegistry resources) {
        mekanismGasPresent = resources.getById(new net.minecraft.util.ResourceLocation("mmceu", "gas")) != null;
        thaumicAspectPresent = resources.getById(new net.minecraft.util.ResourceLocation("mmceu", "aspect")) != null
                && modLoaded.test("thaumcraft")
                && modLoaded.test("thaumicenergistics");
    }

    @Override
    public void registerHatches(HatchRegistry hatches) {
        hatches.register(BuiltinHatches.muffler(MufflerBehavior.Size.ME)
                .tooltip("tooltip.mmceu.me_muffler.network", TextFormatting.AQUA, null)
                .behavior(() -> new MEGridNodeBehavior(MEGridNodeBehavior.Connection.PASSIVE_ITEM_OUTPUT))
                .behavior(MEMufflerBehavior::new)
                .build());
        HatchSpec.Builder providerBuilder = HatchSpec.builder("me_pattern_provider")
                .role(HatchRole.INPUT)
                .resource(BuiltinResources.ITEM)
                .resource(BuiltinResources.FLUID)
                .model("blockmepatternprovider")
                .guiFactoryKey("me_pattern_provider")
                .preservesNbtOnDrop(true)
                .dropNbtTooltip("gui.mepatternprovider.nbt_stored")
                .behavior(MEGridNodeBehavior::new)
                .behavior(() -> new MEHatchTransferBehavior(true))
                .behavior(MEPatternProviderBehavior::new)
                .guiSchema(HatchGuiSchema.itemGrid(9, 4));
        HatchSpec.Builder mirrorBuilder = HatchSpec.builder("me_pattern_mirror_image")
                .role(HatchRole.INPUT)
                .resource(BuiltinResources.ITEM)
                .resource(BuiltinResources.FLUID)
                .model("blockmepatternmirrorimage")
                .behavior(MEPatternMirrorBehavior::new)
                .tooltip("tooltip.mepatternmirrorimage")
                .guiSchema(HatchGuiSchema.none());
        if (mekanismGasPresent) {
            MEGasSupport.addGasResource(providerBuilder);
            MEGasSupport.addGasResource(mirrorBuilder);
        }
        hatches.register(GroupInputBehavior.addTo(providerBuilder).build());
        hatches.register(mirrorBuilder.build());
        hatches.register(GroupInputBehavior.addTo(HatchSpec.builder("me_item_input")
                        .role(HatchRole.INPUT)
                        .resource(BuiltinResources.ITEM)
                        .model("blockmeiteminputbus")
                        .guiFactoryKey("me_item")
                        .readOnlyGuiBuffer(true)
                        .preservesNbtOnDrop(true)
                        .dropNbtTooltip("gui.meitembus.nbt_stored")
                        .behavior(MEGridNodeBehavior::new)
                        .behavior(StorageBehaviors.items(16, Integer.MAX_VALUE).internalOnly())
                        .behavior(MEHatchTransferBehavior::new))
                .guiSchema(HatchGuiSchema.itemGrid(4, 4))
                .build());
        hatches.register(HatchSpec.builder("me_item_output")
                .role(HatchRole.OUTPUT)
                .resource(BuiltinResources.ITEM)
                .model("blockmeitemoutputbus")
                .guiFactoryKey("me_item")
                .readOnlyGuiBuffer(true)
                .preservesNbtOnDrop(true)
                .dropNbtTooltip("gui.meitembus.nbt_stored")
                .behavior(MEGridNodeBehavior::new)
                .behavior(StorageBehaviors.items(36, Integer.MAX_VALUE).internalOnly())
                .behavior(MEHatchTransferBehavior::new)
                .guiSchema(HatchGuiSchema.itemGrid(9, 4))
                .build());
        int fluidCap = Math.max(1000, MMCEUConfig.current.hatches.meFluidBusCapacity);
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = role == HatchRole.INPUT ? "_input" : "_output";
            HatchSpec.Builder builder = HatchSpec.builder("me_fluid" + suffix)
                    .role(role)
                    .resource(BuiltinResources.FLUID)
                    .model(role == HatchRole.INPUT ? "blockmefluidinputbus" : "blockmefluidoutputbus")
                    .guiFactoryKey("me_fluid")
                    .maxFilterTarget(() -> Math.max(1000, MMCEUConfig.current.hatches.meFluidBusCapacity))
                    .behavior(MEGridNodeBehavior::new)
                    .behavior(StorageBehaviors.fluids(9, fluidCap, false).internalOnly())
                    .behavior(MEHatchTransferBehavior::new)
                    .guiSchema(HatchGuiSchema.multiFluidTanks(9));
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(builder);
            }
            hatches.register(builder.build());
        }
        if (mekanismGasPresent) {
            MEGasSupport.registerHatches(hatches);
        }
        if (thaumicAspectPresent) {
            MEAspectSupport.registerHatches(hatches);
        }
    }
}
