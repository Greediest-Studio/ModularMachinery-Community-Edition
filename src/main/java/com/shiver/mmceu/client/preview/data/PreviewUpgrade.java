package com.shiver.mmceu.client.preview.data;

import com.shiver.mmceu.api.structure.BlockMatcher;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;

public final class PreviewUpgrade {
    public final BlockPos position;
    private final BlockMatcher matcher;
    public final Set<BlockPos> positions;
    private final String name;

    PreviewUpgrade(BlockPos position, BlockMatcher matcher) {
        this(position, matcher, "", Collections.singleton(position));
    }

    PreviewUpgrade(BlockPos position, BlockMatcher matcher, String name, Set<BlockPos> positions) {
        this.position = position;
        this.matcher = matcher;
        this.name = name;
        this.positions = positions;
    }

    public ItemStack descStack() {
        return PreviewMaterials.stack(matcher.representativeState());
    }

    public List<String> description() {
        return name.isEmpty()
                ? Collections.singletonList(matcher.describeExpected())
                : Arrays.asList(name, matcher.describeExpected());
    }
}
