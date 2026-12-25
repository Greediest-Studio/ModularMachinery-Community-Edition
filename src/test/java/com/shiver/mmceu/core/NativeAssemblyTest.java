package com.shiver.mmceu.core;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.structure.compiled.HorizontalRotation;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.event.*;
import org.junit.BeforeClass;
import org.junit.Test;

public class NativeAssemblyTest {
    @BeforeClass
    public static void setup() {
        Bootstrap.register();
    }

    @Test
    public void controllerAlwaysHasTileEntityAndRoundTripsFormedMeta() {
        com.shiver.mmceu.machine.BlockController controller = new com.shiver.mmceu.machine.BlockController();
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            net.minecraft.block.state.IBlockState unformed =
                    controller.getDefaultState().withProperty(com.shiver.mmceu.machine.BlockController.FACING, facing);
            assertFalse(unformed.getValue(com.shiver.mmceu.machine.BlockController.FORMED));
            assertTrue(controller.hasTileEntity(unformed));
            assertSame(unformed, controller.getStateFromMeta(controller.getMetaFromState(unformed)));
            net.minecraft.block.state.IBlockState formed =
                    unformed.withProperty(com.shiver.mmceu.machine.BlockController.FORMED, true);
            assertTrue(controller.hasTileEntity(formed));
            assertSame(formed, controller.getStateFromMeta(controller.getMetaFromState(formed)));
        }
    }

    @Test
    public void blueprintNormalizesLegacyTagsWithoutLosingOtherData() {
        ItemStack stack = new ItemStack(Blocks.STONE);
        stack.getOrCreateSubCompound("display").setString("Name", "custom");
        stack.getTagCompound().setString("dynamicmachine", "modularmachinery:forge");
        assertEquals(new ResourceLocation("mmceu:forge"), ItemBlueprint.getAssociatedMachineKey(stack));
        ItemBlueprint.setAssociatedMachine(stack, new ResourceLocation("modularmachinery:press"));
        assertEquals("mmceu:press", stack.getTagCompound().getString("dynamicmachine"));
        assertEquals("custom", stack.getSubCompound("display").getString("Name"));
    }

    @Test
    public void compiledPreviewIncludesRotatedCoreAndClampedSlices() {
        StructureBlueprint blueprint = StructureBlueprint.builder()
                .place(1, -1, 0, BlockMatcher.wildcard(Blocks.IRON_BLOCK))
                .dynamic(DynamicPatternSpec.builder("tower")
                        .start(0, 1, 1)
                        .step(0, 1, 0)
                        .repeats(1, 3)
                        .place(0, 0, 0, BlockMatcher.of(Blocks.GLASS.getDefaultState()))
                        .build())
                .build();
        MachineDefinition machine = new MachineDefinition(
                new MachineMeta(
                        new ResourceLocation("mmceu:preview_test"),
                        "tower",
                        "tower",
                        0,
                        Collections.emptyList(),
                        1,
                        false),
                blueprint,
                new MachineBehaviorSpec(1, MachineBehaviorSpec.FailurePolicy.RESET, Collections.emptyList(), false),
                new MachineVisualSpec(null, false, null, 0));
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            for (int count : new int[] {0, 2, 5}) {
                int expected = Math.min(3, Math.max(1, count));
                PreviewStructureBuilder.BuildRequest req =
                        new PreviewStructureBuilder.BuildRequest(machine, count, false, 0, 1, facing);
                assertNull(PreviewStructureBuilder.build(req, new AtomicInteger(2)));
                PreviewStructureBuilder.BuildResult result = PreviewStructureBuilder.build(req, new AtomicInteger(1));
                assertEquals(expected, result.getResolvedDynamicPatternSize());
                assertEquals(2 + expected, result.getGrid().getTotalNonEmptyBlocks());
                com.shiver.mmceu.machine.TileController tile = (com.shiver.mmceu.machine.TileController)
                        result.getGrid().getTileEntity(0, 1, 0);
                assertNotNull(tile);
                assertEquals(machine.meta.id, tile.machineId());
                assertSame(facing, tile.facing());
                BlockPos top = new BlockPos(0, expected, 1).rotate(HorizontalRotation.of(facing).rotation);
                assertSame(
                        Blocks.GLASS,
                        result.getGrid()
                                .getBlockState(top.getX(), top.getY() + 1, top.getZ())
                                .getBlock());
            }
        }
    }

    @Test
    public void forgeDiscoversOnlyTheNativeEntryAndBothProxies() throws Exception {
        try (java.io.InputStream tags = getClass().getResourceAsStream("/com/shiver/mmceu/Tags.class")) {
            assertNotNull(tags);
            assertEquals(
                    "Forge ASM must parse the generated class",
                    "com/shiver/mmceu/Tags",
                    new org.objectweb.asm.ClassReader(tags).getClassName());
        }
        List<String> owners = new ArrayList<>();
        try (java.util.stream.Stream<java.nio.file.Path> files =
                java.nio.file.Files.walk(java.nio.file.Paths.get("build/classes/java/main"))) {
            for (java.nio.file.Path p :
                    files.filter(f -> f.toString().endsWith(".class")).toList()) {
                org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
                new org.objectweb.asm.ClassReader(java.nio.file.Files.readAllBytes(p))
                        .accept(
                                node,
                                org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_DEBUG);
                if (node.visibleAnnotations == null) {
                    continue;
                }
                for (org.objectweb.asm.tree.AnnotationNode a : node.visibleAnnotations) {
                    if ("Lnet/minecraftforge/fml/common/Mod;".equals(a.desc)) {
                        owners.add(node.name);
                    }
                }
            }
        }
        assertEquals(Collections.singletonList("com/shiver/mmceu/MMCEUMod"), owners);
        Class<?> entry = com.shiver.mmceu.MMCEUMod.class;
        assertEquals(
                "mmceu",
                entry.getAnnotation(net.minecraftforge.fml.common.Mod.class).modid());
        assertEquals(
                "mmceu",
                entry.getField("instance")
                        .getAnnotation(net.minecraftforge.fml.common.Mod.Instance.class)
                        .value());
        net.minecraftforge.fml.common.SidedProxy proxy =
                entry.getField("proxy").getAnnotation(net.minecraftforge.fml.common.SidedProxy.class);
        assertEquals("com.shiver.mmceu.MMCEUClientProxy", proxy.clientSide());
        assertEquals("com.shiver.mmceu.MMCEUCommonProxy", proxy.serverSide());
        Set<Class<?>> events = new HashSet<>();
        for (java.lang.reflect.Method method : entry.getDeclaredMethods()) {
            if (method.isAnnotationPresent(net.minecraftforge.fml.common.Mod.EventHandler.class)) {
                assertTrue(events.add(method.getParameterTypes()[0]));
            }
        }
        assertEquals(
                new HashSet<>(Arrays.asList(
                        FMLPreInitializationEvent.class,
                        FMLInitializationEvent.class,
                        FMLPostInitializationEvent.class,
                        FMLLoadCompleteEvent.class,
                        FMLServerStartingEvent.class,
                        FMLServerStoppingEvent.class)),
                events);
    }
}
