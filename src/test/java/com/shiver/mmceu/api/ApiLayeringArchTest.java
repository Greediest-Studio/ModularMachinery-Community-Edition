package com.shiver.mmceu.api;

import static org.junit.Assert.*;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.Test;

public class ApiLayeringArchTest {
    private static final String ROOT = "com.shiver.mmceu.";
    private static final List<String> BANNED = Arrays.asList(
            "hellfirepvp.",
            "thaumcraft.",
            "thecodex6824.",
            "github.kasuminova.",
            "kport.",
            "appeng.",
            "mekanism.",
            "crafttweaker.",
            "mezz.jei.",
            "geckolib3.",
            "software.bernie.geckolib3.",
            "mcjty.theoneprobe.",
            ROOT + "compat.",
            ROOT + "client.",
            "net.minecraft.client.",
            "net.minecraftforge.client.",
            "net.minecraftforge.fml.client.");
    private static final List<String> PLATFORM = Arrays.asList(
            "java.",
            "javax.annotation.",
            "net.minecraft.",
            "net.minecraftforge.",
            "com.google.gson.",
            "io.netty.buffer.",
            "it.unimi.dsi.fastutil.");

    @Test
    public void onlyPlatformAndPermittedInternalDependencies() throws Exception {
        Path root = Paths.get("src/main/java/com/shiver/mmceu");
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        List<String> violations = new ArrayList<>();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            for (String layer :
                    Arrays.asList("api", "hatch", "structure", "assembly", "runtime", "machine", "recipe")) {
                List<Path> files;
                try (Stream<Path> stream = Files.walk(root.resolve(layer))) {
                    files = stream.filter(p -> p.toString().endsWith(".java"))
                            .sorted()
                            .toList();
                }
                assertFalse("Empty layer " + layer, files.isEmpty());
                JavacTask task = (JavacTask) compiler.getTask(
                        null,
                        manager,
                        null,
                        Arrays.asList("-proc:none"),
                        null,
                        manager.getJavaFileObjectsFromPaths(files));
                for (CompilationUnitTree source : task.parse()) {
                    String internal = layer.equals("api") ? ROOT + "api." : ROOT;
                    new TreeScanner<Void, Void>() {
                        private void report(String name) {
                            violations.add(source.getSourceFile().getName() + " -> " + name);
                        }

                        @Override
                        public Void visitImport(ImportTree node, Void unused) {
                            String name = node.getQualifiedIdentifier().toString();
                            if (BANNED.stream().anyMatch(name::startsWith)
                                    || (!name.startsWith(internal)
                                            && PLATFORM.stream().noneMatch(name::startsWith))) {
                                report(name);
                            }
                            return null;
                        }

                        @Override
                        public Void visitMemberSelect(MemberSelectTree node, Void unused) {
                            String name = node.toString();
                            if (BANNED.stream().anyMatch(name::startsWith)
                                    || (name.startsWith(ROOT)
                                            && !name.startsWith(internal)
                                            && !(name + ".").equals(internal))) {
                                report(name);
                                return null;
                            }
                            return super.visitMemberSelect(node, unused);
                        }
                    }.scan(source, null);
                }
                System.out.println(layer + " sources scanned: " + files.size());
            }
        }
        assertTrue(String.join("\n", violations), violations.isEmpty());
    }

    private static final java.util.regex.Pattern LEGACY = java.util.regex.Pattern.compile(
            "\\bL?(?:hellfirepvp[./]modularmachinery|github[./]kasuminova|kport|ink[./]ikx|youyihj|com[./]cleanroommc)[./]|mmceu_legacy");

    @Test
    public void allSourcesUseTheModNamespaceAndProductionHasNoLegacyReferences() throws Exception {
        List<String> failures = new ArrayList<>();
        for (String set : Arrays.asList("main", "test")) {
            Path javaRoot = Paths.get("src", set, "java");
            Path mod = javaRoot.resolve("com/shiver/mmceu");
            List<Path> paths;
            try (Stream<Path> files = Files.walk(javaRoot)) {
                paths = files.filter(p -> p.toString().endsWith(".java"))
                        .sorted()
                        .toList();
            }
            assertFalse("Empty source set " + set, paths.isEmpty());
            JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            try (StandardJavaFileManager manager =
                    compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
                JavacTask task = (JavacTask) compiler.getTask(
                        null,
                        manager,
                        null,
                        Arrays.asList("-proc:none"),
                        null,
                        manager.getJavaFileObjectsFromPaths(paths));
                for (CompilationUnitTree unit : task.parse()) {
                    Path file = Paths.get(unit.getSourceFile().toUri())
                            .toAbsolutePath()
                            .normalize();
                    Path relative = javaRoot.toAbsolutePath().relativize(file);
                    String expected = relative.getParent() == null
                            ? ""
                            : relative.getParent().toString().replace(java.io.File.separatorChar, '.');
                    if (!file.startsWith(mod.toAbsolutePath())
                            || !expected.equals(String.valueOf(unit.getPackageName()))) {
                        failures.add(file + " declares " + unit.getPackageName());
                    }
                    if ("main".equals(set)) {
                        java.util.regex.Matcher match = LEGACY.matcher(unit.toString());
                        while (match.find()) {
                            failures.add(file + " references " + match.group());
                        }
                        int line = 0;
                        for (String text : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                            line++;
                            if (LEGACY.matcher(text).find()) {
                                failures.add(file + ":" + line + " " + text.trim());
                            }
                        }
                    }
                }
            }
            System.out.println(set + " Java sources scanned: " + paths.size());
        }
        assertTrue(String.join("\n", failures), failures.isEmpty());
    }
}
