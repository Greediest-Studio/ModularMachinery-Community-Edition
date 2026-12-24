package com.shiver.mmceu.client.renderer;

import net.minecraft.util.EnumFacing;
import software.bernie.geckolib3.geo.render.built.GeoBone;
import software.bernie.geckolib3.geo.render.built.GeoCube;
import software.bernie.geckolib3.geo.render.built.GeoModel;
import software.bernie.geckolib3.geo.render.built.GeoQuad;
import software.bernie.geckolib3.geo.render.built.GeoVertex;

import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector3f;
import javax.vecmath.Vector4f;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.shiver.mmceu.client.renderer.GeoStaticVboCache.STRIDE;

/** The worker only sees private transforms and read-only cubes from a separate bind-pose model. */
final class GeckoGeometry implements GeoStaticVboCache.Layout {
    private static final class Part {
        final GeoCube cube;
        final int bone;
        final boolean glow;
        final int count;

        Part(GeoCube cube, int bone, boolean glow) {
            this.cube = cube;
            this.bone = bone;
            this.glow = glow;
            int n = 0;
            for (GeoQuad q : cube.quads) if (q != null) n += q.vertices.length;
            count = n;
        }
    }

    private static final class Transform {
        final Matrix4f model = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        boolean visible;
    }

    private final List<Part> fixed = new ArrayList<>();
    private final List<Part> moving = new ArrayList<>();
    private final EnumFacing facing;
    // A fully static subtree can be skipped as a unit after the bind pose is baked.
    private int[] subtreeEnds = new int[32];
    private int bones;
    private int fixedGlow, movingGlow;

    private GeckoGeometry(EnumFacing facing) {
        this.facing = facing;
    }

    static GeoStaticVboCache.Mesh bake(GeoModelRegistry.Model provider, EnumFacing facing) {
        // The live GeckoLib model may already hold another tile's pose (including GUI previews).
        GeoModel rest = provider.rest();
        if (rest == null) throw new IllegalStateException("Missing bind pose " + provider.getModelLocation());
        StaticModelBones classifier = StaticModelBones.compile(rest, provider.getAnimationFileLocation() == null
                ? null : provider.animations);
        GeckoGeometry geometry = classify(rest, classifier, facing);
        int staticCount = 0, dynamicCount = 0;
        for (Part part : geometry.fixed) {
            staticCount += part.count;
            if (part.glow) geometry.fixedGlow += part.count;
        }
        for (Part part : geometry.moving) {
            dynamicCount += part.count;
            if (part.glow) geometry.movingGlow += part.count;
        }
        ByteBuffer bytes = ByteBuffer.allocateDirect((staticCount + dynamicCount) * STRIDE).order(ByteOrder.nativeOrder());
        Pose bind = geometry.new Pose();
        bind.capture(rest, false);
        bind.write(bytes, geometry.fixed);
        bind.write(bytes, geometry.moving);
        bytes.flip();
        geometry.fixed.clear();
        return new GeoStaticVboCache.Mesh(bytes, staticCount, geometry.fixedGlow, geometry);
    }

    static GeckoGeometry classify(GeoModel rest, StaticModelBones classifier, EnumFacing facing) {
        GeckoGeometry geometry = new GeckoGeometry(facing);
        for (GeoBone bone : rest.topLevelBones) geometry.collect(bone, classifier, false);
        geometry.fixed.sort((a, b) -> Boolean.compare(b.glow, a.glow));
        geometry.moving.sort((a, b) -> Boolean.compare(b.glow, a.glow));
        return geometry;
    }

    int partCount(boolean dynamic) { return (dynamic ? moving : fixed).size(); }
    boolean emissive(boolean dynamic, int index) { return (dynamic ? moving : fixed).get(index).glow; }

    private void collect(GeoBone bone, StaticModelBones classifier, boolean glow) {
        glow |= bone.name.startsWith("emissive") || bone.name.startsWith("bloom");
        int index = bones++;
        if (index == subtreeEnds.length) subtreeEnds = Arrays.copyOf(subtreeEnds, index * 2);
        List<Part> parts = classifier.isStaticBone(bone.name) ? fixed : moving;
        for (GeoCube cube : bone.childCubes) parts.add(new Part(cube, index, glow));
        for (GeoBone child : bone.childBones) collect(child, classifier, glow);
        if (classifier.isStaticSubtree(bone.name)) subtreeEnds[index] = bones;
    }

