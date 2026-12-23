package github.kasuminova.mmce.client.preview.render;

import github.kasuminova.mmce.client.preview.data.PreviewBlockAccess;
import github.kasuminova.mmce.client.preview.data.PreviewSubChunk;
import github.kasuminova.mmce.client.preview.data.PreviewVoxelGrid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Pure-CPU two-level 3D-DDA voxel raycaster.
 * <p>
 * Completely eliminates {@code glReadPixels(GL_DEPTH_COMPONENT)} GPU pipeline stalls.
 * Level 1 steps over 16x16x16 sections (skipping empty sections in one step);
 * Level 2 steps voxel-by-voxel inside non-empty sections and verifies exact block collision boxes
 * (stairs, slabs, fences, panes, pipes, etc.).
 */
public final class VoxelRaycaster {
    private static final double EPS = 1.0e-7;

    private VoxelRaycaster() {
    }

    public static final class Ray {
        public final double ox, oy, oz;
        public final double dx, dy, dz;

        public Ray(double ox, double oy, double oz, double dx, double dy, double dz) {
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }
    }

    /**
     * Generates a world-space ray from local viewport coordinates and column-major Projection / ModelView matrices.
     *
     * @param localX    mouse X relative to viewport left [0..viewportW]
     * @param localY    mouse Y relative to viewport top [0..viewportH] (GUI top-down coordinates)
     * @param viewportW viewport width in GUI pixels
     * @param viewportH viewport height in GUI pixels
     */
    @Nullable
    public static Ray screenToWorldRay(double localX, double localY,
                                       double viewportW, double viewportH,
                                       float[] projMatrix, float[] modelViewMatrix) {
        if (viewportW <= 0 || viewportH <= 0) {
            return null;
        }
        double ndcX = (2.0 * localX / viewportW) - 1.0;
        double ndcY = 1.0 - (2.0 * localY / viewportH);

        float[] clip = new float[16];
        PreviewFrustum.multiply4x4(projMatrix, modelViewMatrix, clip);
        double[] inv = invert4x4(clip);
        if (inv == null) {
            return null;
        }

        double[] near = unproject(inv, ndcX, ndcY, -1.0);
        double[] far = unproject(inv, ndcX, ndcY, 1.0);
        if (near == null || far == null) {
            return null;
        }

        double dx = far[0] - near[0];
        double dy = far[1] - near[1];
        double dz = far[2] - near[2];
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < EPS) {
            return null;
        }
        return new Ray(near[0], near[1], near[2], dx / len, dy / len, dz / len);
    }

    /**
     * Casts a ray through {@link PreviewVoxelGrid} constrained to {@code [minVisibleY, maxVisibleY]}.
     *
     * @param useExactBlockCollision if true, uses {@code collisionRayTrace} with lazy World adapter for multi-box blocks (stairs, fences);
     *                               if false, tests against {@link IBlockState#getBoundingBox} (unit-test friendly without DummyWorld).
     */
    @Nullable
    public static RayTraceResult raycast(@Nonnull PreviewVoxelGrid grid,
                                         @Nonnull PreviewBlockAccess blockAccess,
                                         @Nonnull Ray ray,
                                         int minVisibleY,
                                         int maxVisibleY,
                                         boolean useExactBlockCollision) {
        BlockPos wMin = grid.getWorldMin();
        BlockPos wMax = grid.getWorldMax();

        int effMinY = Math.max(wMin.getY(), minVisibleY);
        int effMaxY = Math.min(wMax.getY(), maxVisibleY);
        if (effMinY > effMaxY) {
            return null;
        }

        double boxMinX = wMin.getX();
        double boxMinY = effMinY;
        double boxMinZ = wMin.getZ();
        double boxMaxX = wMax.getX() + 1.0;
        double boxMaxY = effMaxY + 1.0;
        double boxMaxZ = wMax.getZ() + 1.0;

        double[] tRange = intersectAABB(ray, boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ);
        if (tRange == null) {
            return null;
        }

        double tStart = Math.max(0.0, tRange[0]);
        double tEnd = tRange[1];
        if (tStart > tEnd) {
            return null;
        }

        // Level-1 DDA on 16x16x16 sections
        double startX = ray.ox + ray.dx * (tStart + 1.0e-5);
        double startY = ray.oy + ray.dy * (tStart + 1.0e-5);
        double startZ = ray.oz + ray.dz * (tStart + 1.0e-5);

        int sx = ((int) Math.floor(startX)) >> PreviewSubChunk.SECTION_SHIFT;
        int sy = ((int) Math.floor(startY)) >> PreviewSubChunk.SECTION_SHIFT;
        int sz = ((int) Math.floor(startZ)) >> PreviewSubChunk.SECTION_SHIFT;

        int stepX = ray.dx > 0 ? 1 : (ray.dx < 0 ? -1 : 0);
        int stepY = ray.dy > 0 ? 1 : (ray.dy < 0 ? -1 : 0);
        int stepZ = ray.dz > 0 ? 1 : (ray.dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(16.0 / ray.dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(16.0 / ray.dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(16.0 / ray.dz);

        double nextBoundaryX = stepX > 0 ? ((sx + 1) << 4) : (sx << 4);
        double nextBoundaryY = stepY > 0 ? ((sy + 1) << 4) : (sy << 4);
        double nextBoundaryZ = stepZ > 0 ? ((sz + 1) << 4) : (sz << 4);

        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : (nextBoundaryX - ray.ox) / ray.dx;
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY : (nextBoundaryY - ray.oy) / ray.dy;
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (nextBoundaryZ - ray.oz) / ray.dz;

        int minSX = grid.getSecMinX();
        int maxSX = minSX + grid.getSecSizeX() - 1;
        int minSY = effMinY >> PreviewSubChunk.SECTION_SHIFT;
        int maxSY = effMaxY >> PreviewSubChunk.SECTION_SHIFT;
        int minSZ = grid.getSecMinZ();
        int maxSZ = minSZ + grid.getSecSizeZ() - 1;

        double tCurrent = tStart;
        int maxSectionSteps = grid.getSecSizeX() + grid.getSecSizeY() + grid.getSecSizeZ() + 8;

        for (int sStep = 0; sStep < maxSectionSteps && tCurrent <= tEnd; sStep++) {
            double tNextSection = Math.min(tEnd, Math.min(tMaxX, Math.min(tMaxY, tMaxZ)));

            if (sx >= minSX && sx <= maxSX && sy >= minSY && sy <= maxSY && sz >= minSZ && sz <= maxSZ) {
                PreviewSubChunk section = grid.getSection(sx, sy, sz);
                if (section != null && !section.isEmpty()) {
                    RayTraceResult hit = raycastSection(
                        section, blockAccess, ray, tCurrent, tNextSection, effMinY, effMaxY, useExactBlockCollision
                    );
                    if (hit != null) {
                        return hit;
                    }
                }
            }

            // Advance Level-1 DDA to next section
            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                tCurrent = tMaxX;
                sx += stepX;
                tMaxX += tDeltaX;
            } else if (tMaxY <= tMaxZ) {
                tCurrent = tMaxY;
                sy += stepY;
                tMaxY += tDeltaY;
            } else {
                tCurrent = tMaxZ;
                sz += stepZ;
                tMaxZ += tDeltaZ;
            }
        }
        return null;
    }

    @Nullable
    private static RayTraceResult raycastSection(PreviewSubChunk section,
                                                 PreviewBlockAccess blockAccess,
                                                 Ray ray,
                                                 double tEnter,
                                                 double tExit,
                                                 int effMinY,
                                                 int effMaxY,
                                                 boolean useExactBlockCollision) {
        double epsT = Math.min(tEnter + 1.0e-5, tExit);
        int wx = (int) Math.floor(ray.ox + ray.dx * epsT);
        int wy = (int) Math.floor(ray.oy + ray.dy * epsT);
        int wz = (int) Math.floor(ray.oz + ray.dz * epsT);

        int originX = section.originX;
        int originY = section.originY;
        int originZ = section.originZ;

        int lx = clamp(wx - originX, 0, 15);
        int ly = clamp(wy - originY, 0, 15);
        int lz = clamp(wz - originZ, 0, 15);
        wx = originX + lx;
        wy = originY + ly;
        wz = originZ + lz;

        int stepX = ray.dx > 0 ? 1 : (ray.dx < 0 ? -1 : 0);
        int stepY = ray.dy > 0 ? 1 : (ray.dy < 0 ? -1 : 0);
        int stepZ = ray.dz > 0 ? 1 : (ray.dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / ray.dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / ray.dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / ray.dz);

        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : ((stepX > 0 ? wx + 1 : wx) - ray.ox) / ray.dx;
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY : ((stepY > 0 ? wy + 1 : wy) - ray.oy) / ray.dy;
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : ((stepZ > 0 ? wz + 1 : wz) - ray.oz) / ray.dz;

        double tCur = tEnter;
        BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();

        for (int vStep = 0; vStep < 54; vStep++) {
            if (lx < 0 || lx > 15 || ly < 0 || ly > 15 || lz < 0 || lz > 15) {
                break;
            }
            double tNext = Math.min(tExit, Math.min(tMaxX, Math.min(tMaxY, tMaxZ)));

            if (wy >= effMinY && wy <= effMaxY) {
                int idx = PreviewSubChunk.localIndex(lx, ly, lz);
                if (section.isNonEmptyByIndex(idx)) {
                    IBlockState state = section.getBlockStateByIndex(idx);
                    if (state.getBlock() != Blocks.AIR) {
                        mPos.setPos(wx, wy, wz);
                        RayTraceResult exact = testBlockCollision(blockAccess, state, mPos, ray, tCur, tNext, useExactBlockCollision);
                        if (exact != null) {
                            return exact;
                        }
                    }
                }
            }

            if (tNext >= tExit) {
                break;
            }

            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                tCur = tMaxX;
                lx += stepX;
                wx += stepX;
                tMaxX += tDeltaX;
            } else if (tMaxY <= tMaxZ) {
                tCur = tMaxY;
                ly += stepY;
                wy += stepY;
                tMaxY += tDeltaY;
            } else {
                tCur = tMaxZ;
                lz += stepZ;
                wz += stepZ;
                tMaxZ += tDeltaZ;
            }
        }
        return null;
    }

    @Nullable
    private static RayTraceResult testBlockCollision(PreviewBlockAccess access,
                                                     IBlockState state,
                                                     BlockPos.MutableBlockPos pos,
                                                     Ray ray,
                                                     double tEnter,
                                                     double tExit,
                                                     boolean useExactBlockCollision) {
        double padStart = Math.max(0.0, tEnter - 0.05);
        double padEnd = tExit + 0.05;
        Vec3d start = new Vec3d(ray.ox + ray.dx * padStart, ray.oy + ray.dy * padStart, ray.oz + ray.dz * padStart);
        Vec3d end = new Vec3d(ray.ox + ray.dx * padEnd, ray.oy + ray.dy * padEnd, ray.oz + ray.dz * padEnd);

        // Fast exact path for full cubes (zero World lookup)
        if (PreviewSubChunk.isStateOpaqueForCulling(state)) {
            AxisAlignedBB box = new AxisAlignedBB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0);
            RayTraceResult res = box.calculateIntercept(start, end);
            if (res != null) {
                return new RayTraceResult(res.hitVec, res.sideHit, pos.toImmutable());
            }
            return null;
        }

        BlockPos immutablePos = pos.toImmutable();
        if (useExactBlockCollision) {
            try {
                World world = access.getOrCreateDummyWorld();
                IBlockState actual = state.getActualState(world, immutablePos);
                RayTraceResult res = actual.collisionRayTrace(world, immutablePos, start, end);
                if (res != null) {
                    return res;
                }
            } catch (Throwable ignored) {
            }
        }

        // Fallback to block's bounding box via lightweight IBlockAccess
        try {
            AxisAlignedBB localBox = state.getBoundingBox(access, immutablePos);
            if (localBox != null) {
                RayTraceResult res = localBox.offset(immutablePos).calculateIntercept(start, end);
                if (res != null) {
                    return new RayTraceResult(res.hitVec, res.sideHit, immutablePos);
                }
                return null;
            }
        } catch (Throwable ignored) {
        }

        return new RayTraceResult(start, EnumFacing.UP, immutablePos);
    }

    @Nullable
    private static double[] intersectAABB(Ray ray,
                                          double minX, double minY, double minZ,
                                          double maxX, double maxY, double maxZ) {
        double tMin = Double.NEGATIVE_INFINITY;
        double tMax = Double.POSITIVE_INFINITY;

        if (Math.abs(ray.dx) < EPS) {
            if (ray.ox < minX || ray.ox > maxX) return null;
        } else {
            double inv = 1.0 / ray.dx;
            double t1 = (minX - ray.ox) * inv;
            double t2 = (maxX - ray.ox) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) return null;
        }

        if (Math.abs(ray.dy) < EPS) {
            if (ray.oy < minY || ray.oy > maxY) return null;
        } else {
            double inv = 1.0 / ray.dy;
            double t1 = (minY - ray.oy) * inv;
            double t2 = (maxY - ray.oy) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) return null;
        }

        if (Math.abs(ray.dz) < EPS) {
            if (ray.oz < minZ || ray.oz > maxZ) return null;
        } else {
            double inv = 1.0 / ray.dz;
            double t1 = (minZ - ray.oz) * inv;
            double t2 = (maxZ - ray.oz) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) return null;
        }

        return tMax < 0.0 ? null : new double[]{tMin, tMax};
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : (Math.min(v, max));
    }

    @Nullable
    private static double[] unproject(double[] inv, double ndcX, double ndcY, double ndcZ) {
        double x = inv[0] * ndcX + inv[4] * ndcY + inv[8]  * ndcZ + inv[12];
        double y = inv[1] * ndcX + inv[5] * ndcY + inv[9]  * ndcZ + inv[13];
        double z = inv[2] * ndcX + inv[6] * ndcY + inv[10] * ndcZ + inv[14];
        double w = inv[3] * ndcX + inv[7] * ndcY + inv[11] * ndcZ + inv[15];
        if (Math.abs(w) < EPS) {
            return null;
        }
        return new double[]{x / w, y / w, z / w};
    }

    /**
     * Exact cofactor 4x4 matrix inversion (column-major).
     */
    @Nullable
    public static double[] invert4x4(float[] m) {
        double[] inv = new double[16];

        inv[0] = m[5]  * m[10] * m[15] - m[5]  * m[11] * m[14] - m[9]  * m[6]  * m[15]
               + m[9]  * m[7]  * m[14] + m[13] * m[6]  * m[11] - m[13] * m[7]  * m[10];
        inv[4] = -m[4]  * m[10] * m[15] + m[4]  * m[11] * m[14] + m[8]  * m[6]  * m[15]
               - m[8]  * m[7]  * m[14] - m[12] * m[6]  * m[11] + m[12] * m[7]  * m[10];
        inv[8] = m[4]  * m[9] * m[15] - m[4]  * m[11] * m[13] - m[8]  * m[5] * m[15]
               + m[8]  * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
        inv[12] = -m[4]  * m[9] * m[14] + m[4]  * m[10] * m[13] + m[8]  * m[5] * m[14]
                - m[8]  * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];

        inv[1] = -m[1]  * m[10] * m[15] + m[1]  * m[11] * m[14] + m[9]  * m[2] * m[15]
               - m[9]  * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
        inv[5] = m[0]  * m[10] * m[15] - m[0]  * m[11] * m[14] - m[8]  * m[2] * m[15]
               + m[8]  * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
        inv[9] = -m[0]  * m[9] * m[15] + m[0]  * m[11] * m[13] + m[8]  * m[1] * m[15]
               - m[8]  * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
        inv[13] = m[0]  * m[9] * m[14] - m[0]  * m[10] * m[13] - m[8]  * m[1] * m[14]
                + m[8]  * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];

        inv[2] = m[1]  * m[6] * m[15] - m[1]  * m[7] * m[14] - m[5]  * m[2] * m[15]
               + m[5]  * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
        inv[6] = -m[0]  * m[6] * m[15] + m[0]  * m[7] * m[14] + m[4]  * m[2] * m[15]
               - m[4]  * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
        inv[10] = m[0]  * m[5] * m[15] - m[0]  * m[7] * m[13] - m[4]  * m[1] * m[15]
                + m[4]  * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
        inv[14] = -m[0]  * m[5] * m[14] + m[0]  * m[6] * m[13] + m[4]  * m[1] * m[14]
                - m[4]  * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];

        inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11]
               - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
        inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11]
               + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
        inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11]
                - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
        inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10]
                + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];

        double det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
        if (Math.abs(det) < 1.0e-12) {
            return null;
        }
        double invDet = 1.0 / det;
        for (int i = 0; i < 16; i++) {
            inv[i] *= invDet;
        }
        return inv;
    }
}
