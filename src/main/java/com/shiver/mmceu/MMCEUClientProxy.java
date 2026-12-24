package com.shiver.mmceu;

import com.shiver.mmceu.hatch.TileHatch;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.client.renderer.color.BlockColors;
import net.minecraft.client.renderer.color.ItemColors;

import com.shiver.mmceu.client.gui.PreviewMachineBridge;
import com.shiver.mmceu.client.preview.state.PreviewSceneCache;
import com.shiver.mmceu.client.preview.world.*;
import com.shiver.mmceu.client.renderer.*;
import com.shiver.mmceu.core.block.*;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.item.Item;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.*;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import java.util.*;

public final class MMCEUClientProxy extends MMCEUCommonProxy {
    private final Set<TileController> controllers = Collections.newSetFromMap(new IdentityHashMap<>());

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
        if (GeoModelRegistry.available()) ClientRegistry.bindTileEntitySpecialRenderer(TileController.class,
                new TileEntitySpecialRenderer<TileController>() {
                    @Override public boolean isGlobalRenderer(TileController tile) { return StructureVisibility.visible(tile); }
                    @Override public void render(TileController tile, double x, double y, double z, float ticks, int stage, float alpha) {
                        if (StructureVisibility.visible(tile))
                            GeckoControllerPipeline.INSTANCE.collect(tile, GeoModelRegistry.model(tile.structure().definition));
                    }
                });
    }

    @Override public void postInit() {
        Minecraft mc = Minecraft.getMinecraft();
        BlockColors blocks = mc.getBlockColors();
        ItemColors items = mc.getItemColors();
        blocks.registerBlockColorHandler((state, world, pos, tint) -> {
            TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
            return tile instanceof TileController ? ((TileController) tile).color() : -1;
        }, ModContent.CONTROLLER);
        for (BlockHatch hatch : ModContent.HATCHES) {
            blocks.registerBlockColorHandler((state, world, pos, tint) -> {
                TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
                return tile instanceof TileHatch ? ((TileHatch) tile).color() : hatch.spec().color();
            }, hatch);
            items.registerItemColorHandler((stack, tint) -> hatch.spec().color(), hatch);
        }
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
        for (BlockHatch hatch : ModContent.HATCHES) {
            ModelResourceLocation fallback = new ModelResourceLocation("mmceu:blockcasing_vent", "inventory");
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(hatch), 0, fallback);
            ModelLoader.setCustomStateMapper(hatch, block -> {
                Map<net.minecraft.block.state.IBlockState, ModelResourceLocation> states = new IdentityHashMap<>();
                block.getBlockState().getValidStates().forEach(state ->
                        states.put(state, new ModelResourceLocation("mmceu:blockcasing", "casing=vent")));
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
