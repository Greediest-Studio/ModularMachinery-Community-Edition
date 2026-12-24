package com.shiver.mmceu.client.renderer;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class ControllerRendererPipelineTest {
    private static final ResourceLocation MODEL = new ResourceLocation("mmceu", "forge.geo.json");

    private static final class Backend implements GpuVboBackend {
        final Set<Integer> live = new HashSet<>();
        int uploads, draws, rest;

        @Override public int upload(ByteBuffer data) {
            assertEquals(8 * GeoStaticVboCache.STRIDE, data.remaining());
            live.add(++uploads);
            return uploads;
        }

        @Override public void draw(int handle, int count, double x, double y, double z) {
            assertTrue(live.contains(handle));
            assertTrue(count == 4 || count == 8);
            draws++;
            if (count == 8) rest++;
        }

        @Override public void delete(int handle) { assertTrue(live.remove(handle)); }
    }

    private static final class Model implements ControllerLodRenderer.Model {
        int bakes, writes, draws, glow, last;

        @Override public GeoStaticVboCache.Mesh get() {
            bakes++;
            return new GeoStaticVboCache.Mesh(ByteBuffer.allocateDirect(8 * GeoStaticVboCache.STRIDE), 4);
        }

        @Override public void fill(ByteBuffer data) {
            data.putInt(++writes);
            data.position(data.capacity());
        }

        @Override public void drawDynamic(ByteBuffer data, double x, double y, double z) {
            last = data.getInt(0);
            draws++;
        }

        @Override public void drawBloom(GeoStaticVboCache.Lease mesh, ByteBuffer data, double x, double y, double z) {
            glow++;
        }
    }

    @Test public void twoHundredControllersShareOneBakeUntilFinalReleaseOrReload() {
        Backend gpu = new Backend();
        Model model = new Model();
        GeoStaticVboCache cache = new GeoStaticVboCache(gpu);
        GeoStaticVboCache.Lease[] leases = new GeoStaticVboCache.Lease[200];
        for (int i = 0; i < leases.length; i++) {
            leases[i] = cache.acquire(MODEL, EnumFacing.NORTH, null, model);
            assertTrue(leases[i].draw(false, i, 0, 0));
        }
        assertEquals(200, leases[0].references());
        assertEquals(200, gpu.draws);
        assertEquals(1, model.bakes);
        assertEquals(1, gpu.uploads);
        GeoStaticVboCache.Lease east = cache.acquire(MODEL, EnumFacing.EAST, null, model);
        assertEquals(2, cache.size());
        assertEquals(2, model.bakes);
        for (int i = 1; i < leases.length; i++) leases[i].close();
        assertEquals(1, leases[0].references());
        assertEquals(2, gpu.live.size());
        east.close();
        east.close();
        assertEquals(1, gpu.live.size());
        cache.close();
        assertTrue(gpu.live.isEmpty());
        GeoStaticVboCache.Lease next = cache.acquire(MODEL, EnumFacing.NORTH, null, model);
        assertFalse(leases[0].draw(true, 0, 0, 0));
        leases[0].close();
        assertTrue(next.valid());
        assertEquals(3, model.bakes);
        next.close();
        cache.close();
        assertTrue(gpu.live.isEmpty());
    }

    @Test(timeout = 15000) public void fastProducerCannotRecycleFrontWhileReaderIsDrawing() throws Exception {
        GeoDynamicDoubleBuffer buffer = new GeoDynamicDoubleBuffer(512);
        Set<ByteBuffer> slots = Collections.newSetFromMap(new IdentityHashMap<>());
        int rounds = 50_000;
        FutureTask<Void> producer = new FutureTask<>(() -> {
            for (int n = 1; n <= rounds; n++) {
                while (!buffer.reserve()) {
                    if (Thread.interrupted()) return null;
                    Thread.yield();
                }
                long value = n;
                buffer.publish(target -> {
                    slots.add(target);
                    while (target.hasRemaining()) target.putLong(value);
                });
            }
            return null;
        });
        Thread writer = new Thread(producer, "pose-writer");
        writer.setDaemon(true);
        writer.start();
        try {
            for (int n = 1; n <= rounds; n++) {
                while (!buffer.consume()) {
                    if (producer.isDone()) producer.get();
                    if (Thread.interrupted()) fail("Timed out waiting for pose");
                    Thread.yield();
                }
                assertEquals(n, buffer.sequence());
                ByteBuffer frame = buffer.front();
                assertTrue(frame.isReadOnly());
                assertEquals(512, frame.remaining());
                if ((n & 127) == 0) Thread.yield();
                for (int p = 0; p < 512; p += 8) assertEquals(n, frame.getLong(p));
            }
            producer.get(2, TimeUnit.SECONDS);
            assertEquals(2, slots.size());
            assertFalse(buffer.consume());
        } finally {
            writer.interrupt();
        }
    }

    @Test public void incompleteFramesNeverBecomeVisible() {
        GeoDynamicDoubleBuffer buffer = new GeoDynamicDoubleBuffer(32);
        assertTrue(buffer.reserve());
        assertFalse(buffer.reserve());
        try {
            buffer.publish(target -> {
                target.putInt(123);
                throw new IllegalStateException("aborted");
            });
            fail();
        } catch (IllegalStateException expected) {
            assertEquals("aborted", expected.getMessage());
        }
        assertFalse(buffer.consume());
        assertEquals(0, buffer.front().remaining());
        assertTrue(buffer.reserve());
        buffer.publish(target -> target.putInt(456));
        assertFalse(buffer.reserve());
        assertTrue(buffer.consume());
        assertEquals(456, buffer.front().getInt(0));
    }

    private static ControllerLodRenderer.Controller controller(Model model, int x) {
        return new ControllerLodRenderer.Controller(MODEL, EnumFacing.NORTH, null, model, x, 0, 0,
                new AxisAlignedBB(x - 8, -8, -8, x + 8, 8, 8));
    }

    @Test public void boundsBeforeBakeAndDistanceCadenceIncludingRestPoseAndBloom() {
        Backend gpu = new Backend();
        AtomicReference<Runnable> channel = new AtomicReference<>();
        BloomBridge glow = new BloomBridge(() -> false, () -> channel::set);
        RenderLodPolicy policy = new RenderLodPolicy();
        assertEquals(0, policy.level(48 * 48));
        assertEquals(1, policy.level(48 * 48 + 1));
        assertEquals(1, policy.level(112 * 112));
        assertEquals(2, policy.level(112 * 112 + 1));
        assertEquals(2, new RenderLodPolicy(10, 30, 60_000_000).level(901));
        ControllerLodRenderer renderer = new ControllerLodRenderer(new GeoStaticVboCache(gpu), policy, Runnable::run, glow);
        Model near = new Model(), mid = new Model(), far = new Model(), outside = new Model();
        Predicate<AxisAlignedBB> camera = box -> box.minX < 120;
        List<ControllerLodRenderer.Controller> culled = Collections.singletonList(controller(outside, 130));
        assertEquals(1, renderer.render(culled, camera, 0, 0, 0, 0).frustumCulled);
        assertEquals(0, gpu.uploads);
        assertEquals(0, gpu.draws);
        List<ControllerLodRenderer.Controller> all = Arrays.asList(controller(near, 48), controller(mid, 112),
                controller(far, 125), culled.get(0));
        ControllerLodRenderer.Stats first = renderer.render(all, camera, 0, 0, 0, 0);
        assertEquals(4, first.totalControllers);
        assertEquals(1, first.frustumCulled);
        assertEquals(1, first.lod0Count);
        assertEquals(1, first.lod1Count);
        assertEquals(1, first.lod2Count);
        assertEquals(2, first.dynamicBuildsTriggered);
        assertEquals(3, first.staticVboDraws);
        assertEquals(3, gpu.rest);
        assertEquals(1, first.sharedVboCount);
        assertEquals(1, glow.size());
        channel.get().run();
        assertEquals(1, near.glow);
        assertEquals(0, mid.glow + far.glow + outside.glow);
        for (int i = 1; i <= 4; i++) {
            renderer.render(all, camera, 0, 0, 0, i * 1_000_000_000L / 60);
            assertEquals(i == 4 ? 2 : 1, mid.last);
        }
        assertEquals(5, near.writes);
        assertEquals(2, mid.writes);
        assertEquals(4, mid.draws);
        assertEquals(0, outside.writes + outside.draws + far.writes + far.draws);
        assertEquals(7, gpu.rest);
        assertEquals(15, gpu.draws);
        renderer.render(all, box -> false, 0, 0, 0, 500_000_000);
        channel.get().run();
        assertEquals(1, near.glow);
        assertEquals(15, gpu.draws);
        assertEquals(5, near.writes);
    }

    @Test public void busyWorkerDoesNotBlockDrawingAndMovingFarFreezesToBindPose() {
        Backend gpu = new Backend();
        GeoStaticVboCache cache = new GeoStaticVboCache(gpu);
        AtomicReference<Runnable> pending = new AtomicReference<>();
        ControllerLodRenderer renderer = new ControllerLodRenderer(cache, new RenderLodPolicy(),
                task -> assertTrue(pending.compareAndSet(null, task)), new BloomBridge(() -> false, () -> null));
        Model model = new Model();
        List<ControllerLodRenderer.Controller> tiles = Collections.singletonList(controller(model, 20));
        assertEquals(1, renderer.render(tiles, box -> true, 0, 0, 0, 0).dynamicBuildsTriggered);
        assertEquals(0, renderer.render(tiles, box -> true, 0, 0, 0, 40_000_000).dynamicBuildsTriggered);
        assertEquals(2, gpu.rest);
        pending.getAndSet(null).run();
        renderer.render(tiles, box -> true, 0, 0, 0, 60_000_000);
        assertEquals(1, model.last);
        assertEquals(1, model.draws);
        pending.getAndSet(null).run();
        assertEquals(0, renderer.render(tiles, box -> true, 180, 0, 0, 90_000_000).dynamicBuildsTriggered);
        assertEquals(3, gpu.rest);
        assertEquals(1, model.draws);
        renderer.render(tiles, box -> true, 0, 0, 0, 120_000_000);
        assertEquals(2, model.last);
        cache.close();
        pending.getAndSet(null).run();
        assertTrue(gpu.live.isEmpty());
    }

    @Test public void nonAlignedNegativeSectionsAndOverlappingOwnersOnlyDirtyChangedMasks() {
        BlockModelHider hider = new BlockModelHider();
        BlockPos a = new BlockPos(-17, 15, -1), b = new BlockPos(-16, 16, 0), c = new BlockPos(0, 31, 16);
        long ka = BlockModelHider.section(-17, 15, -1);
        long kb = BlockModelHider.section(-16, 16, 0);
        long kc = BlockModelHider.section(0, 31, 16);
        assertEquals(-32, BlockModelHider.originX(ka));
        assertEquals(-16, BlockModelHider.originZ(ka));
        assertEquals(16, BlockModelHider.originY(kc));
        LongSet dirty = hider.hide(1, Arrays.asList(a, b, b));
        assertEquals(new HashSet<>(Arrays.asList(ka, kb)), dirty);
        assertEquals(Collections.singleton(kc), hider.hide(2, Arrays.asList(b, c)));
        assertTrue(hider.hide(2, Arrays.asList(c, b)).isEmpty());
        for (int x = -32; x < 16; x++) {
            for (int y = 0; y < 32; y++) {
                for (int z = -16; z < 32; z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    assertEquals(p.equals(a) || p.equals(b) || p.equals(c), hider.isHidden(x, y, z));
                }
            }
        }
        assertEquals(Collections.singleton(ka), hider.remove(1));
        assertFalse(hider.isHidden(-17, 15, -1));
        assertTrue(hider.isHidden(-16, 16, 0));
        assertEquals(Collections.singleton(kb), hider.hide(2, Collections.singletonList(c)));
        assertFalse(hider.isHidden(-16, 16, 0));
        assertTrue(hider.remove(1).isEmpty());
        hider.clear();
        assertFalse(hider.isHidden(0, 31, 16));
    }

    @Test public void bloomAbsentBrokenOrShaderDisabledNeverLoadsOrDrawsUnexpectedly() {
        AtomicInteger probes = new AtomicInteger();
        BloomBridge shader = new BloomBridge(() -> true, () -> { probes.incrementAndGet(); return null; });
        BloomBridge missing = new BloomBridge(() -> false, () -> { probes.incrementAndGet(); return null; });
        BloomBridge broken = new BloomBridge(() -> false, () -> {
            probes.incrementAndGet();
            throw new NoClassDefFoundError("optional");
        });
        for (BloomBridge bridge : Arrays.asList(shader, missing, broken)) {
            for (int n = 0; n < 3; n++) {
                bridge.beginFrame();
                bridge.collect(() -> fail("unexpected glow"));
                assertEquals(0, bridge.size());
            }
        }
        assertEquals(2, probes.get());
    }
}