    int fixedGlow() { return fixedGlow; }
    int movingGlow() { return movingGlow; }

    final class Pose {
        private final Transform[] transforms = new Transform[bones];
        private final MatrixStack stack = new MatrixStack();
        private int next;

        Pose() {
            for (int i = 0; i < bones; i++) transforms[i] = new Transform();
            stack.translate(0.5f, 0.01f, 0.5f);
            switch (facing) {
                case SOUTH -> stack.rotateY((float) Math.PI);
                case WEST -> stack.rotateY((float) (Math.PI / 2));
                case EAST -> stack.rotateY((float) (-Math.PI / 2));
                case UP -> stack.rotateX((float) (Math.PI / 2));
                case DOWN -> stack.rotateX((float) (-Math.PI / 2));
            }
        }

        void capture(GeoModel model, boolean movingOnly) {
            next = 0;
            for (GeoBone bone : model.topLevelBones) capture(bone, true, movingOnly);
        }

        private void capture(GeoBone bone, boolean visible, boolean movingOnly) {
            if (movingOnly && subtreeEnds[next] != 0) {
                next = subtreeEnds[next];
                return;
            }
            Transform transform = transforms[next++];
            stack.push();
            stack.translate(bone);
            stack.moveToPivot(bone);
            stack.rotate(bone);
            stack.scale(bone);
            stack.moveBackFromPivot(bone);
            transform.model.set(stack.getModelMatrix());
            transform.normal.set(stack.getNormalMatrix());
            transform.visible = visible && !bone.isHidden();
            for (int i = 0; i < bone.childBones.size(); i++) {
                capture(bone.childBones.get(i), visible && !bone.childBonesAreHiddenToo(), movingOnly);
            }
            stack.pop();
        }

        void writeDynamic(ByteBuffer target) { write(target, moving); }

        private void write(ByteBuffer out, List<Part> parts) {
            Vector3f normal = stack.getTempRenderNormal();
            Vector4f vertex = stack.getTempRenderVertex();
            stack.push();
            for (int i = 0; i < parts.size(); i++) {
                Part part = parts.get(i);
                Transform transform = transforms[part.bone];
                if (!transform.visible) {
                    // Degenerate quads preserve the shared glow ranges across hidden poses.
                    for (int n = 0; n < part.count * STRIDE; n += 4) out.putInt(0);
                    continue;
                }
                GeoCube cube = part.cube;
                stack.getModelMatrix().set(transform.model);
                stack.getNormalMatrix().set(transform.normal);
                if (cube.rotation.x != 0 || cube.rotation.y != 0 || cube.rotation.z != 0) {
                    stack.moveToPivot(cube);
                    stack.rotate(cube);
                    stack.moveBackFromPivot(cube);
                }
                for (GeoQuad quad : cube.quads) {
                    if (quad == null) continue;
                    normal.set(quad.normal.getX(), quad.normal.getY(), quad.normal.getZ());
                    stack.getNormalMatrix().transform(normal);
                    if (cube.size.y == 0 || cube.size.z == 0) normal.x = Math.abs(normal.x);
                    if (cube.size.x == 0 || cube.size.z == 0) normal.y = Math.abs(normal.y);
                    if (cube.size.x == 0 || cube.size.y == 0) normal.z = Math.abs(normal.z);
                    for (GeoVertex v : quad.vertices) {
                        vertex.set(v.position.getX(), v.position.getY(), v.position.getZ(), 1);
                        stack.getModelMatrix().transform(vertex);
                        out.putFloat(vertex.x).putFloat(vertex.y).putFloat(vertex.z);
                        out.putFloat(v.textureU).putFloat(v.textureV).putInt(-1);
                        out.put((byte) (normal.x * 127)).put((byte) (normal.y * 127))
                                .put((byte) (normal.z * 127)).put((byte) 0);
                    }
                }
            }
            stack.pop();
        }
    }
}
