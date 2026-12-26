package com.shiver.mmceu.core.block;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shiver.mmceu.core.MMCEUCreativeTab;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.item.*;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.*;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.BlockControllerBase;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.block.Block;
import net.minecraft.item.*;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class ModContent {
    public static final MMCEUCreativeTab TAB = new MMCEUCreativeTab();
    public static final BlockCasing CASING = new BlockCasing();
    public static final BlockControllerBase CONTROLLER = new BlockControllerBase();
    public static final Item FACTORY_CONTROLLER = new Item()
            .setTranslationKey("mmceu.blockfactorycontroller")
            .setRegistryName("mmceu", "blockfactorycontroller");
    private static final List<BlockController> dedicatedControllers = new ArrayList<>();
    private static final Map<ResourceLocation, BlockController> dedicatedById = new LinkedHashMap<>();
    private static boolean controllersLocked;
    public static final List<BlockController> DEDICATED_CONTROLLERS =
            Collections.unmodifiableList(dedicatedControllers);
    public static final Map<ResourceLocation, BlockController> DEDICATED_CONTROLLER_MAP =
            Collections.unmodifiableMap(dedicatedById);
    private static final List<BlockStatedComponent> statedComponents = new ArrayList<>();
    private static final Map<ResourceLocation, BlockStatedComponent> statedById = new LinkedHashMap<>();
    public static final List<BlockStatedComponent> STATED_COMPONENTS = Collections.unmodifiableList(statedComponents);
    public static final Map<ResourceLocation, BlockStatedComponent> STATED_COMPONENT_MAP =
            Collections.unmodifiableMap(statedById);
    public static final List<BlockHatch> HATCHES = new ArrayList<>();
    public static final ItemModularium MODULARIUM = new ItemModularium();
    public static final Item[] TOOLS = {MODULARIUM, new ItemConstructTool(), FACTORY_CONTROLLER};

    public static BlockStatedComponent registerStatedComponent(ResourceLocation id, boolean colourable) {
        ResourceLocation normalized = NamespaceAliases.normalize(id);
        BlockStatedComponent existing = STATED_COMPONENT_MAP.get(normalized);
        if (existing != null || controllersLocked) {
            return existing;
        }
        BlockStatedComponent block = new BlockStatedComponent(normalized, colourable);
        statedById.put(normalized, block);
        statedComponents.add(block);
        return block;
    }

    public static BlockController controller(ResourceLocation machine, boolean factory) {
        BlockController block = dedicatedById.get(BlockController.registryId(machine, factory));
        return block != null
                        && block.isFactory() == factory
                        && block.boundMachineId().equals(machine)
                ? block
                : null;
    }

    public static ItemStack controllerIcon(com.shiver.mmceu.structure.spec.MachineDefinition machine) {
        BlockController block = controller(machine.meta.id, machine.meta.factoryOnly);
        return block == null ? ItemStack.EMPTY : new ItemStack(block);
    }

    public static boolean controllersLocked() {
        return controllersLocked;
    }

    public static List<BlockController> discoverDedicatedControllers(Path machineryDir) {
        List<BlockController> created = scanDedicatedControllers(machineryDir);
        for (BlockController block : created) {
            addDedicatedController(block);
        }
        return created;
    }

    public static List<BlockController> registerDedicatedController(
            ResourceLocation machineId, String displayName, int color, boolean hasFactory, boolean factoryOnly) {
        if (controllersLocked) {
            return Collections.emptyList();
        }
        List<BlockController> created =
                buildDedicatedControllers(machineId, displayName, color, hasFactory, factoryOnly);
        for (BlockController block : created) {
            addDedicatedController(block);
        }
        return created;
    }

    private static void addDedicatedController(BlockController block) {
        if (controllersLocked) {
            return;
        }
        ResourceLocation reg = block.getRegistryName();
        if (reg == null || DEDICATED_CONTROLLER_MAP.containsKey(reg)) {
            return;
        }
        dedicatedById.put(reg, block);
        dedicatedControllers.add(block);
    }

    public static List<BlockController> scanDedicatedControllers(Path machineryDir) {
        List<BlockController> result = new ArrayList<>();
        if (machineryDir == null || !Files.isDirectory(machineryDir)) {
            return result;
        }
        List<Path> files;
        try (Stream<Path> stream = Files.walk(machineryDir)) {
            files = stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".json"))
                    .filter(p ->
                            !p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".var.json"))
                    .filter(p -> !machineryDir
                            .relativize(p)
                            .toString()
                            .replace('\\', '/')
                            .toLowerCase(Locale.ROOT)
                            .startsWith("variables/"))
                    .sorted()
                    .collect(Collectors.toList());
        } catch (IOException ignored) {
            return result;
        }
        JsonParser parser = new JsonParser();
        Map<ResourceLocation, BlockController> seen = new LinkedHashMap<>();
        for (Path file : files) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement element = parser.parse(reader);
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                String rawId = readString(obj, "registryName", readString(obj, "registryname", null));
                if (rawId == null || rawId.trim().isEmpty()) {
                    continue;
                }
                ResourceLocation id = NamespaceAliases.parse(rawId.trim());
                String display = readString(obj, "localizedname", readString(obj, "localizedName", id.getPath()));
                int color = parseColor(obj);
                boolean factoryOnly = readBool(obj, "factory-only", false);
                boolean hasFactory = factoryOnly
                        || readBool(
                                obj,
                                "has-factory",
                                obj.has("max-threads") || MMCEUConfig.current.factory.enableFactoryControllerByDefault);
                for (BlockController ctrl : buildDedicatedControllers(id, display, color, hasFactory, factoryOnly)) {
                    seen.putIfAbsent(ctrl.getRegistryName(), ctrl);
                }
            } catch (RuntimeException | IOException ignored) {
            }
        }
        result.addAll(seen.values());
        return result;
    }

    public static List<BlockController> buildDedicatedControllers(
            ResourceLocation machineId, String displayName, int color, boolean hasFactory, boolean factoryOnly) {
        List<BlockController> list = new ArrayList<>(2);
        if (!factoryOnly) {
            list.add(BlockController.dedicated(machineId, displayName, color, false));
        }
        if (hasFactory || factoryOnly) {
            list.add(BlockController.dedicated(machineId, displayName, color, true));
        }
        return list;
    }

    private static String readString(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return obj.get(key).getAsString();
    }

    private static boolean readBool(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static int parseColor(JsonObject obj) {
        int fallback = MMCEUConfig.current.client.generalCasingColor & 0xffffff;
        if (!obj.has("color") || !obj.get("color").isJsonPrimitive()) {
            return fallback;
        }
        try {
            if (obj.get("color").getAsJsonPrimitive().isNumber()) {
                return obj.get("color").getAsInt() & 0xffffff;
            }
            String hex = obj.get("color").getAsString().trim().replaceFirst("^(#|0[xX])", "");
            return Integer.parseInt(hex, 16) & 0xffffff;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    @SubscribeEvent
    public void registerBlocks(RegistryEvent.Register<Block> event) {
        if (net.minecraftforge.fml.common.Loader.isModLoaded("crafttweaker")) {
            com.shiver.mmceu.compat.crafttweaker.builder.ScriptBuilders.syncPreInitBlocks();
        }
        event.getRegistry().registerAll(CASING.setCreativeTab(TAB), CONTROLLER.setCreativeTab(TAB));
        for (BlockController dedicated : DEDICATED_CONTROLLERS) {
            event.getRegistry().register(dedicated.setCreativeTab(TAB));
        }
        controllersLocked = true;
        for (BlockStatedComponent component : STATED_COMPONENTS) {
            event.getRegistry().register(component.setCreativeTab(TAB));
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("appliedenergistics2")) {
            com.shiver.mmceu.compat.ae2.AE2CompatPlugin.registerTile();
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("botania")) {
            com.shiver.mmceu.compat.magic.BotaniaPlugin.registerTiles();
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("bloodmagic")) {
            com.shiver.mmceu.compat.magic.BloodMagicPlugin.registerTiles();
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("thaumcraft")) {
            com.shiver.mmceu.compat.magic.ThaumcraftPlugin.registerTiles();
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("astralsorcery")) {
            com.shiver.mmceu.compat.magic.AstralSorceryPlugin.registerTiles();
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("redstoneflux")) {
            com.shiver.mmceu.compat.rf.RFCompatPlugin.registerTiles(HatchRegistry.GLOBAL);
        }
        HatchRegistry.GLOBAL.all().forEach(spec -> {
            BlockHatch block = new BlockHatch(spec);
            HATCHES.add(block);
            event.getRegistry().register(block.setCreativeTab(TAB));
        });
        GameRegistry.registerTileEntity(TileCasing.class, new ResourceLocation("mmceu", "casing"));
        GameRegistry.registerTileEntity(TileHatchStatic.class, new ResourceLocation("mmceu", "hatch_static"));
        GameRegistry.registerTileEntity(TileHatchTickable.class, new ResourceLocation("mmceu", "hatch_tickable"));
    }

    @SubscribeEvent
    public void registerItems(RegistryEvent.Register<Item> event) {
        event.getRegistry()
                .register(
                        new ItemBlock(CASING) {
                            @Override
                            public int getMetadata(int damage) {
                                return damage;
                            }

                            @Override
                            public String getTranslationKey(ItemStack stack) {
                                return super.getTranslationKey() + "."
                                        + CASING.getStateFromMeta(stack.getMetadata())
                                                .getValue(BlockCasing.CASING)
                                                .getName();
                            }
                        }.setHasSubtypes(true).setRegistryName(CASING.getRegistryName()));
        event.getRegistry().register(new ItemBlock(CONTROLLER).setRegistryName(CONTROLLER.getRegistryName()));
        for (BlockController dedicated : DEDICATED_CONTROLLERS) {
            event.getRegistry()
                    .register(
                            new ItemBlock(dedicated) {
                                @SuppressWarnings("deprecation")
                                @Override
                                public String getItemStackDisplayName(ItemStack stack) {
                                    return dedicated.getLocalizedName();
                                }
                            }.setRegistryName(dedicated.getRegistryName()));
        }
        for (BlockStatedComponent component : STATED_COMPONENTS) {
            event.getRegistry().register(new ItemBlock(component).setRegistryName(component.getRegistryName()));
        }
        for (BlockHatch block : HATCHES) {
            event.getRegistry().register(new ItemBlock(block).setRegistryName(block.getRegistryName()));
        }
        for (Item item : TOOLS) {
            event.getRegistry().register(item.setCreativeTab(TAB));
        }
    }
}
