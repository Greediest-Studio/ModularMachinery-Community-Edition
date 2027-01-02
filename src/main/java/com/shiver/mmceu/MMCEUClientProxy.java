package com.shiver.mmceu;

import com.shiver.mmceu.client.gui.HatchGuiRegistry;
import com.shiver.mmceu.client.gui.hatch.GuiLiquidEnergizer;
import com.shiver.mmceu.client.gui.hatch.GuiSelfCycle;
import com.shiver.mmceu.client.preview.state.PreviewSceneCache;
import com.shiver.mmceu.client.preview.world.WorldPreviewInputHandler;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.client.renderer.BlockModelHider;
import com.shiver.mmceu.client.renderer.ConstructSelectionRenderer;
import com.shiver.mmceu.client.renderer.HatchModelMapper;
import com.shiver.mmceu.client.renderer.StructureVisibility;
import com.shiver.mmceu.client.renderer.geo.GeckoClientBridge;
import com.shiver.mmceu.client.renderer.geo.GeckoSupport;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.block.TileCasing;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.item.ItemConstructTool;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.BlockServiceHatch;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.ControllerSync;
import com.shiver.mmceu.machine.TileController;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.color.BlockColors;
import net.minecraft.client.renderer.color.ItemColors;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.item.Item;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

public final class MMCEUClientProxy extends MMCEUCommonProxy {
    private static final int PURE_WHITE = 0xFFFFFF;
    private final Set<TileController> controllers = Collections.newSetFromMap(new IdentityHashMap<>());

    public static int casingColor() {
        return MMCEUConfig.current.client.generalCasingColor & PURE_WHITE;
    }

    static int resolveColor(int overrideColor) {
        int rgb = overrideColor & PURE_WHITE;
        return rgb != PURE_WHITE ? rgb : casingColor();
    }

    @Override
    public void preInit(@javax.annotation.Nullable CompatPluginManager plugins) {
        preInit();
        if (plugins != null) {
            plugins.registerClient();
        }
    }

    @Override
    public void preInit() {
        HatchGuiRegistry.register("liquid_energizer_hatch", GuiLiquidEnergizer::new);
        HatchGuiRegistry.register("self_cycle_assembly_hatch", GuiSelfCycle::new);
        MinecraftForge.EVENT_BUS.register(this);
        ControllerSync.visualListener((tile, attached) -> {
            if (!GeckoSupport.available()) {
                return;
            }
            if (attached) {
                controllers.add(tile);
                if (tile.structure() != null) {
                    StructureVisibility.update(tile);
                }
            } else if (controllers.remove(tile)) {
                StructureVisibility.remove(tile);
            }
        });
        MinecraftForge.EVENT_BUS.register(WorldPreviewInputHandler.INSTANCE);
        WorldPreviewInputHandler.registerKeyBindings();
        Minecraft mc = Minecraft.getMinecraft();
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(resources -> reload());
        RegistryHolder.GLOBAL.register(next -> mc.addScheduledTask(this::reload));
        if (GeckoSupport.available()) {
            GeckoClientBridge.init();
        }
    }

    @Override
    public void postInit() {
        Minecraft mc = Minecraft.getMinecraft();
        BlockColors blocks = mc.getBlockColors();
        ItemColors items = mc.getItemColors();

        blocks.registerBlockColorHandler(
                (state, world, pos, tint) -> {
                    if (tint != 1) {
                        return -1;
                    }
                    TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
                    return tile instanceof TileCasing ? resolveColor(((TileCasing) tile).color()) : casingColor();
                },
                ModContent.CASING,
                ModContent.MACHINE_GLASS);
        items.registerItemColorHandler(
                (stack, tint) -> tint == 1 ? casingColor() : -1, ModContent.CASING, ModContent.MACHINE_GLASS);

        blocks.registerBlockColorHandler(
                (state, world, pos, tint) -> tint == 1 ? resolveColor(0xffffff) : -1, ModContent.CONTROLLER);
        items.registerItemColorHandler(
                (stack, tint) -> tint == 1 ? resolveColor(0xffffff) : -1, Item.getItemFromBlock(ModContent.CONTROLLER));
        for (BlockController dedicated : ModContent.DEDICATED_CONTROLLERS) {
            registerControllerColors(blocks, items, dedicated);
        }
        for (BlockStatedComponent component : ModContent.STATED_COMPONENTS) {
            if (!component.isColourable()) {
                continue;
            }
            blocks.registerBlockColorHandler((state, world, pos, tint) -> tint == 1 ? casingColor() : -1, component);
            items.registerItemColorHandler((stack, tint) -> tint == 1 ? casingColor() : -1, component);
        }

        items.registerItemColorHandler((stack, tint) -> tint == 0 ? casingColor() : -1, ModContent.MODULARIUM);

        for (BlockHatch hatch : ModContent.HATCHES) {
            blocks.registerBlockColorHandler(
                    (state, world, pos, tint) -> {
                        if (tint != 1) {
                            return -1;
                        }
                        TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
                        int raw = tile instanceof TileHatch
                                ? ((TileHatch) tile).color()
                                : hatch.spec().color();
                        return resolveColor(raw);
                    },
                    hatch);
            items.registerItemColorHandler(
                    (stack, tint) -> tint == 1 ? resolveColor(hatch.spec().color()) : -1, hatch);
        }
    }

    private static void registerControllerColors(BlockColors blocks, ItemColors items, BlockController controller) {
        blocks.registerBlockColorHandler(
                (state, world, pos, tint) -> {
                    if (tint != 1) {
                        return -1;
                    }
                    TileEntity tile = world == null || pos == null ? null : world.getTileEntity(pos);
                    int raw = tile instanceof TileController
                            ? ((TileController) tile).color()
                            : controller.defaultColor();
                    return resolveColor(raw);
                },
                controller);
        items.registerItemColorHandler(
                (stack, tint) -> tint == 1 ? resolveColor(controller.defaultColor()) : -1, controller);
    }

