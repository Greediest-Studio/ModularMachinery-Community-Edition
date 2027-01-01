package com.shiver.mmceu.core;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.client.gui.container.ControllerDiagnosticModel;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLang;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.machine.component.ModifierLedger;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.Item;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class LocalizationParityTest {
    private static final Path LANG_DIR = Paths.get("src/main/resources/assets/mmceu/lang");
    private static final Path EN_LANG = LANG_DIR.resolve("en_US.lang");
    private static final Path ZH_LANG = LANG_DIR.resolve("zh_CN.lang");
    private static final Path MAIN_JAVA = Paths.get("src/main/java/com/shiver/mmceu");

    private static final Set<String> VANILLA_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("container.inventory", "gui.done", "commands.generic.permission")));

    private static final Pattern LITERAL_KEY_CALL =
            Pattern.compile("(?:I18n\\.format|I18n\\.hasKey|new\\s+TextComponentTranslation|new\\s+CommandException|"
                    + "new\\s+WrongUsageException|translateToLocal|translateToLocalFormatted|"
                    + "context\\.cancel|TopLang\\.loc|\\bloc|tr\\.format|tr\\.apply)\\(\\s*\"([^\"]+)\"");
    private static final Pattern FAILURE_KEY_RETURN =
            Pattern.compile("failureKey\\(\\)\\s*\\{\\s*return\\s*\"([^\"]+)\"");
    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern CJK_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern TOP_LOC_TOKEN = Pattern.compile("\\{\\*([^*]+)\\*\\}");
    private static final Pattern FORMAT_SPECIFIER = Pattern.compile("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z]");

    private static Map<String, String> enMap;
    private static Map<String, String> zhMap;

    @BeforeClass
    public static void init() throws IOException {
        Bootstrap.register();
        enMap = parseLang(EN_LANG, new ArrayList<>(), new ArrayList<>());
        zhMap = parseLang(ZH_LANG, new ArrayList<>(), new ArrayList<>());
    }

    private static Map<String, String> parseLang(Path file, List<String> duplicates, List<String> malformed)
            throws IOException {
        byte[] raw = Files.readAllBytes(file);
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xEF && (raw[1] & 0xFF) == 0xBB && (raw[2] & 0xFF) == 0xBF) {
            malformed.add(file.getFileName() + ": unexpected UTF-8 BOM");
        }
        String text = new String(raw, StandardCharsets.UTF_8);
        Map<String, String> map = new LinkedHashMap<>();
        int lineNo = 0;
        for (String line : text.split("\\r?\\n", -1)) {
            lineNo++;
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                malformed.add(file.getFileName() + ":" + lineNo + ": " + line);
                continue;
            }
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1);
            if (key.isEmpty()) {
                malformed.add(file.getFileName() + ":" + lineNo + ": empty key");
                continue;
            }
            if (map.put(key, value) != null) {
                duplicates.add(file.getFileName() + ":" + lineNo + ": duplicate key " + key);
            }
        }
        return map;
    }

    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int n = source.length();
        boolean inString = false, inChar = false, inLineComment = false, inBlockComment = false;
        for (int i = 0; i < n; i++) {
            char c = source.charAt(i);
            char next = i + 1 < n ? source.charAt(i + 1) : '\0';
            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                    out.append('\n');
                }
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                } else if (c == '\n') {
                    out.append('\n');
                }
                continue;
            }
            if (inString) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(next);
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (inChar) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(next);
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                }
                continue;
            }
            if (c == '/' && next == '/') {
                inLineComment = true;
                i++;
                continue;
            }
            if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '\'') {
                inChar = true;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static List<Path> javaFiles(Path root) throws IOException {
        try (Stream<Path> stream = Files.walk(root)) {
            return stream.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    @Test
    public void langFilesAreUtf8DuplicateFreeAnd100PercentSymmetric() throws IOException {
        List<String> duplicates = new ArrayList<>();
        List<String> malformed = new ArrayList<>();
        Map<String, String> en = parseLang(EN_LANG, duplicates, malformed);
        Map<String, String> zh = parseLang(ZH_LANG, duplicates, malformed);

        assertTrue("Malformed lang lines:\n" + String.join("\n", malformed), malformed.isEmpty());
        assertTrue("Duplicate lang keys:\n" + String.join("\n", duplicates), duplicates.isEmpty());

        Set<String> missingInZh = new TreeSet<>(en.keySet());
        missingInZh.removeAll(zh.keySet());
        Set<String> missingInEn = new TreeSet<>(zh.keySet());
        missingInEn.removeAll(en.keySet());

        assertTrue(
                "Keys in en_US.lang missing from zh_CN.lang:\n" + String.join("\n", missingInZh),
                missingInZh.isEmpty());
        assertTrue(
                "Keys in zh_CN.lang missing from en_US.lang:\n" + String.join("\n", missingInEn),
                missingInEn.isEmpty());
        assertEquals(en.size(), zh.size());

        List<String> badTopKeys = new ArrayList<>();
        for (Map.Entry<String, String> entry : en.entrySet()) {
            if (entry.getKey().startsWith("top.mmceu.")) {
                if (FORMAT_SPECIFIER.matcher(entry.getValue()).find()) {
                    badTopKeys.add("en_US: " + entry.getKey() + "=" + entry.getValue());
                }
                String zhVal = zh.get(entry.getKey());
                if (zhVal != null && FORMAT_SPECIFIER.matcher(zhVal).find()) {
                    badTopKeys.add("zh_CN: " + entry.getKey() + "=" + zhVal);
                }
            }
        }
        assertTrue(
                "TOP zero-arg keys must not contain printf specifiers:\n" + String.join("\n", badTopKeys),
                badTopKeys.isEmpty());
    }

    @Test
    public void formatArgumentsMatchAcrossLanguages() {
        for (String key : enMap.keySet()) {
            assertEquals(key, placeholders(enMap.get(key)), placeholders(zhMap.get(key)));
        }
    }

    private static List<String> placeholders(String value) {
        List<String> formats = new ArrayList<>();
        Matcher m = FORMAT_SPECIFIER.matcher(value.replace("%%", ""));
        while (m.find()) {
            formats.add(m.group());
        }
        return formats;
    }

    @Test
    public void machineNameFollowsPackPriorityAndKeepsLiteralPercentText() {
        String keys = "pack.machine.hammer=Custom\nmodularmachinery.test_hammer=Legacy\n"
                + "mmceu.test_hammer=Current\nmmceu.test_forge=Forge\npack.machine.fallback=Fallback\n";
        net.minecraft.util.text.translation.LanguageMap.inject(
                new java.io.ByteArrayInputStream(keys.getBytes(StandardCharsets.UTF_8)));
        var hammer = new ResourceLocation("mmceu:test_hammer");
        var forge = new ResourceLocation("mmceu:test_forge");
        var other = new ResourceLocation("mmceu:test_unknown");
        String fallback = "pack.machine.fallback";
        assertEquals(
                "Custom",
                com.shiver.mmceu.structure.spec.MachineMeta.localizedName(hammer, "pack.machine.hammer", fallback));
        assertEquals("Legacy", com.shiver.mmceu.structure.spec.MachineMeta.localizedName(hammer, "", fallback));
        assertEquals("Forge", com.shiver.mmceu.structure.spec.MachineMeta.localizedName(forge, "", fallback));
        assertEquals("Fallback", com.shiver.mmceu.structure.spec.MachineMeta.localizedName(other, "", fallback));
        assertEquals("100% 原文", com.shiver.mmceu.structure.spec.MachineMeta.localizedName(other, "", "100% 原文"));
    }

    @Test
    public void playerFormatsEscapePercentAndTranslateEveryAssemblyOutcome() {
        for (Map<String, String> lang : Arrays.asList(enMap, zhMap)) {
            lang.forEach((key, value) -> assertFalse(
                    key + "=" + value,
                    FORMAT_SPECIFIER
                            .matcher(value.replace("%%", ""))
                            .replaceAll("")
                            .contains("%")));
            assertTrue(String.format(Locale.ROOT, lang.get("jei.mmceu.reuse")).contains("0%"));
            assertTrue(String.format(Locale.ROOT, lang.get("tooltip.machinery.ingredient_array_output"), "test")
                    .contains("test"));
            for (var status : com.shiver.mmceu.assembly.AssemblySession.Status.values()) {
                assertTrue(lang.containsKey(
                        "message.mmceu.assembly.status." + status.name().toLowerCase(Locale.ROOT)));
            }
            for (var mode : com.shiver.mmceu.assembly.AssemblySession.Mode.values()) {
                assertTrue(lang.containsKey(
                        "message.mmceu.assembly.mode." + mode.name().toLowerCase(Locale.ROOT)));
            }
        }
        assertEquals("5.0s (100t)", String.format(Locale.ROOT, enMap.get("jei.mmceu.recipe.time"), 5.0, 100));
        assertEquals("5.0 秒 (100t)", String.format(Locale.ROOT, zhMap.get("jei.mmceu.recipe.time"), 5.0, 100));
    }

    @Test
    public void allLiteralTranslationKeysInSourceExistInBothLangFiles() throws IOException {
        Set<String> missing = new TreeSet<>();
        for (Path file : javaFiles(MAIN_JAVA)) {
            String code = stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            for (Pattern pattern : Arrays.asList(LITERAL_KEY_CALL, FAILURE_KEY_RETURN)) {
                Matcher matcher = pattern.matcher(code);
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (key.isEmpty() || key.endsWith(".") || VANILLA_KEYS.contains(key)) {
                        continue;
                    }
                    if (!key.contains(".")) {
                        continue;
                    }
                    if (!enMap.containsKey(key) || !zhMap.containsKey(key)) {
                        missing.add(key + "  (" + MAIN_JAVA.relativize(file) + ")");
                    }
                }
            }
        }
        assertTrue(
                "Literal translation keys missing from en_US.lang / zh_CN.lang:\n" + String.join("\n", missing),
                missing.isEmpty());
    }

    @Test
    public void casingMetadataKeepsOriginalOrderAndMapsNewNamesAndModels() throws IOException {
        String[] names = {
            "plain", "vent", "firebox", "gearbox", "reinforced", "circuitry",
            "hydraulic_cylinder", "servo", "computer", "quantum_matrix", "singularity_engine", "spacetime_core"
        };
        BlockCasing casing = ModContent.CASING;
        assertEquals(new ResourceLocation("mmceu", "blockcasing"), casing.getRegistryName());
        Path assets = LANG_DIR.getParent();
        var variants = new com.google.gson.JsonParser()
                .parse(new String(
                        Files.readAllBytes(assets.resolve("blockstates/blockcasing.json")), StandardCharsets.UTF_8))
                .getAsJsonObject()
                .getAsJsonObject("variants");
        for (int meta = 0; meta < names.length; meta++) {
            var state = casing.getStateFromMeta(meta);
            String name = state.getValue(BlockCasing.CASING).getName();
            assertEquals(names[meta], name);
            assertEquals(meta, casing.getMetaFromState(state));
            assertEquals(meta, casing.damageDropped(state));
            assertEquals(meta < 6 ? 3.0F : 2.0F, state.getBlockHardness(null, null), 0.0F);
            assertEquals(
                    "mmceu:blockcasing_" + name,
                    variants.getAsJsonObject("casing=" + name).get("model").getAsString());
            assertTrue(Files.isRegularFile(assets.resolve("models/block/blockcasing_" + name + ".json")));
            assertTrue(Files.isRegularFile(assets.resolve("models/item/blockcasing_" + name + ".json")));
        }
    }

    @Test
    public void allRegisteredBlocksItemsHatchesAndConditionsExistInBothLangFiles() {
        Set<String> requiredKeys = new TreeSet<>();

        requiredKeys.add("itemGroup." + ModContent.TAB.getTabLabel());

        requiredKeys.add(ModContent.MACHINE_GLASS.getTranslationKey() + ".name");
        requiredKeys.add(ModContent.CONTROLLER.getTranslationKey() + ".name");
        for (BlockCasing.Variant variant : BlockCasing.Variant.values()) {
            requiredKeys.add(ModContent.CASING.getTranslationKey() + "." + variant.getName() + ".name");
        }

        for (Item item : ModContent.TOOLS) {
            requiredKeys.add(item.getTranslationKey() + ".name");
        }

        ResourceTypeRegistry resources = new ResourceTypeRegistry();
        BuiltinResources.registerAll(resources);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        Set<String> hatchMods = new HashSet<>(Arrays.asList(
                "mekanism",
                "appliedenergistics2",
                "astralsorcery",
                "bloodmagic",
                "botania",
                "thaumcraft",
                "naturesaura",
                "thaumicaugmentation"));
        CompatPluginManager plugins = new CompatPluginManager(hatchMods::contains).registerDefaults();
        plugins.load(resources, hatches);
        assertTrue(
                "Compat plugin failures: " + plugins.failures(),
                plugins.failures().isEmpty());
        assertTrue("Expected built-in + compat hatches", hatches.size() >= 80);

        for (HatchSpec spec : hatches.all()) {
            ResourceLocation normalized = NamespaceAliases.normalize(spec.id());
            requiredKeys.add("tile." + normalized.getNamespace() + "." + normalized.getPath() + ".name");
            for (var tip : spec.tooltips()) {
                requiredKeys.add(tip.key);
                for (Map<String, String> lang : Arrays.asList(enMap, zhMap)) {
                    String line = String.format(Locale.ROOT, lang.get(tip.key), tip.arguments());
                    assertFalse(spec.id().toString(), line.isEmpty());
                    for (long rating : tip.values) {
                        assertTrue(line, line.contains(Long.toString(rating)));
                    }
                }
            }
            String id = spec.id().getPath();
            boolean grouped = id.startsWith("smart_interface")
                    || spec.role() == HatchRole.INPUT
                            && !id.startsWith("energy_")
                            && !id.equals("liquid_energizer_hatch_vacuum")
                            && !id.equals("me_pattern_mirror_image");
            assertEquals(id, grouped, spec.tooltips().stream().anyMatch(t -> t.key.equals("tooltip.groupinput.block")));
            if (id.equals("maintenance_hatch") || id.equals("auto_maintenance_hatch")) {
                // The original maintenance items have no tooltip. Fault messages belong to the controller.
                assertTrue(id, spec.tooltips().isEmpty());
            } else if (!(id.startsWith("me_")
                    || spec.role() == HatchRole.OUTPUT && spec.tier() == com.shiver.mmceu.api.hatch.HatchTier.CUSTOM)) {
                assertFalse(id, spec.tooltips().isEmpty());
            }
        }

        for (BlockingReason r : BlockingReason.values()) {
            requiredKeys.add(ControllerDiagnosticModel.bottleneckKey(r));
            requiredKeys.add(TopLang.bottleneckKey(r));
        }
        for (MachineState s : MachineState.values()) {
            requiredKeys.add(ControllerDiagnosticModel.stateKey(s));
        }
        for (ExecutionSlotPool.SlotState s : ExecutionSlotPool.SlotState.values()) {
            requiredKeys.add(ControllerDiagnosticModel.slotStateKey(s));
        }
        for (ModifierLedger.Layer l : ModifierLedger.Layer.values()) {
            requiredKeys.add(ControllerDiagnosticModel.modifierLayerKey(l));
        }
        for (StructureDiagnostic.FaultKind k : StructureDiagnostic.FaultKind.values()) {
            requiredKeys.add(ControllerDiagnosticModel.faultKindKey(k));
            requiredKeys.add(TopLang.faultKindKey(k));
        }
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            requiredKeys.add("mmce.world_preview.facing." + facing.getName());
        }

        List<String> missing = new ArrayList<>();
        for (String key : requiredKeys) {
            if (!enMap.containsKey(key)) {
                missing.add("en_US missing: " + key);
            }
            if (!zhMap.containsKey(key)) {
                missing.add("zh_CN missing: " + key);
            }
        }
        assertTrue("Registered content / enum keys missing:\n" + String.join("\n", missing), missing.isEmpty());
    }

    @Test
    public void noHardcodedChineseUiTextOrCommandTextComponentString() throws IOException {
        List<String> cjkViolations = new ArrayList<>();
        for (Path file : javaFiles(MAIN_JAVA)) {
            String code = stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            Matcher m = STRING_LITERAL.matcher(code);
            while (m.find()) {
                String literal = m.group(1);
                if (CJK_PATTERN.matcher(literal).find()) {
                    cjkViolations.add(MAIN_JAVA.relativize(file) + " -> \"" + literal + "\"");
                }
            }
        }
        assertTrue(
                "Hardcoded Chinese string literals found in production code:\n" + String.join("\n", cjkViolations),
                cjkViolations.isEmpty());

        List<String> rawCommandStrings = new ArrayList<>();
        for (Path file : javaFiles(MAIN_JAVA.resolve("core/command"))) {
            String code = stripComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (code.contains("TextComponentString")) {
                rawCommandStrings.add(MAIN_JAVA.relativize(file).toString());
            }
        }
        assertTrue(
                "core/command files still using TextComponentString:\n" + String.join("\n", rawCommandStrings),
                rawCommandStrings.isEmpty());
    }

    @Test
    public void diagnosticModelAndTopRenderCleanlyInBothEnglishAndChinese() {
        ControllerDiagnosticModel.Translator enTr = translator(enMap);
        ControllerDiagnosticModel.Translator zhTr = translator(zhMap);

        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.automatic = true;
            TileController tile = f.attach(0, driver);
            f.form();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            tile.metrics().recordActive(3500L);
            tile.modifiers().set(ModifierLedger.Layer.UPGRADE, 7, new ModifierLedger.Factor(0, 0.5, 1.5, 0.8));
            StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
            faults.add(1, 2, 3, StructureDiagnostic.FaultKind.MISSING, "minecraft:iron_block");
            tile.structure().onDiagnosticUpdated(faults.build());
            tile.metrics().update(MachineState.ACTIVE_TICK, BlockingReason.ENERGY_INSUFFICIENT);

            ControllerDiagnosticModel model = ControllerDiagnosticModel.capture(tile);
            for (int tab = 0; tab < 3; tab++) {
                List<String> enRows = model.rows(tab, enTr);
                List<String> zhRows = model.rows(tab, zhTr);
                assertEquals(enRows.size(), zhRows.size());
                assertFalse(enRows.isEmpty());
                for (String row : enRows) {
                    assertFalse(
                            "English diagnostic row contains CJK: " + row,
                            CJK_PATTERN.matcher(row).find());
                    assertFalse("Unresolved key in English row: " + row, row.contains("gui.diagnostic."));
                }
                assertTrue(
                        "Chinese diagnostic tab " + tab + " should contain localized Chinese",
                        zhRows.stream().anyMatch(r -> CJK_PATTERN.matcher(r).find()));
            }

            TopSectionChain chain = TopSectionChain.defaults();
            List<String> rawTop = new ArrayList<>();
            chain.appendController(tile, new TopContext(true, false, false), rawTop::add);
            assertFalse(rawTop.isEmpty());
            for (String line : rawTop) {
                String enLine = expandTop(line, enMap);
                String zhLine = expandTop(line, zhMap);
                assertFalse(
                        "English TOP line contains CJK: " + enLine,
                        CJK_PATTERN.matcher(enLine).find());
                assertFalse("Unresolved TOP token in en: " + enLine, enLine.contains("{*"));
                assertFalse("Unresolved TOP token in zh: " + zhLine, zhLine.contains("{*"));
            }
            assertTrue(
                    "Chinese TOP output should contain Chinese text",
                    rawTop.stream()
                            .map(l -> expandTop(l, zhMap))
                            .anyMatch(s -> CJK_PATTERN.matcher(s).find()));

            for (ControllerDiagnosticModel.Translator tr : Arrays.asList(enTr, zhTr)) {
                assertFalse(tr.format("gui.smartinterface.header").isEmpty());
                assertTrue(tr.format("gui.smartinterface.type", "heat").contains("heat"));
                assertTrue(tr.format("gui.smartinterface.value", "1.25").contains("1.25"));
                assertTrue(tr.format("tile.mmceu.machinefactorycontroller.name", "Blast Furnace")
                        .contains("Blast Furnace"));
                assertTrue(
                        tr.format("command.mmceu.diagnose.result", "mmceu:a", 2).contains("2"));
                assertTrue(tr.format("command.mmceu.hand.block", "minecraft:stone", 0, 1, "{}", "minecraft:stone")
                        .contains("minecraft:stone"));
                assertTrue(tr.format("command.mmceu.perf.summary", 1, 2, 3, 4, 5, 6, 7)
                        .contains("7"));
                assertTrue(tr.format("command.mmceu.perf.entry", 1, "mmceu:a", 0, 64, 0, "1.50")
                        .contains("1.50"));
                assertTrue(tr.format("command.mmceu.reload.success", 0, 1).contains("1"));
                assertTrue(tr.format("command.mmceu.reload.rejected", 2, 0).contains("2"));
                assertTrue(tr.format("tooltip.energyhatch.charge", "100", "200", "FE")
                        .contains("FE"));
            }
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static ControllerDiagnosticModel.Translator translator(Map<String, String> lang) {
        return (key, args) -> {
            String pattern = lang.get(key);
            assertNotNull("Missing lang key during render: " + key, pattern);
            return args.length == 0 ? pattern : String.format(Locale.ROOT, pattern, args);
        };
    }

    private static String expandTop(String line, Map<String, String> lang) {
        Matcher m = TOP_LOC_TOKEN.matcher(line);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String key = m.group(1);
            String value = lang.get(key);
            assertNotNull("Missing TOP lang key: " + key + " in line: " + line, value);
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
