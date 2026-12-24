package com.shiver.mmceu.compat.crafttweaker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.TraceSignatureVisitor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class CraftTweakerSignatureSnapshotTest {
    private static final Path CLASSES = Paths.get("build/classes/java/main");
    private static final Path SNAPSHOT = Paths.get("src/test/resources/crafttweaker_signature_snapshot.json");
    private static final String REGISTER = "Lcrafttweaker/annotations/ZenRegister;";
    private static final String ZEN = "Lstanhebben/zenscript/annotations/";
    private static final String PRIMER = "mods.modularmachinery.RecipePrimer";
    private static final List<String> MEMBERS = Arrays.asList(
            "ZenMethod", "ZenGetter", "ZenSetter", "ZenProperty", "ZenOperator");
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    // Both the original class and its expansion are keyed by the same script name.
    private static class Snapshot extends TreeMap<String, Map<String, List<String>>> {}

    // Regenerate intentionally with gradlew "-Dmmceu.updateCtSnapshot=true" test --tests "*CraftTweakerSignatureSnapshotTest"
    @Test
    public void registeredSignaturesMatchBaseline() throws IOException {
        List<ClassNode> registrations = readRegistrations();
        Map<String, String> names = new HashMap<>();
        Map<ClassNode, String> contracts = new HashMap<>();
        for (ClassNode node : registrations) {
            AnnotationNode type = annotation(node, ZEN + "ZenClass;");
            AnnotationNode expansion = annotation(node, ZEN + "ZenExpansion;");
            assertTrue("Expected one ZenClass or ZenExpansion on " + node.name, (type != null) ^ (expansion != null));
            String name = (String) attributes(type != null ? type : expansion).get("value");
            assertTrue("Missing Zen name on " + node.name, name != null && !name.isEmpty());
            contracts.put(node, name);
            if (type != null) {
                names.put(node.name, name.replace('.', '/'));
            }
        }

        // Resolve all names before rendering any signature, including forward references in generics.
        SimpleRemapper remapper = new SimpleRemapper(names);
        Snapshot actual = new Snapshot();
        for (ClassNode node : registrations) {
            String name = contracts.get(node);
            String kind = names.containsKey(node.name) ? "ZenClass" : "ZenExpansion";
            Map<String, List<String>> kinds = actual.computeIfAbsent(name, key -> new TreeMap<>());
            assertNull("Duplicate " + kind + " for " + name, kinds.put(kind, members(node, remapper)));
        }

        boolean update = Boolean.getBoolean("mmceu.updateCtSnapshot");
        if (!update) {
            assertTrue("Missing CraftTweaker baseline " + SNAPSHOT, Files.isRegularFile(SNAPSHOT));
            Snapshot expected = JSON.fromJson(new String(Files.readAllBytes(SNAPSHOT), UTF_8), Snapshot.class);
            compare(expected, actual);
        }
        assertEquals("@ZenClass count", 67, names.size());
        assertEquals("@ZenExpansion count", 1, registrations.size() - names.size());
        assertTrue("Missing RecipePrimer expansion", actual.containsKey(PRIMER)
                && actual.get(PRIMER).containsKey("ZenExpansion"));
        assertEquals("RecipePrimer extension methods", 20, actual.get(PRIMER).get("ZenExpansion").stream()
                .filter(member -> member.startsWith("@ZenMethod")).count());

        if (update) {
            Files.createDirectories(SNAPSHOT.getParent());
            Files.write(SNAPSHOT, (JSON.toJson(actual) + "\n").getBytes(UTF_8));
        }
    }

    private static List<ClassNode> readRegistrations() throws IOException {
        List<ClassNode> registrations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(CLASSES)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(node,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                if (annotation(node, REGISTER) != null) {
                    registrations.add(node);
                }
            }
        }
        return registrations;
    }

    private static AnnotationNode annotation(ClassNode node, String descriptor) {
        for (List<AnnotationNode> annotations : Arrays.asList(node.visibleAnnotations, node.invisibleAnnotations)) {
            if (annotations != null) {
                for (AnnotationNode annotation : annotations) {
                    if (descriptor.equals(annotation.desc)) {
                        return annotation;
                    }
                }
            }
        }
        return null;
    }

    private static Map<String, Object> attributes(AnnotationNode annotation) {
        Map<String, Object> values = new TreeMap<>();
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                Object value = annotation.values.get(i + 1);
                // ASM encodes enum values (ZenOperator) as a descriptor and a constant name.
                values.put((String) annotation.values.get(i), value instanceof String[] ? ((String[]) value)[1] : value);
            }
        }
        return values;
    }

    private static List<String> members(ClassNode node, SimpleRemapper remapper) {
        List<String> result = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if ((method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0) {
                continue;
            }
            for (String annotation : annotations(method.visibleAnnotations)) {
                String signature = method.signature == null ? method.desc : method.signature;
                TraceSignatureVisitor trace = new TraceSignatureVisitor(method.access);
                new SignatureReader(remapper.mapSignature(signature, false)).accept(trace);
                String flags = modifiers(method.access) + ((method.access & Opcodes.ACC_VARARGS) != 0 ? "varargs " : "");
                result.add(annotation + flags + method.name + trace.getDeclaration() + " -> " + trace.getReturnType());
            }
        }
        for (FieldNode field : node.fields) {
            for (String annotation : annotations(field.visibleAnnotations)) {
                String signature = field.signature == null ? field.desc : field.signature;
                TraceSignatureVisitor trace = new TraceSignatureVisitor(field.access);
                new SignatureReader(remapper.mapSignature(signature, true)).acceptType(trace);
                String flags = modifiers(field.access) + ((field.access & Opcodes.ACC_FINAL) != 0 ? "final " : "");
                result.add(annotation + flags + field.name + " : " + trace.getDeclaration());
            }
        }
        Collections.sort(result);
        return result;
    }

    private static String modifiers(int access) {
        return ((access & Opcodes.ACC_PUBLIC) == 0 ? "non-public " : "")
                + ((access & Opcodes.ACC_STATIC) == 0 ? "instance " : "static ");
    }

    private static List<String> annotations(List<AnnotationNode> annotations) {
        List<String> result = new ArrayList<>();
        if (annotations == null) {
            return result;
        }
        for (AnnotationNode annotation : annotations) {
            if (!annotation.desc.startsWith(ZEN)) {
                continue;
            }
            String kind = annotation.desc.substring(ZEN.length(), annotation.desc.length() - 1);
            if (MEMBERS.contains(kind)) {
                StringJoiner args = new StringJoiner(", ", "(", ")").setEmptyValue("");
                attributes(annotation).forEach((key, value) -> args.add(key + "=" + JSON.toJson(value)));
                result.add("@" + kind + args + " ");
            }
        }
        return result;
    }

    private static void compare(Snapshot expected, Snapshot actual) {
        if (expected.equals(actual)) {
            return;
        }
        List<String> removed = rows(expected);
        List<String> added = rows(actual);
        // Remove one occurrence at a time so duplicate entries cannot hide a regression.
        removed.removeIf(added::remove);
        StringBuilder diff = new StringBuilder("CraftTweaker signature changes (- baseline, + current)\n");
        removed.forEach(row -> diff.append("- ").append(row).append('\n'));
        added.forEach(row -> diff.append("+ ").append(row).append('\n'));
        if (removed.isEmpty() && added.isEmpty()) {
            diff.append("Snapshot entries must be in lexicographic order.");
        }
        fail(diff.toString());
    }

    private static List<String> rows(Snapshot snapshot) {
        List<String> rows = new ArrayList<>();
        snapshot.forEach((name, kinds) -> kinds.forEach((kind, members) -> {
            String header = name + " @" + kind;
            rows.add(header);
            members.forEach(member -> rows.add(header + " " + member));
        }));
        return rows;
    }
}
