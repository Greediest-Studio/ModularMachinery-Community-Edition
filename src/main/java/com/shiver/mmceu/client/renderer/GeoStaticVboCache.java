package com.shiver.mmceu.client.renderer;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Render-thread owned. A lease belongs to a controller, never to an individual frame. */
public final class GeoStaticVboCache implements AutoCloseable {
    public static final int STRIDE = 28; // POSITION_TEX_COLOR_NORMAL

    /** Optional shared CPU metadata, independent of the graphics API and model loader. */
    public interface Layout {}

    /** Static quads first, followed by the moving bones in their rest pose. */
    public static final class Mesh {
        final ByteBuffer vertices;
        final int staticCount, glowCount;
        final Layout layout;

        public Mesh(ByteBuffer vertices, int staticCount) {
            this(vertices, staticCount, 0, null);
        }

        Mesh(ByteBuffer vertices, int staticCount, int glowCount, Layout layout) {
            this.layout = layout;
            this.glowCount = glowCount;
            if (glowCount < 0 || glowCount > staticCount || glowCount % 4 != 0
                    || vertices.remaining() % (4 * STRIDE) != 0 || staticCount < 0
                    || staticCount % 4 != 0 || staticCount > vertices.remaining() / STRIDE) {
                throw new IllegalArgumentException("Invalid quad ranges");
            }
            this.vertices = vertices;
            this.staticCount = staticCount;
        }
    }

    private static final class Key {
        final ResourceLocation model;
        final EnumFacing facing;
        final Object variant;

        Key(ResourceLocation model, EnumFacing facing, Object variant) {
            this.model = Objects.requireNonNull(model);
            this.facing = Objects.requireNonNull(facing);
            this.variant = variant;
        }

        @Override public int hashCode() {
            return (model.hashCode() * 31 + facing.ordinal()) * 31 + Objects.hashCode(variant);
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return facing == key.facing && model.equals(key.model) && Objects.equals(variant, key.variant);
        }
    }

    private static final class Entry {
        final Key key;
        final Layout layout;
        final int handle, staticCount, totalCount, glowCount;
        int references;

        Entry(Key key, Mesh mesh, GpuVboBackend backend) {
            this.key = key;
            layout = mesh.layout;
            glowCount = mesh.glowCount;
            staticCount = mesh.staticCount;
            totalCount = mesh.vertices.remaining() / STRIDE;
            handle = backend.upload(mesh.vertices);
        }
    }

    public final class Lease implements AutoCloseable {
        private Entry entry;
        private Lease(Entry entry) {
            this.entry = entry;
            entry.references++;
        }

        Layout layout() { return entry.layout; }

        void drawGlow(double x, double y, double z) {
            if (valid() && entry.glowCount > 0) {
                backend.draw(entry.handle, entry.glowCount, x, y, z);
            }
        }

        public boolean valid() { return entry != null && entry.references > 0; }
        public int references() { return valid() ? entry.references : 0; }
        public int dynamicVertices() { return entry.totalCount - entry.staticCount; }

        public boolean draw(boolean restPose, double x, double y, double z) {
            if (!valid()) return false;
            int count = restPose ? entry.totalCount : entry.staticCount;
            if (count == 0) return false;
            backend.draw(entry.handle, count, x, y, z);
            return true;
        }

        @Override public void close() {
            Entry old = entry;
            entry = null;
            if (old != null && old.references > 0 && --old.references == 0) {
                entries.remove(old.key);
                backend.delete(old.handle);
            }
        }
    }

    private final GpuVboBackend backend;
    private final Map<Key, Entry> entries = new HashMap<>();

    public GeoStaticVboCache(GpuVboBackend backend) {
        this.backend = Objects.requireNonNull(backend);
    }

    public Lease acquire(ResourceLocation model, EnumFacing facing, Object variant, Supplier<Mesh> bake) {
        Key key = new Key(model, facing, variant);
        Entry entry = entries.get(key);
        if (entry == null) {
            entry = new Entry(key, bake.get(), backend);
            entries.put(key, entry);
        }
        return new Lease(entry);
    }

    public int size() { return entries.size(); }

    /** Invalidates outstanding leases, even if a new resource has the same key and GL name. */
    @Override public void close() {
        for (Entry entry : entries.values()) {
            entry.references = 0;
            backend.delete(entry.handle);
        }
        entries.clear();
    }
}
