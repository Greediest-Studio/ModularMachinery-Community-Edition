package com.shiver.mmceu;

import static org.junit.Assert.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.preview.ui.JeiPreviewPanel;
import com.shiver.mmceu.client.renderer.HatchModelMapper;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.magic.*;
import com.shiver.mmceu.compat.magic.astralsorcery.AstralSorceryPlugin;
import com.shiver.mmceu.compat.magic.bloodmagic.BloodMagicPlugin;
import com.shiver.mmceu.compat.magic.botania.BotaniaPlugin;
import com.shiver.mmceu.compat.magic.naturesaura.NaturesAuraPlugin;
import com.shiver.mmceu.compat.magic.thaumcraft.ThaumcraftPlugin;
import com.shiver.mmceu.compat.magic.thaumicaugmentation.ThaumicAugmentationPlugin;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.ParallelRecipeSolver;
import com.shiver.mmceu.recipe.RecipeInventory;
import com.shiver.mmceu.recipe.RecipeQuery;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class AuditRemediationAndRestoreTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static HatchRegistry allHatches() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        new MekanismCompatPlugin().registerResources(types);
        new MekanismCompatPlugin().registerHatches(hatches);
        AE2CompatPlugin ae2 = new AE2CompatPlugin();
        ae2.registerResources(types);
        ae2.registerHatches(hatches);
        new AstralSorceryPlugin().registerHatches(hatches);
        new BloodMagicPlugin().registerHatches(hatches);
        new BotaniaPlugin().registerHatches(hatches);
        new NaturesAuraPlugin().registerHatches(hatches);
        new ThaumcraftPlugin().registerResources(types);
        new ThaumcraftPlugin().registerHatches(hatches);
        new ThaumicAugmentationPlugin().registerHatches(hatches);
        return hatches;
    }

    @Test
    public void everyHatchMapsToAnExistingOriginalBlockstateAndItemModelAndLangKey() throws Exception {
        HatchRegistry hatches = allHatches();
        Path assets = Paths.get("src/main/resources/assets/mmceu");
        String enLang = new String(Files.readAllBytes(assets.resolve("lang/en_US.lang")), StandardCharsets.UTF_8);
        String zhLang = new String(Files.readAllBytes(assets.resolve("lang/zh_CN.lang")), StandardCharsets.UTF_8);

        for (HatchSpec spec : hatches.all()) {
            HatchModelMapper.ModelBinding binding = HatchModelMapper.resolve(spec);
            assertNotEquals(
                    "Hatch must not fall back to blockcasing_vent: " + spec.id(),
                    "blockcasing_vent",
                    binding.itemModel.getPath());

            Path blockstate = assets.resolve("blockstates/" + binding.blockState.getPath() + ".json");
            assertTrue("Missing blockstate for " + spec.id() + ": " + blockstate, Files.isRegularFile(blockstate));
            JsonObject bs = new JsonParser()
                    .parse(new String(Files.readAllBytes(blockstate), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertTrue(
                    "Missing variant '" + binding.blockState.getVariant() + "' in " + blockstate,
                    bs.getAsJsonObject("variants").has(binding.blockState.getVariant()));

            Path itemModel = assets.resolve("models/item/" + binding.itemModel.getPath() + ".json");
            assertTrue("Missing item model for " + spec.id() + ": " + itemModel, Files.isRegularFile(itemModel));

            String langKey =
                    "tile.mmceu." + NamespaceAliases.normalize(spec.id()).getPath() + ".name=";
            assertTrue("Missing en_US.lang key: " + langKey, enLang.contains(langKey));
            assertTrue("Missing zh_CN.lang key: " + langKey, zhLang.contains(langKey));
            assertEquals("Hatch default color should be pure original 0xFFFFFF", 0xFFFFFF, spec.color());
        }
    }

    @Test
    public void blocksRenderInCutoutLayerAndHaveProperTranslationKeys() {
        BlockCasing casing = new BlockCasing();
        var controller = new com.shiver.mmceu.machine.BlockControllerBase();
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        BlockHatch hatch = new BlockHatch(hatches.getById("mmceu:item_input_tiny"));

        assertTrue(casing.canRenderInLayer(casing.getDefaultState(), BlockRenderLayer.CUTOUT));
        assertTrue(controller.canRenderInLayer(controller.getDefaultState(), BlockRenderLayer.CUTOUT));
        assertTrue(hatch.canRenderInLayer(hatch.getDefaultState(), BlockRenderLayer.CUTOUT));
        assertEquals("tile.mmceu.item_input_tiny", hatch.getTranslationKey());
    }

    @Test
    public void retiredContentHasNoClassesAssetsOrTranslations() throws Exception {
        var loader = getClass().getClassLoader();
        assertNull(loader.getResource("com/shiver/mmceu/core/item/ItemBlueprint.class"));
        assertNull(loader.getResource("com/shiver/mmceu/core/command/CommandBlueprint.class"));
        assertNull(loader.getResource("com/shiver/mmceu/core/item/ItemMachineProjector.class"));
        assertNull(loader.getResource("com/shiver/mmceu/compat/magic/ExtraUtils2Plugin.class"));
        var retired = java.util.regex.Pattern.compile(
                "blueprint|machine_?projector|crushing_wheels|grid_power|gridprovider|rainbow");
        Path assets = Paths.get("src/main/resources/assets/mmceu");
        try (Stream<Path> paths = Files.walk(assets)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                assertFalse(
                        file.toString(),
                        retired.matcher(file.getFileName().toString()).find());
                if (file.toString().endsWith(".lang") || file.toString().endsWith(".json")) {
                    assertFalse(
                            file.toString(),
                            retired.matcher(Files.readString(file)).find());
                }
            }
        }
        for (String type : List.of("grid_power", "rainbow")) {
            assertThrows(IllegalArgumentException.class, () -> MagicResourceType.of(type));
        }
    }

    @Test
    public void allCraftingRecipesReferenceValidRegisteredItems() throws Exception {
        HatchRegistry hatches = allHatches();
        Set<String> validMmceuIds = new HashSet<>();
        validMmceuIds.add("mmceu:blockcasing");
        validMmceuIds.add("mmceu:blockcontroller");
        validMmceuIds.add("mmceu:blockfactorycontroller");
        validMmceuIds.add("mmceu:itemmodularium");
        validMmceuIds.add("mmceu:itemconstructtool");
        for (HatchSpec spec : hatches.all()) {
            validMmceuIds.add(NamespaceAliases.normalize(spec.id()).toString());
        }

        Path recipesDir = Paths.get("src/main/resources/assets/mmceu/recipes");
        try (Stream<Path> files = Files.list(recipesDir)) {
            List<Path> list = files.filter(p -> p.toString().endsWith(".json")).toList();
            assertFalse(list.isEmpty());
            for (Path p : list) {
                JsonObject obj = new JsonParser()
                        .parse(new String(Files.readAllBytes(p), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                checkItemId(p.getFileName().toString(), obj.getAsJsonObject("result"), validMmceuIds);
                JsonObject keys = obj.getAsJsonObject("key");
                for (java.util.Map.Entry<String, JsonElement> e : keys.entrySet()) {
                    checkItemId(p.getFileName().toString(), e.getValue().getAsJsonObject(), validMmceuIds);
                }
            }
        }
    }

    private static void checkItemId(String file, JsonObject entry, Set<String> validMmceuIds) {
        if (!entry.has("item")) {
            return;
        }
        String id = entry.get("item").getAsString();
        if (id.startsWith("mmceu:")) {
            assertTrue("Broken recipe " + file + " references unknown item " + id, validMmceuIds.contains(id));
        }
    }

    @Test
    public void machineJsonSupportsLegacyFacesDynamicPatternAndLegacyAliasLookup() throws Exception {
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockinputbus")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockparallelcontroller")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockmanaproviderinput")));

        Path tmp = Files.createTempDirectory("mmceu-json-audit");
        Path machines = Files.createDirectories(tmp.resolve("machinery"));
        Path recipes = Files.createDirectories(tmp.resolve("recipes"));
        String json =
                """
                {
                  "registryname": "legacy_faces_machine",
                  "localizedname": "Legacy Faces",
                  "dynamic-patterns": [
                    {
                      "name": "seg",
                      "faces": ["north"],
                      "minSize": 1,
                      "maxSize": 4,
                      "parts": [
                        {"x": 0, "y": 0, "z": -1, "elements": "minecraft:stone"}
                      ]
                    }
                  ],
                  "parts": [
                    {"x": 1, "y": 0, "z": 0, "elements": "minecraft:iron_block"}
                  ]
                }
                """;
        Files.write(machines.resolve("legacy_faces.json"), json.getBytes(StandardCharsets.UTF_8));
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        DefinitionIRBundle bundle = new ParallelJsonDefinitionLoader(types, 2).loadMachinery(machines);
        assertTrue("Expected valid parse: " + bundle.report.diagnostics, bundle.report.valid());
        assertEquals(1, bundle.machines.size());
        assertEquals(1, bundle.machines.get(0).blueprint.patterns.size());
        assertEquals(-1, bundle.machines.get(0).blueprint.patterns.get(0).dz);
    }

    @Test
    public void parallelControllerHatchCapsEffectiveParallelismAndTileControllerHandlesUnknownMachineNbt() {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        TileHatchStatic parallelTile = new TileHatchStatic(hatches.getById("mmceu:parallel_controller_elite"));
        parallelTile.behavior(ParallelBehavior.class).setParallel(12);
        assertNotNull(parallelTile.getUpdatePacket());

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MachineDefinition def = f.definition;
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            TileController ctrl = new TileController(
                    new MachineDefinition(def.meta, bp, def.behavior, def.visual),
                    EnumFacing.NORTH,
                    f.types,
                    new ControllerFixture.Driver());
            assertEquals(1, ctrl.hatches().effectiveParallelLimit(def.behavior));
            MachineBehaviorSpec spec = new MachineBehaviorSpec(
                    true, 3, 20, def.behavior.failurePolicy, java.util.Collections.emptyList(), false, false);
            assertEquals(3, ctrl.hatches().effectiveParallelLimit(spec));
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return f.getBlockState(x, y, z);
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    return parallelTile;
                }
            };
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            assertEquals(13, ctrl.hatches().effectiveParallelLimit(def.behavior));
            assertEquals(
                    8,
                    ctrl.hatches()
                            .effectiveParallelLimit(new MachineBehaviorSpec(
                                    8, def.behavior.failurePolicy, java.util.Collections.emptyList(), false)));
            assertEquals(
                    1,
                    ctrl.hatches()
                            .effectiveParallelLimit(new MachineBehaviorSpec(
                                    false,
                                    3,
                                    20,
                                    def.behavior.failurePolicy,
                                    java.util.Collections.emptyList(),
                                    false,
                                    false)));
            int cap = ctrl.hatches().effectiveParallelLimit(spec);
            assertEquals(15, cap);
            var query = new RecipeQuery(
                    new RecipeInventory.Builder(f.types).build(),
                    0,
                    0,
                    ctrl.modifiers().resolved(),
                    cap,
                    false,
                    ConditionContext.EMPTY);
            var solver = new ParallelRecipeSolver();
            var primer = RecipeBuilder.newBuilder("ct_default", def.meta.id.toString(), 10);
            assertEquals(15, solver.solve(primer.definition().compile(f.types), query).parallel);
            primer.setMultipleParallelism(3).addMaxParallelism(5).addMaxParallelism(-2);
            assertEquals(48, solver.solve(primer.definition().compile(f.types), query).parallel);
            primer.setMaxParallelism(40);
            assertEquals(40, solver.solve(primer.definition().compile(f.types), query).parallel);
            primer.setParallelized(false);
            assertEquals(1, solver.solve(primer.definition().compile(f.types), query).parallel);
            primer.setParallelized(true).setMultipleParallelism(Integer.MAX_VALUE);
            assertEquals(40, solver.solve(primer.definition().compile(f.types), query).parallel);
            primer.setMultipleParallelism(0).addMaxParallelism(-100);
            assertEquals(1, solver.solve(primer.definition().compile(f.types), query).parallel);
            ctrl.detach();
        }

        TileController orphan = new TileController();
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Machine", "mmceu:removed_machine_from_old_pack");
        tag.setInteger("Facing", 0);
        orphan.readFromNBT(tag);
        assertNull(orphan.structure());
    }

    @Test
    public void controllerAndHatchContainersSupportShiftClick() {
        TileController controller = new TileController();
        InventoryPlayer inv = new InventoryPlayer(null);
        ControllerContainer cc = new ControllerContainer(controller, inv);
        assertEquals(36, cc.inventorySlots.size());
        inv.setInventorySlotContents(0, new ItemStack(Items.IRON_INGOT, 10));
        assertEquals(10, cc.transferStackInSlot(null, 27).getCount());
        assertTrue(cc.getSlot(27).getStack().isEmpty());
        assertEquals(10, cc.getSlot(0).getStack().getCount());
        assertEquals(10, cc.transferStackInSlot(null, 0).getCount());
        assertTrue(cc.getSlot(0).getStack().isEmpty());
        assertEquals(10, cc.getSlot(27).getStack().getCount());
        inv.clear();

        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var bus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        inv.setInventorySlotContents(0, new ItemStack(Items.IRON_INGOT, 10));
        HatchContainer hc = new HatchContainer(bus, inv);
        hc.transferStackInSlot(null, 33);
        assertEquals(10, hc.getSlot(0).getStack().getCount());
        assertTrue(hc.getSlot(33).getStack().isEmpty());

        assertEquals(184, JeiPreviewPanel.PANEL_WIDTH);
        assertEquals(220, JeiPreviewPanel.PANEL_HEIGHT);
    }

    @Test
    public void everyBlockAndItemModelReferencesExistingParentsAndTextures() throws Exception {
        Path assets = Paths.get("src/main/resources/assets/mmceu");
        Path modelsRoot = assets.resolve("models");
        try (Stream<Path> files = Files.walk(modelsRoot)) {
            List<Path> jsons = files.filter(
                            p -> Files.isRegularFile(p) && p.toString().endsWith(".json"))
                    .toList();
            assertFalse(jsons.isEmpty());
            for (Path jsonPath : jsons) {
                JsonObject obj = new JsonParser()
                        .parse(new String(Files.readAllBytes(jsonPath), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                if (obj.has("parent") && obj.get("parent").getAsString().startsWith("mmceu:")) {
                    String rel = obj.get("parent").getAsString().substring("mmceu:".length()) + ".json";
                    assertTrue(
                            "Missing parent model in " + jsonPath + ": " + rel,
                            Files.isRegularFile(modelsRoot.resolve(rel)));
                }
                if (obj.has("textures")) {
                    for (java.util.Map.Entry<String, JsonElement> e :
                            obj.getAsJsonObject("textures").entrySet()) {
                        String val = e.getValue().getAsString();
                        if (val.startsWith("mmceu:")) {
                            String rel = val.substring("mmceu:".length()) + ".png";
                            assertTrue(
                                    "Missing texture in " + jsonPath + ": " + val,
                                    Files.isRegularFile(
                                            assets.resolve("textures").resolve(rel)));
                        }
                    }
                }
            }
        }
    }

    @Test
    public void variablesJsonExpandsInMachineLoaderAndDoesNotFailScan() throws Exception {
        Path tmp = Files.createTempDirectory("mmceu-vars-test");
        Path machines = Files.createDirectories(tmp.resolve("machinery"));
        Path varsDir = Files.createDirectories(machines.resolve("variables"));
        Path recipes = Files.createDirectories(tmp.resolve("recipes"));

        Files.write(
                varsDir.resolve("custom.var.json"),
                """
                {
                  "custom_shell": ["minecraft:stone", "minecraft:cobblestone"],
                  "nested_shell": ["custom_shell", "minecraft:iron_block"]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(
                machines.resolve("var_machine.json"),
                """
                {
                  "registryname": "var_machine",
                  "localizedname": "Variable Machine",
                  "max-parallelism": 16,
                  "parts": [
                    {"x": 1, "y": 0, "z": 0, "elements": "nested_shell"}
                  ]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        DefinitionIRBundle bundle = new ParallelJsonDefinitionLoader(types, 2).loadMachinery(machines);
        assertTrue("Expected valid parse with variables: " + bundle.report.diagnostics, bundle.report.valid());
        assertEquals(1, bundle.machines.size());
        assertEquals(16, bundle.machines.get(0).behavior.defaultParallelLimit);

        Files.write(
                varsDir.resolve("cycle.var.json"),
                """
                { "cyc_a": ["cyc_b"], "cyc_b": ["cyc_a"] }
                """
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(
                machines.resolve("bad_cycle.json"),
                """
                {
                  "registryname": "bad_cycle",
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "cyc_a"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));
        DefinitionIRBundle cyclic = new ParallelJsonDefinitionLoader(types, 2).loadMachinery(machines);
        assertFalse("Cyclic variable must fail validation cleanly", cyclic.report.valid());
    }

    @Test
    public void ae2HatchSlotCountsAndLegacyGasAliasesAndControllerClientUnbindWork() {
        HatchRegistry hatches = allHatches();
        assertEquals(16, hatches.getById("mmceu:me_item_input").guiSchema().filterCount());
        assertEquals(36, hatches.getById("mmceu:me_item_output").guiSchema().filterCount());
        assertEquals(9, hatches.getById("mmceu:me_fluid_input").guiSchema().filterCount());
        assertEquals(9, hatches.getById("mmceu:me_fluid_output").guiSchema().filterCount());
        assertEquals(
                36, hatches.getById("mmceu:me_pattern_provider").guiSchema().filterCount());

        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockgasinputhatch")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockgasoutputhatch")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockmegasinputbus")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockmegasoutputbus")));
        assertTrue(LegacyBlockAliases.isLegacyBlockId(new ResourceLocation("mmceu", "blockmepatternmirrorimage")));

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController ctrl =
                    new TileController(f.definition, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            assertNotNull(ctrl.structure());
            ctrl.handleUpdateTag(new NBTTagCompound());
            assertNull("Removing Machine tag in update packet must unbind client controller", ctrl.structure());
        }
    }

    @Test
    public void deferredControllerNbtSurvivesEarlyChunkLoadAndBindsOnReload() {
        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            TileController savedCtrl =
                    new TileController(f.definition, EnumFacing.EAST, f.types, new ControllerFixture.Driver());
            savedCtrl.setColor(0x123456);
            savedCtrl.setDisabled(true);
            NBTTagCompound persisted = savedCtrl.writeToNBT(new NBTTagCompound());

            TileController early = new TileController();
            early.readFromNBT(persisted);
            assertNull(early.structure());
            assertTrue("Deferred NBT must be retained while unbound", early.hasPendingNbt());

            NBTTagCompound resaved = early.writeToNBT(new NBTTagCompound());
            assertEquals(f.definition.meta.id.toString(), resaved.getString("Machine"));
            assertEquals(EnumFacing.EAST.getHorizontalIndex(), resaved.getInteger("Facing"));
            assertEquals(0x123456, resaved.getInteger("Color"));
            assertTrue(resaved.getBoolean("Disabled"));

            com.shiver.mmceu.recipe.loader.MachineDefinitionIR ir =
                    new com.shiver.mmceu.recipe.loader.MachineDefinitionIR(
                            "deferred",
                            f.definition.meta,
                            f.definition.blueprint,
                            f.definition.behavior,
                            f.definition.visual);
            com.shiver.mmceu.core.registry.RegistrySnapshot snapshot =
                    new com.shiver.mmceu.core.registry.RegistrySnapshotCompiler(
                                    f.types, new com.shiver.mmceu.recipe.adapter.AdapterRegistry(), 1)
                            .compile(new DefinitionIRBundle.Builder().add(ir).build());
            early.onRegistryReloaded(snapshot);
            assertNotNull(early.structure());
            assertFalse(early.hasPendingNbt());
            assertEquals(f.definition.meta.id, early.machineId());
            assertEquals(EnumFacing.EAST, early.facing());
            assertEquals(0x123456, early.color());
            assertFalse(early.canRun());
        }
    }

    @Test
    public void generalCasingColorConfigAndCustomGuiBackgroundsAndJeiCategoriesWork() throws Exception {
        Path tmp = Files.createTempDirectory("mmceu-cfg-gui-test");
        Path cfgFile = tmp.resolve("mmceu.cfg");
        com.shiver.mmceu.core.config.MMCEUConfig cfg = new com.shiver.mmceu.core.config.MMCEUConfig(cfgFile.toFile());
        assertEquals(0xFFFFFF, cfg.client.generalCasingColor);
        cfg.client.generalCasingColor = 0xFF921E;
        cfg.save();
        com.shiver.mmceu.core.config.MMCEUConfig reloaded =
                new com.shiver.mmceu.core.config.MMCEUConfig(cfgFile.toFile());
        assertEquals(0xFF921E, reloaded.client.generalCasingColor);

        com.shiver.mmceu.core.config.MMCEUConfig prev = com.shiver.mmceu.core.config.MMCEUConfig.current;
        try {
            com.shiver.mmceu.core.config.MMCEUConfig.current = reloaded;
            assertEquals(0xFF921E, MMCEUClientProxy.casingColor());
            assertEquals(0xFF921E, MMCEUClientProxy.resolveColor(0xFFFFFF));
            assertEquals(0x00AAFF, MMCEUClientProxy.resolveColor(0x00AAFF));
        } finally {
            com.shiver.mmceu.core.config.MMCEUConfig.current = prev;
        }

        Path machines = Files.createDirectories(tmp.resolve("machinery"));
        Path recipes = Files.createDirectories(tmp.resolve("recipes"));
        Files.write(
                machines.resolve("bg_machine.json"),
                """
                {
                  "registryname": "bg_machine",
                  "localizedname": "BG Machine",
                  "controller-gui-background": "mmceu:textures/gui/custom_ctrl.png",
                  "factory-gui-background": "mmceu:textures/gui/custom_factory.png",
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        DefinitionIRBundle bundle = new ParallelJsonDefinitionLoader(types, 2).loadMachinery(machines);
        assertTrue(bundle.report.diagnostics.toString(), bundle.report.valid());
        assertEquals(
                new ResourceLocation("mmceu", "textures/gui/custom_ctrl.png"),
                bundle.machines.get(0).visual.controllerGuiBackground);
        assertEquals(
                new ResourceLocation("mmceu", "textures/gui/custom_factory.png"),
                bundle.machines.get(0).visual.factoryGuiBackground);

        String mainUid =
                com.shiver.mmceu.client.jei.FlowRecipeCategory.uidFor(new ResourceLocation("mmceu", "arc_furnace"), "");
        String subUid = com.shiver.mmceu.client.jei.FlowRecipeCategory.uidFor(
                new ResourceLocation("mmceu", "arc_furnace"), "alloy");
        assertEquals("modularmachinery.recipes.arc_furnace", mainUid);
        assertEquals("modularmachinery.recipes.arc_furnace.alloy", subUid);
        assertTrue(com.shiver.mmceu.client.jei.FlowRecipeCategory.isMachineRecipeCategory(mainUid));
        assertTrue(com.shiver.mmceu.client.jei.FlowRecipeCategory.isMachineRecipeCategory(subUid));
        assertFalse(com.shiver.mmceu.client.jei.FlowRecipeCategory.isMachineRecipeCategory("mmceu.recipes.legacy"));
        assertFalse(com.shiver.mmceu.client.jei.FlowRecipeCategory.isMachineRecipeCategory("minecraft.smelting"));

        HatchRegistry hatches = allHatches();
        com.shiver.mmceu.hatch.TileHatchTickable life =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:life_essence_input"));
        HatchContainer lifeContainer = new HatchContainer(life, new InventoryPlayer(null));
        assertEquals(1, lifeContainer.hatchItemSlots());
        assertEquals(0L, lifeContainer.syncedData().getLong("Capacity"));

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController ctrl =
                    new TileController(f.definition, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            assertNotNull(ctrl.structure());
            TileController pending = new TileController();
            NBTTagCompound tag = ctrl.writeToNBT(new NBTTagCompound());
            pending.readFromNBT(tag);
            assertTrue(pending.hasPendingNbt());
            pending.handleUpdateTag(new NBTTagCompound());
            assertFalse(pending.hasPendingNbt());
            assertNull(pending.structure());
        }
    }
}