    private void reload() {
        PreviewSceneCache.clearAll();
        WorldPreviewManager.INSTANCE.onResourceReload();
        if (GeckoSupport.available()) {
            GeckoClientBridge.reload();
            for (TileController tile : controllers) {
                if (tile.structure() != null) {
                    StructureVisibility.update(tile);
                }
            }
        }
    }

    @SubscribeEvent
    public void models(ModelRegistryEvent event) {
        for (Item item : ModContent.TOOLS) {
            ModelLoader.setCustomModelResourceLocation(
                    item, 0, new ModelResourceLocation(item.getRegistryName(), "inventory"));
        }
        ModelLoader.setCustomModelResourceLocation(
                Item.getItemFromBlock(ModContent.MACHINE_GLASS),
                0,
                new ModelResourceLocation(ModContent.MACHINE_GLASS.getRegistryName(), "inventory"));
        for (BlockCasing.Variant variant : BlockCasing.Variant.values()) {
            ModelLoader.setCustomModelResourceLocation(
                    Item.getItemFromBlock(ModContent.CASING),
                    variant.ordinal(),
                    new ModelResourceLocation("mmceu:blockcasing_" + variant.getName(), "inventory"));
        }
        ModelLoader.setCustomModelResourceLocation(
                Item.getItemFromBlock(ModContent.CONTROLLER),
                0,
                new ModelResourceLocation("mmceu:blockcontroller", "inventory"));
        ModelLoader.setCustomStateMapper(ModContent.CONTROLLER, block -> {
            Map<IBlockState, ModelResourceLocation> states = new IdentityHashMap<>();
            for (IBlockState state : block.getBlockState().getValidStates()) {
                String variant =
                        "facing=" + state.getValue(BlockController.FACING).getName() + ",formed=false";
                states.put(state, new ModelResourceLocation("mmceu:blockcontroller", variant));
            }
            return states;
        });
        for (BlockController dedicated : ModContent.DEDICATED_CONTROLLERS) {
            String base = "mmceu:blockfactorycontroller";
            ModelLoader.setCustomModelResourceLocation(
                    Item.getItemFromBlock(dedicated), 0, new ModelResourceLocation(base, "inventory"));
            ModelLoader.setCustomStateMapper(dedicated, block -> {
                Map<IBlockState, ModelResourceLocation> states = new IdentityHashMap<>();
                block.getBlockState().getValidStates().forEach(state -> {
                    String variant =
                            "facing=" + state.getValue(BlockController.FACING).getName() + ",formed="
                                    + state.getValue(BlockController.FORMED);
                    states.put(state, new ModelResourceLocation(base, variant));
                });
                return states;
            });
        }
        for (BlockStatedComponent component : ModContent.STATED_COMPONENTS) {
            ModelLoader.setCustomModelResourceLocation(
                    Item.getItemFromBlock(component),
                    0,
                    new ModelResourceLocation(component.getRegistryName(), "inventory"));
        }
        for (BlockHatch hatch : ModContent.HATCHES) {
            HatchModelMapper.ModelBinding binding = HatchModelMapper.resolve(hatch.spec());
            ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(hatch), 0, binding.itemModel);
            // 服务类及自定义状态仓室使用默认状态映射以保留朝向与状态属性
            if (hatch instanceof BlockServiceHatch || hatch.usesDefaultStateMapper()) {
                continue;
            }
            ModelLoader.setCustomStateMapper(hatch, block -> {
                Map<IBlockState, ModelResourceLocation> states = new IdentityHashMap<>();
                for (IBlockState state : block.getBlockState().getValidStates()) {
                    states.put(state, binding.blockState);
                }
                return states;
            });
        }
    }

    @SubscribeEvent
    public void blockTooltip(ItemTooltipEvent event) {
        com.shiver.mmceu.client.BlockTooltips.append(event);
    }

    @SubscribeEvent
    public void upgradeTooltip(ItemTooltipEvent event) {
        if (net.minecraftforge.fml.common.Loader.isModLoaded("crafttweaker")) {
            com.shiver.mmceu.compat.crafttweaker.upgrade.UpgradeDescriptions.appendTooltip(
                    event.getItemStack(), event.getToolTip());
        }
    }

    @SubscribeEvent
    public void constructToolTooltip(ItemTooltipEvent event) {
        if (!(event.getItemStack().getItem() instanceof ItemConstructTool)) {
            return;
        }
        event.getToolTip().add(TextFormatting.GRAY + I18n.format("tooltip.constructtool.creative"));
        event.getToolTip().add(TextFormatting.DARK_GRAY + I18n.format("tooltip.constructtool.selection_hint"));
    }

    @Override
    public int projectedSize(ResourceLocation machine, int dimension) {
        return WorldPreviewManager.INSTANCE.projectedSize(machine, dimension);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        WorldPreviewManager.INSTANCE.onClientTick();
        PreviewSceneCache.tickCleanup();
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        WorldPreviewManager.INSTANCE.renderWorld(event.getPartialTicks());
        ConstructSelectionRenderer.render(event.getPartialTicks());
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (!event.getWorld().isRemote) {
            return;
        }
        controllers.clear();
        BlockModelHider.CLIENT.clear();
        PreviewSceneCache.clearAll();
        WorldPreviewManager.INSTANCE.onWorldUnload();
        if (GeckoSupport.available()) {
            GeckoClientBridge.clear();
        }
    }

    @SubscribeEvent
    public void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(WorldPreviewManager.INSTANCE::onDisconnect);
    }
}
