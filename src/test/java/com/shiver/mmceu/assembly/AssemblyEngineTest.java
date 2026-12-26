package com.shiver.mmceu.assembly;

import static com.shiver.mmceu.assembly.AssemblySession.Mode.*;
import static com.shiver.mmceu.assembly.AssemblySession.Status.*;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.assembly.AssemblySession.Mode;
import com.shiver.mmceu.assembly.source.CompositeMaterialSource;
import com.shiver.mmceu.assembly.source.FluidContainerSource;
import com.shiver.mmceu.assembly.source.MaterialSource;
import com.shiver.mmceu.assembly.source.PlayerInventorySource;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemStackHandler;
import org.junit.BeforeClass;
import org.junit.Test;

public class AssemblyEngineTest {
    private static final UUID PLAYER = new UUID(1, 1);
    private static BlockMatcher stone;
    private static IBlockState air, rock;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        air = Blocks.AIR.getDefaultState();
        rock = Blocks.STONE.getDefaultState();
        stone = BlockMatcher.of(rock);
    }

    private static final class Grid implements AssemblyWorldAccess {
        final IBlockState[] cells = new IBlockState[32 * 256];
        final int[] heights = new int[cells.length];
        int count, writes, reads, attempts;
        boolean loaded = true, permitted = true, refuse;
        NBTTagCompound tile;

        Grid() {
            Arrays.fill(cells, air);
        }

        int index(int x, int y, int z) {
            return y * 256 + z * 16 + x;
        }

        @Override
        public boolean isChunkLoaded(int cx, int cz) {
            return loaded && cx == 0 && cz == 0;
        }

        @Override
        public IBlockState getBlockState(int x, int y, int z) {
            reads++;
            return cells[index(x, y, z)];
        }

        @Override
        public NBTTagCompound getTileNbt(int x, int y, int z) {
            return tile;
        }

        @Override
        public boolean canPlayerEdit(UUID player, int x, int y, int z) {
            return permitted;
        }

        @Override
        public boolean isReplaceable(int x, int y, int z) {
            return cells[index(x, y, z)] == air;
        }

        @Override
        public boolean placeBlock(int x, int y, int z, IBlockState state, NBTTagCompound nbt) {
            attempts++;
            if (refuse) {
                return false;
            }
            int index = index(x, y, z);
            if (cells[index] != air) {
                throw new AssertionError("Overwrote an occupied cell");
            }
            cells[index] = state;
            heights[writes++] = y;
            tile = nbt;
            count++;
            return true;
        }

        @Override
        public boolean removeBlock(int x, int y, int z) {
            attempts++;
            if (refuse) {
                return false;
            }
            int index = index(x, y, z);
            if (cells[index] == air) {
                throw new AssertionError("Removed air");
            }
            cells[index] = air;
            heights[writes++] = y;
            count--;
            return true;
        }
    }

    private static AssemblyPlan one(BlockMatcher matcher) {
        return new AssemblyPlan(CompiledStructure.compile(
                StructureBlueprint.builder().place(1, 1, 1, matcher).build(), EnumFacing.NORTH));
    }

    private static AssemblySession run(Grid world, Mode mode, AssemblyPlan plan, MaterialSource source) {
        AssemblyManager manager = new AssemblyManager();
        AssemblySession task = new AssemblySession(PLAYER, mode, false, plan, 0, 0, 0, source);
        manager.start(task);
        while (manager.activeCount() != 0) {
            manager.tickAll(world);
        }
        return task;
    }

    @Test
    public void interleavedCoreAndSlicesRunInOppositeHeightOrderAndSkipMatches() {
        AssemblyPlan plan = new AssemblyPlan(
                CompiledStructure.compile(
                        StructureBlueprint.builder()
                                .place(1, 7, 1, stone)
                                .place(1, 2, 1, stone)
                                .place(1, 4, 1, stone)
                                .dynamic(DynamicPatternSpec.builder("layers")
                                        .start(2, 5, 2)
                                        .step(0, -2, 0)
                                        .repeats(1, 3)
                                        .place(0, 0, 0, stone)
                                        .build())
                                .build(),
                        EnumFacing.NORTH),
                3);
        Grid world = new Grid();
        world.placeBlock(1, 4, 1, rock, null);
        world.writes = 0;
        ItemStackHandler slots = new ItemStackHandler(1);
        slots.setStackInSlot(0, new ItemStack(Blocks.STONE, 5));
        PlayerInventorySource source = new PlayerInventorySource(slots);
        assertEquals(5, run(world, ASSEMBLE, plan, source).changed());
        assertArrayEquals(new int[] {1, 2, 3, 5, 7}, Arrays.copyOf(world.heights, world.writes));
        assertTrue(slots.getStackInSlot(0).isEmpty());
        world.writes = 0;
        assertEquals(6, run(world, DISASSEMBLE, plan, source).changed());
        assertArrayEquals(new int[] {7, 5, 4, 3, 2, 1}, Arrays.copyOf(world.heights, world.writes));
        assertEquals(6, slots.getStackInSlot(0).getCount());
    }

    private static String reportJson(AssemblySession job) {
        var wire = io.netty.buffer.Unpooled.buffer();
        try {
            new com.shiver.mmceu.core.network.PktAssemblyReport(job).toBytes(wire);
            var received = new com.shiver.mmceu.core.network.PktAssemblyReport();
            received.fromBytes(wire);
            assertFalse(wire.isReadable());
            wire.clear();
            received.toBytes(wire);
            return com.shiver.mmceu.core.network.PacketBufUtil.readUtf8(wire);
        } finally {
            wire.release();
        }
    }

    @Test
    public void firstBlockedCellReportsExactItemOrPartialFluidShortfall() {
        Grid world = new Grid();
        AssemblySession item = run(world, ASSEMBLE, one(stone), new CompositeMaterialSource());
        assertEquals(STOPPED_MISSING_MATERIAL, item.status());
        assertEquals(1, item.shortage().amount);
        assertEquals(1, item.shortage().x);
        assertSame(
                Item.getItemFromBlock(Blocks.STONE),
                item.shortage().material.item().getItem());
        AssemblyPlan water = one(BlockMatcher.wildcard(Blocks.WATER));
        MaterialSource partial = new MaterialSource() {
            @Override
            public int priority() {
                return 0;
            }

            @Override
            public int extractFluid(FluidStack template, int n, boolean simulate) {
                assertTrue(simulate);
                return 375;
            }
        };
        AssemblySession fluid = run(world, ASSEMBLE, water, partial);
        assertEquals(625, fluid.shortage().amount);
        String itemReport = reportJson(item);
        assertTrue(itemReport, itemReport.contains("message.mmceu.assembly.missing_item"));
        assertTrue(
                itemReport, itemReport.contains(item.shortage().material.item().getTranslationKey() + ".name"));
        String fluidReport = reportJson(fluid);
        for (String token : new String[] {
            "mode.assemble", "status.stopped_missing_material", "missing_fluid", "625", WATER.getUnlocalizedName()
        }) {
            assertTrue(fluidReport, fluidReport.contains(token));
        }
        assertSame(WATER, fluid.shortage().material.fluid().getFluid());
        assertEquals(0, world.attempts);
        ItemStackHandler slots = new ItemStackHandler(1);
        slots.setStackInSlot(0, new ItemStack(Items.WATER_BUCKET));
        FluidContainerSource buckets = new FluidContainerSource(slots);
        assertEquals(COMPLETED, run(world, ASSEMBLE, water, buckets).status());
        assertSame(Items.BUCKET, slots.getStackInSlot(0).getItem());
        assertEquals(COMPLETED, run(world, DISASSEMBLE, water, buckets).status());
        assertSame(Items.WATER_BUCKET, slots.getStackInSlot(0).getItem());
    }

    @Test
    public void fullStoragePreservesRemainingCellAndNeverCallsRemoveOnIt() {
        Grid world = new Grid();
        world.placeBlock(1, 1, 1, rock, null);
        world.placeBlock(1, 2, 1, rock, null);
        world.attempts = 0;
        AssemblyPlan plan = new AssemblyPlan(CompiledStructure.compile(
                StructureBlueprint.builder()
                        .place(1, 1, 1, stone)
                        .place(1, 2, 1, stone)
                        .build(),
                EnumFacing.NORTH));
        ItemStackHandler slots = new ItemStackHandler(1);
        slots.setStackInSlot(0, new ItemStack(Blocks.STONE, 63));
        AssemblySession stopped = run(world, DISASSEMBLE, plan, new PlayerInventorySource(slots));
        assertEquals(STOPPED_STORAGE_FULL, stopped.status());
        assertEquals(1, stopped.changed());
        assertEquals(1, stopped.remaining());
        assertEquals(1, world.attempts);
        assertSame(rock, world.getBlockState(1, 1, 1));
        assertEquals(64, slots.getStackInSlot(0).getCount());
    }

    @Test
    public void rejectedRemovalNeverCreditsANetworkAndStaleCapacityRestoresTheCell() {
        Grid world = new Grid();
        world.placeBlock(1, 1, 1, rock, null);
        AssemblyPlan plan = one(stone);
        MaterialSource network = new MaterialSource() {
            @Override
            public int priority() {
                return 100;
            }

            @Override
            public int insertItem(ItemStack stack, boolean simulate) {
                if (simulate) {
                    return 0;
                }
                assertEquals("Only credit the network after a successful removal", 0, world.count);
                return stack.getCount();
            }
        };
        world.refuse = true;
        assertEquals(STOPPED_EDIT_FAILED, run(world, DISASSEMBLE, plan, network).status());
        world.refuse = false;
        AssemblySession task = run(world, DISASSEMBLE, plan, network);
        assertEquals(STOPPED_STORAGE_FULL, task.status());
        assertEquals(0, task.changed());
        assertEquals(1, task.remaining());
        assertEquals(1, world.count);
        assertSame(rock, world.getBlockState(1, 1, 1));
    }

    @Test
    public void unavailabilityProtectionAndEditFailuresHaveNoNetCost() {
        AssemblyPlan plan = one(stone);
        ItemStackHandler slots = new ItemStackHandler(1);
        slots.setStackInSlot(0, new ItemStack(Blocks.STONE));
        PlayerInventorySource source = new PlayerInventorySource(slots);
        Grid world = new Grid();
        world.loaded = false;
        assertEquals(STOPPED_CHUNK_UNLOADED, run(world, ASSEMBLE, plan, source).status());
        assertEquals(0, world.reads);
        world.loaded = true;
        world.permitted = false;
        assertEquals(STOPPED_PERMISSION, run(world, ASSEMBLE, plan, source).status());
        assertEquals(0, world.attempts);
        world.permitted = true;
        world.refuse = true;
        assertEquals(STOPPED_EDIT_FAILED, run(world, ASSEMBLE, plan, source).status());
        assertEquals(1, slots.getStackInSlot(0).getCount());
        world.refuse = false;
        world.placeBlock(1, 1, 1, rock, null);
        world.refuse = true;
        assertEquals(STOPPED_EDIT_FAILED, run(world, DISASSEMBLE, plan, source).status());
        assertEquals(1, slots.getStackInSlot(0).getCount());
        assertEquals(1, world.count);
    }

    @Test
    public void onlyMatchingBlocksReturnTheirActualVariantAndNbtIsChecked() {
        Grid world = new Grid();
        ItemStackHandler slots = new ItemStackHandler(1);
        PlayerInventorySource source = new PlayerInventorySource(slots);
        world.placeBlock(1, 1, 1, Blocks.WOOL.getStateFromMeta(6), null);
        AssemblySession skipped = run(world, ASSEMBLE, one(stone), source);
        assertEquals(COMPLETED, skipped.status());
        assertEquals(0, skipped.changed());
        assertEquals(0, run(world, DISASSEMBLE, one(stone), source).changed());
        assertEquals(
                1,
                run(world, DISASSEMBLE, one(BlockMatcher.wildcard(Blocks.WOOL)), source)
                        .changed());
        assertEquals(6, slots.getStackInSlot(0).getMetadata());
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setString("CustomName", "label");
        ItemStack chest = new ItemStack(Blocks.CHEST);
        chest.setTagInfo("BlockEntityTag", nbt.copy());
        slots.setStackInSlot(0, chest);
        AssemblyPlan plan = one(BlockMatcher.wildcard(Blocks.CHEST).withNbt(nbt));
        assertEquals(1, run(world, ASSEMBLE, plan, source).changed());
        assertEquals(nbt, world.tile);
        world.tile.setString("CustomName", "other");
        assertEquals(0, run(world, DISASSEMBLE, plan, source).changed());
    }

    @Test
    public void sharedBudgetsRotatePlayersEvenWhenSkippingAndReplacingTasks() {
        Grid world = new Grid();
        CompositeMaterialSource empty = new CompositeMaterialSource();
        AssemblyPlan plan = new AssemblyPlan(CompiledStructure.compile(
                StructureBlueprint.builder()
                        .place(1, 1, 1, stone)
                        .place(1, 2, 1, stone)
                        .build(),
                EnumFacing.NORTH));
        AssemblyManager manager = new AssemblyManager(1, 1_000_000, () -> 0L);
        AssemblySession a = new AssemblySession(PLAYER, ASSEMBLE, true, plan, 0, 0, 0, empty);
        AssemblySession b = new AssemblySession(new UUID(1, 2), ASSEMBLE, true, plan, 1, 0, 0, empty);
        manager.start(a);
        manager.start(b);
        assertEquals(1, manager.tickAll(world).visited);
        assertEquals(1, manager.tickAll(world).changed);
        assertEquals(1, a.changed());
        assertEquals(1, b.changed());
        AssemblySession replacement = new AssemblySession(PLAYER, ASSEMBLE, true, plan, 0, 0, 0, empty);
        manager.start(replacement);
        assertEquals(CANCELLED, a.status());
        manager.cancel(b.playerId);
        assertEquals(CANCELLED, b.status());
        assertEquals(0, manager.tickAll(world).changed);
        assertEquals(1, replacement.remaining());
        assertEquals(1, manager.tickAll(world).changed);
        assertEquals(0, manager.activeCount());
        AtomicLong clock = new AtomicLong();
        manager = new AssemblyManager(128, 3, clock::getAndIncrement);
        manager.start(new AssemblySession(PLAYER, DISASSEMBLE, true, plan, 0, 0, 0, empty));
        assertEquals(1, manager.tickAll(world).visited);
        assertEquals(1, manager.activeCount());
    }

    @Test
    public void fullRoundTripConservesEveryFrameWithinOneMillisecond() {
        StructureBlueprint.Builder builder = StructureBlueprint.builder();
        for (int y = 24; y > 0; y--) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    builder.place(x, y, z, stone);
                }
            }
        }
        AssemblyPlan plan = new AssemblyPlan(CompiledStructure.compile(builder.build(), EnumFacing.NORTH));
        assertEquals(6144, plan.size());
        Grid world = new Grid();
        ItemStackHandler slots = new ItemStackHandler(96);
        for (int i = 0; i < slots.getSlots(); i++) {
            slots.setStackInSlot(i, new ItemStack(Blocks.STONE, 64));
        }
        CompositeMaterialSource source = new CompositeMaterialSource(new PlayerInventorySource(slots));
        for (int round = 0; round <= 5; round++) {
            for (Mode mode : Mode.values()) {
                world.writes = 0;
                AssemblyManager manager = new AssemblyManager(128, 1_000_000L);
                AssemblySession task = new AssemblySession(PLAYER, mode, false, plan, 0, 0, 0, source);
                manager.start(task);
                RollingMicrosWindow times = new RollingMicrosWindow(plan.size());
                int stored = 0;
                while (manager.activeCount() > 0) {
                    long start = System.nanoTime();
                    AssemblyManager.TickSummary tick = manager.tickAll(world);
                    long elapsed = System.nanoTime() - start;
                    times.recordNanos(elapsed);
                    assertTrue(tick.visited <= 128);
                    assertTrue(tick.changed <= tick.visited);
                    if (mode == DISASSEMBLE) assertEquals(tick.visited, tick.changed);
                    stored = 0;
                    for (int i = 0; i < slots.getSlots(); i++) {
                        ItemStack stack = slots.getStackInSlot(i);
                        if (!stack.isEmpty()) {
                            assertSame(Item.getItemFromBlock(Blocks.STONE), stack.getItem());
                        }
                        stored += stack.getCount();
                    }
                    assertEquals(plan.size(), stored + world.count);
                }
                assertEquals(COMPLETED, task.status());
                assertEquals(plan.size(), task.changed());
                assertEquals(mode == ASSEMBLE ? plan.size() : 0, world.count);
                for (int i = 0; i < world.writes; i++) {
                    assertEquals(mode == ASSEMBLE ? 1 + i / 256 : 24 - i / 256, world.heights[i]);
                }
                if (round == 5) {
                    RollingMicrosWindow.Snapshot s = times.snapshot();
                    System.out.printf(
                            Locale.ROOT,
                            "%s blocks=%d ticks=%d P50=%.3f P95=%.3f P99=%.3f Max=%.3f us world=%d stored=%d%n",
                            mode,
                            plan.size(),
                            s.count,
                            s.p50Micros,
                            s.p95Micros,
                            s.p99Micros,
                            s.maxMicros,
                            world.count,
                            stored);
                    assertTrue(mode + " Max=" + s.maxMicros + " us", s.maxMicros < 1000.0);
                }
            }
        }
    }

    @Test
    public void completeMaterialCheckPrecedesPlacementAndCanBeDisabled() {
        var config = com.shiver.mmceu.core.config.MMCEUConfig.current.server;
        boolean previous = config.needAllBlocks;
        try {
            AssemblyPlan two = new AssemblyPlan(CompiledStructure.compile(
                    StructureBlueprint.builder()
                            .place(1, 1, 1, stone)
                            .place(1, 2, 1, stone)
                            .build(),
                    EnumFacing.NORTH));
            Grid grid = new Grid();
            var stock = new ItemStackHandler(1);
            stock.setStackInSlot(0, new ItemStack(Blocks.STONE, 1));
            var source = new PlayerInventorySource(stock);
            config.needAllBlocks = true;
            var blocked = run(grid, ASSEMBLE, two, source);
            assertEquals(STOPPED_MISSING_MATERIAL, blocked.status());
            assertEquals(1, blocked.shortage().amount);
            assertEquals(0, grid.count);
            assertEquals(1, stock.getStackInSlot(0).getCount());
            config.needAllBlocks = false;
            var partial = run(grid, ASSEMBLE, two, source);
            assertEquals(COMPLETED, partial.status());
            assertEquals(1, partial.changed());
            assertEquals(1, grid.count);
            assertTrue(stock.getStackInSlot(0).isEmpty());
        } finally {
            config.needAllBlocks = previous;
        }
    }

    @Test
    public void extremeCoordinatesPreserveLayerOrderAndDynamicEnd() {
        var arm = DynamicPatternSpec.builder("wide")
                .start(-1023, 0, -1023)
                .step(1, 0, 0)
                .repeats(1, 2046)
                .place(0, 0, 0, stone);
        arm.end().place(0, 0, 0, BlockMatcher.wildcard(Blocks.GLASS));
        var blueprint = StructureBlueprint.builder()
                .place(1023, 127, 1023, stone)
                .place(-1023, -128, -1023, stone)
                .dynamic(arm.build())
                .build();
        for (var rotation : com.shiver.mmceu.structure.compiled.HorizontalRotation.values()) {
            var structure = CompiledStructure.compile(blueprint, rotation.facing);
            var plan = new AssemblyPlan(structure, 2046);
            assertEquals(2049, plan.size());
            assertEquals(-128, plan.y(0));
            assertEquals(127, plan.y(plan.size() - 1));
            boolean[] visited = new boolean[2047];
            for (int i = 1; i < plan.size() - 1; i++) {
                int x = rotation.inverse().x(plan.x(i), plan.z(i));
                int z = rotation.inverse().z(plan.x(i), plan.z(i));
                assertEquals(0, plan.y(i));
                assertEquals(-1023, z);
                assertFalse(visited[x + 1023]);
                visited[x + 1023] = true;
                assertEquals(
                        x == 1023 ? Blocks.GLASS : Blocks.STONE,
                        plan.target(i).state.getBlock());
            }
        }
    }
}
