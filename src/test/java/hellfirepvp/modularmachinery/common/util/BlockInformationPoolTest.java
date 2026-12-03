package hellfirepvp.modularmachinery.common.util;

import github.kasuminova.mmce.common.helper.AdvancedBlockChecker;
import hellfirepvp.modularmachinery.common.util.BlockArray.BlockInformation;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class BlockInformationPoolTest {

    @BeforeClass
    public static void initializeMinecraft() {
        Bootstrap.register();
    }

    @Before
    @After
    public void clearPools() {
        BlockInformation.clearPool();
        IBlockStateDescriptor.clearPool();
    }

    @Test
    public void 相同内容共用实例并保留候选状态顺序() {
        IBlockState stone = Blocks.STONE.getDefaultState();
        IBlockState dirt = Blocks.DIRT.getDefaultState();
        BlockInformation canonical = info(stone, dirt).canonicalize();
        assertSame(canonical, info(stone, dirt).canonicalize());
        assertSame(canonical, canonical.copy().canonicalize());
        assertNotSame(canonical, info(dirt, stone).canonicalize());
        assertNotSame(canonical, info(stone).canonicalize());
    }

    @Test
    public void 匹配NBT预览NBT和检查器分别参与去重() {
        AdvancedBlockChecker checker = (world, pos, state, nbt) -> true;
        BlockInformation canonical = configured(1, 2, checker).canonicalize();
        assertSame(canonical, configured(1, 2, checker).canonicalize());
        assertNotSame(canonical, configured(3, 2, checker).canonicalize());
        assertNotSame(canonical, configured(1, 3, checker).canonicalize());
        assertNotSame(canonical, configured(1, 2, null).canonicalize());
        assertSame(canonical, canonical.copy().canonicalize());
    }

    @Test
    public void 并发首次注册和重复命中返回同一实例() throws Exception {
        int workers = 16;
        CyclicBarrier start = new CyclicBarrier(workers);
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        try {
            List<Future<BlockInformation[]>> results = new ArrayList<>();
            for (int worker = 0; worker < workers; worker++) {
                results.add(executor.submit(() -> {
                    BlockInformation[] canonical = new BlockInformation[8];
                    start.await(10, TimeUnit.SECONDS);
                    for (int iteration = 0; iteration < 1000; iteration++) {
                        for (int key = 0; key < canonical.length; key++) {
                            BlockInformation actual = configured(key, key + 1, null).canonicalize();
                            if (iteration == 0) {
                                canonical[key] = actual;
                            } else {
                                assertSame(canonical[key], actual);
                            }
                        }
                    }
                    return canonical;
                }));
            }
            BlockInformation[] expected = results.get(0).get(20, TimeUnit.SECONDS);
            for (Future<BlockInformation[]> result : results) {
                BlockInformation[] actual = result.get(20, TimeUnit.SECONDS);
                for (int key = 0; key < expected.length; key++) {
                    assertSame(expected[key], actual[key]);
                    assertEquals(key, actual[key].getMatchingTag().getInteger("value"));
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void 一个慢查询不会阻塞其他已存在的条目() throws Exception {
        BlockInformation existing = info(Blocks.DIRT.getDefaultState()).canonicalize();
        CountDownLatch hashing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        BlockInformation slow = new BlockInformation(Collections.singletonList(IBlockStateDescriptor.of(Blocks.STONE.getDefaultState()))) {
            @Override
            public int hashCode() {
                hashing.countDown();
                try {
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return super.hashCode();
            }
        };
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<BlockInformation> first = executor.submit(slow::canonicalize);
            assertTrue(hashing.await(5, TimeUnit.SECONDS));
            Future<BlockInformation> second = executor.submit(() -> info(Blocks.DIRT.getDefaultState()).canonicalize());
            assertSame(existing, second.get(5, TimeUnit.SECONDS));
            release.countDown();
            assertSame(slow, first.get(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void 清池后允许新实例成为规范实例() {
        BlockInformation old = info(Blocks.STONE.getDefaultState()).canonicalize();
        BlockInformation.clearPool();
        BlockInformation fresh = info(Blocks.STONE.getDefaultState()).canonicalize();
        assertNotSame(old, fresh);
        assertEquals(old, fresh);
        assertSame(fresh, old.canonicalize());
    }

    @Test
    public void 旋转四次回到原信息且保留NBT和检查器() {
        IBlockState north = Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.NORTH);
        BlockInformation original = info(north);
        original.setMatchingTag(tag(1));
        original.setPreviewTag(tag(2));
        original.setNBTChecker((world, pos, state, nbt) -> true);
        original = original.canonicalize();
        BlockInformation rotated = original;
        EnumFacing facing = EnumFacing.NORTH;
        for (int turn = 0; turn < 4; turn++) {
            rotated = rotated.copyRotateYCCW().canonicalize();
            facing = facing.rotateYCCW();
            assertEquals(facing, rotated.getMatchingStates().get(0).getApplicable().get(0).getValue(BlockStairs.FACING));
            assertSame(original.getMatchingTag(), rotated.getMatchingTag());
            assertSame(original.getPreviewTag(), rotated.getPreviewTag());
            assertSame(original.getNBTChecker(), rotated.getNBTChecker());
            assertSame(rotated, rotated.copy().canonicalize());
        }
        assertSame(original, rotated);
    }

    private static BlockInformation configured(int match, int preview, AdvancedBlockChecker checker) {
        BlockInformation result = info(Blocks.STONE.getDefaultState());
        result.setMatchingTag(tag(match));
        result.setPreviewTag(tag(preview));
        result.setNBTChecker(checker);
        return result;
    }

    private static NBTTagCompound tag(int value) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("value", value);
        return tag;
    }

    private static BlockInformation info(IBlockState... states) {
        List<IBlockStateDescriptor> descriptors = new ArrayList<>();
        for (IBlockState state : states) {
            descriptors.add(IBlockStateDescriptor.of(state));
        }
        return new BlockInformation(descriptors);
    }
}
