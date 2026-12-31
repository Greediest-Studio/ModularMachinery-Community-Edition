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
}
