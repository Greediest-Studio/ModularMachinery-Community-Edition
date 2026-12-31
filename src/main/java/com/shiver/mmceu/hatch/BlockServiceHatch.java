package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchSpec;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** 服务类仓室方块（维护仓、消声仓）：元数据 0..2 位保存六向朝向，第 3 位保存故障指示标志。 */
public abstract class BlockServiceHatch extends BlockHatch {
    public static final PropertyBool NEEDS_MAINTENANCE = PropertyBool.create("needs_maintenance");
    public static final PropertyBool OBSTRUCTED = PropertyBool.create("obstructed");

    private static final int FACING_MASK = 0x7;
    private static final int INDICATOR_BIT = 0x8;
    private static final int FLAG_SYNC_CLIENT_ONLY = 2;
    private static final int FLAG_SYNC_AND_NOTIFY = 3;

    private BlockServiceHatch(HatchSpec spec) {
        super(spec);
        setHardness(2.0F);
        setResistance(10.0F);
        setDefaultState(getDefaultState().withProperty(indicator(), false));
    }

    public static BlockHatch create(HatchSpec spec) {
        if (!"mmceu".equals(spec.id().getNamespace())) {
            return new BlockHatch(spec);
        }
        return switch (spec.id().getPath()) {
            case "maintenance_hatch", "auto_maintenance_hatch" ->
                new BlockServiceHatch(spec) {
                    @Override
                    protected PropertyBool indicator() {
                        return NEEDS_MAINTENANCE;
                    }
                };
            case "muffler_hatch_small",
                    "muffler_hatch_medium",
                    "muffler_hatch_large",
                    "muffler_hatch_huge",
                    "muffler_hatch_me" ->
                new BlockServiceHatch(spec) {
                    @Override
                    protected PropertyBool indicator() {
                        return OBSTRUCTED;
                    }
                };
            default -> new BlockHatch(spec);
        };
    }

    /** Block 构造期间会先于子类字段初始化调用 createBlockState，因此通过抽象方法提供状态属性。 */
    protected abstract PropertyBool indicator();

    @Override
    protected PropertyDirection facingProperty() {
        return BlockDirectional.FACING;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, BlockDirectional.FACING, indicator());
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        int facingIndex = state.getValue(BlockDirectional.FACING).getIndex();
        int indicatorMask = state.getValue(indicator()) ? INDICATOR_BIT : 0;
        return facingIndex | indicatorMask;
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        int facingIndex = meta & FACING_MASK;
        EnumFacing facing = facingIndex < 6 ? EnumFacing.byIndex(facingIndex) : EnumFacing.NORTH;
        return getDefaultState()
                .withProperty(BlockDirectional.FACING, facing)
                .withProperty(indicator(), (meta & INDICATOR_BIT) != 0);
    }

    @Override
    public IBlockState getStateForPlacement(
            World world, BlockPos pos, EnumFacing side, float x, float y, float z, int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(BlockDirectional.FACING, side);
    }

    public static void updateIndicator(HatchContext ctx, PropertyBool property, boolean active) {
        World world = ctx.world();
        if (world == null || world.isRemote) {
            return;
        }
        IBlockState state = world.getBlockState(ctx.pos());
        if (state.getBlock() instanceof BlockServiceHatch block
                && block.indicator() == property
                && state.getValue(property) != active) {
            int flags = property == NEEDS_MAINTENANCE && active ? FLAG_SYNC_CLIENT_ONLY : FLAG_SYNC_AND_NOTIFY;
            world.setBlockState(ctx.pos(), state.withProperty(property, active), flags);
        }
    }
}
