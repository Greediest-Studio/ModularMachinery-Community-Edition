package com.shiver.mmceu;

import com.shiver.mmceu.client.gui.PreviewMachineBridge;
import com.shiver.mmceu.client.preview.state.PreviewSceneCache;
import com.shiver.mmceu.client.preview.world.WorldPreviewInputHandler;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.client.renderer.BlockModelHider;
import com.shiver.mmceu.client.renderer.ConstructSelectionRenderer;
import com.shiver.mmceu.client.renderer.GeckoControllerPipeline;
import com.shiver.mmceu.client.renderer.GeoModelRegistry;
import com.shiver.mmceu.client.renderer.HatchModelMapper;
import com.shiver.mmceu.client.renderer.StructureVisibility;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.block.TileCasing;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.color.BlockColors;
import net.minecraft.client.renderer.color.ItemColors;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.item.Item;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public final class MMCEUClientProxy extends MMCEUCommonProxy {
    private static final int PURE_WHITE = 0xFFFFFF;
    private final Set<TileController> controllers = Collections.newSetFromMap(new IdentityHashMap<>());

    public static int casingColor() {
        return com.shiver.mmceu.core.config.MMCEUConfig.current.client.generalCasingColor & PURE_WHITE;
    }

    static int resolveColor(int overrideColor) {
        int rgb = overrideColor & PURE_WHITE;
        return rgb != PURE_WHITE ? rgb : casingColor();
    }

    @Override public void preInit() {
        MinecraftForge.EVENT_BUS.register(this);
        com.shiver.mmceu.machine.ControllerSync.visualListener((tile, attached) -> {
            if (!GeoModelRegistry.available()) return;
            if (attached) {
                controllers.add(tile);
                if (tile.structure() != null) StructureVisibility.update(tile);
            } else if (controllers.remove(tile)) StructureVisibility.remove(tile);
        });
        MinecraftForge.EVENT_BUS.register(WorldPreviewInputHandler.INSTANCE);
        WorldPreviewInputHandler.registerKeyBindings();
        Minecraft mc = Minecraft.getMinecraft();
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(resources -> reload());
        RegistryHolder.GLOBAL.register(next -> mc.addScheduledTask(this::reload));
        if (GeoModelRegistry.available()) {
            if (net.minecraftforge.fml.common.Loader.isModLoaded("crafttweaker")) {
                com.shiver.mmceu.compat.crafttweaker.GeckoModelEventBridge.install();
            }
            ClientRegistry.bindTileEntitySpecialRenderer(TileController.class,
                new TileEntitySpecialRenderer<TileController>() {
                    @Override public boolean isGlobalRenderer(TileController tile) { return StructureVisibility.visible(tile); }
                    @Override public void render(TileController tile, double x, double y, double z, float ticks, int stage, float alpha) {
                        if (StructureVisibility.visible(tile)) {
                            GeoModelRegistry.Model resolved = GeoModelRegistry.model(tile);
                            if (resolved != null) GeckoControllerPipeline.INSTANCE.collect(tile, resolved);
                        }
                    }
                });
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("thaumcraft")) MagicRenderers.bindThaumcraft();
        if (net.minecraftforge.fml.common.Loader.isModLoaded("bloodmagic")) MagicRenderers.bindBloodMagic();
    }

    private static final class MagicRenderers {
        static void bindThaumcraft() {
            ClientRegistry.bindTileEntitySpecialRenderer(
                    com.shiver.mmceu.compat.magic.TileAspectHatch.class,
                    new com.shiver.mmceu.client.renderer.TileAspectProviderRenderer());
        }
        static void bindBloodMagic() {
            ClientRegistry.bindTileEntitySpecialRenderer(
                    com.shiver.mmceu.compat.magic.TileLifeEssenceHatch.class,
                    new com.shiver.mmceu.client.renderer.TileLifeEssentiaHatchRenderer());
        }
    }

    @Override public void postInit() {
        Minecraft mc = Minecraft.getMinecraft();
        BlockColors blocks = mc.getBlockColors();
        ItemColors items = mc.getItemColors();

        blocks.registerBlockColorHandler((state, world, pos, tint) -> {
            if (tint != 1) return -1;
            TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
            return tile instanceof TileCasing ? resolveColor(((TileCasing) tile).color()) : casingColor();
        }, ModContent.CASING);
        items.registerItemColorHandler((stack, tint) ->
                tint == 1 ? casingColor() : -1, ModContent.CASING);

        registerControllerColors(blocks, items, ModContent.CONTROLLER);
        registerControllerColors(blocks, items, ModContent.FACTORY_CONTROLLER);
        for (BlockController dedicated : ModContent.DEDICATED_CONTROLLERS) {
            registerControllerColors(blocks, items, dedicated);
        }
        for (BlockStatedComponent component : ModContent.STATED_COMPONENTS) {
            if (!component.isColourable()) continue;
            blocks.registerBlockColorHandler((state, world, pos, tint) -> tint == 1 ? casingColor() : -1, component);
            items.registerItemColorHandler((stack, tint) -> tint == 1 ? casingColor() : -1, component);
        }

        items.registerItemColorHandler((stack, tint) ->
                tint == 0 ? casingColor() : -1, ModContent.MODULARIUM);

        for (BlockStatedComponent component : ModContent.STATED_COMPONENTS) {
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(component), 0,
                    new ModelResourceLocation(component.getRegistryName(), "inventory"));
        }
        for (BlockHatch hatch : ModContent.HATCHES) {
            blocks.registerBlockColorHandler((state, world, pos, tint) -> {
                if (tint != 1) return -1;
                TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
                int raw = tile instanceof TileHatch ? ((TileHatch) tile).color() : hatch.spec().color();
                return resolveColor(raw);
            }, hatch);
            items.registerItemColorHandler((stack, tint) ->
                    tint == 1 ? resolveColor(hatch.spec().color()) : -1, hatch);
        }
    }

    private static void registerControllerColors(BlockColors blocks, ItemColors items, BlockController controller) {
        blocks.registerBlockColorHandler((state, world, pos, tint) -> {
            if (tint != 1) return -1;
            TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
            int raw = tile instanceof TileController ? ((TileController) tile).color() : controller.defaultColor();
            return resolveColor(raw);
        }, controller);
        items.registerItemColorHandler((stack, tint) ->
                tint == 1 ? resolveColor(controller.defaultColor()) : -1, controller);
    }

    private void reload() {
        PreviewSceneCache.clearAll();
        WorldPreviewManager.INSTANCE.onResourceReload();
        GeoModelRegistry.reload();
        for (TileController tile : controllers) {
            if (tile.structure() != null) StructureVisibility.update(tile);
        }
    }

    @SubscribeEvent public void models(ModelRegistryEvent event) {
        for (Item item : ModContent.TOOLS)
            ModelLoader.setCustomModelResourceLocation(item, 0, new ModelResourceLocation(item.getRegistryName(), "inventory"));
        for (BlockCasing.Variant variant : BlockCasing.Variant.values())
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(ModContent.CASING), variant.ordinal(),
                    new ModelResourceLocation("mmceu:blockcasing_" + variant.getName(), "inventory"));
        ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(ModContent.CONTROLLER), 0,
                new ModelResourceLocation("mmceu:blockcontroller", "inventory"));
        ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(ModContent.FACTORY_CONTROLLER), 0,
                new ModelResourceLocation("mmceu:blockfactorycontroller", "inventory"));
        for (BlockController dedicated : ModContent.DEDICATED_CONTROLLERS) {
            String base = dedicated.isFactory() ? "mmceu:blockfactorycontroller" : "mmceu:blockcontroller";
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(dedicated), 0,
                    new ModelResourceLocation(base, "inventory"));
            ModelLoader.setCustomStateMapper(dedicated, block -> {
                Map<IBlockState, ModelResourceLocation> states = new IdentityHashMap<>();
                block.getBlockState().getValidStates().forEach(state -> {
                    String variant = "facing=" + state.getValue(BlockController.FACING).getName()
                            + ",formed=" + state.getValue(BlockController.FORMED);
                    states.put(state, new ModelResourceLocation(base, variant));
                });
                return states;
            });
        }
        for (BlockStatedComponent component : ModContent.STATED_COMPONENTS) {
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(component), 0,
                    new ModelResourceLocation(component.getRegistryName(), "inventory"));
        }
        for (BlockHatch hatch : ModContent.HATCHES) {
            HatchModelMapper.ModelBinding binding = HatchModelMapper.resolve(hatch.spec());
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(hatch), 0, binding.itemModel);
            ModelLoader.setCustomStateMapper(hatch, block -> {
                Map<IBlockState, ModelResourceLocation> states = new IdentityHashMap<>();
                block.getBlockState().getValidStates().forEach(state -> states.put(state, binding.blockState));
                return states;
            });
        }
    }

    @Override public void inspect(ResourceLocation id) {
        MachineDefinition machine = PreviewMachineBridge.resolve(id);
        if (machine != null) Minecraft.getMinecraft().displayGuiScreen(new com.shiver.mmceu.client.preview.ui.GuiBlueprintInspector(machine));
    }

    @Override public void project(TileController tile) {
        WorldPreviewManager.INSTANCE.projectOrSnapToController(tile.structure().definition, tile.getPos(), tile.facing());
    }

    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        WorldPreviewManager.INSTANCE.onClientTick();
        PreviewSceneCache.tickCleanup();
    }

    @SubscribeEvent public void render(RenderWorldLastEvent event) {
        WorldPreviewManager.INSTANCE.renderWorld(event.getPartialTicks());
        ConstructSelectionRenderer.render(event.getPartialTicks());
    }

    @SubscribeEvent public void unload(WorldEvent.Unload event) {
        if (!event.getWorld().isRemote) return;
        controllers.clear();
        BlockModelHider.CLIENT.clear();
        PreviewSceneCache.clearAll();
        WorldPreviewManager.INSTANCE.onWorldUnload();
        if (GeoModelRegistry.available()) GeckoControllerPipeline.INSTANCE.clear();
    }

    @SubscribeEvent public void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(WorldPreviewManager.INSTANCE::onDisconnect);
    }
}
