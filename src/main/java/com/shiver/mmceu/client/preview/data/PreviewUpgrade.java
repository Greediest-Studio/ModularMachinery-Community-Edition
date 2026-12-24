package com.shiver.mmceu.client.preview.data;

import com.shiver.mmceu.api.structure.BlockMatcher;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import java.util.Collections;
import java.util.List;

public final class PreviewUpgrade {
    public final BlockPos position;
    private final BlockMatcher matcher;
    PreviewUpgrade(BlockPos position, BlockMatcher matcher) { this.position = position; this.matcher = matcher; }
    public ItemStack descStack() { return PreviewMaterials.stack(matcher.representativeState()); }
    public List<String> description() { return Collections.singletonList(matcher.describeExpected()); }
}
