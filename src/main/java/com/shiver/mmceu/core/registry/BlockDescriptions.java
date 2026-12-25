package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.api.structure.BlockMatcher;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.ResourceLocation;

public final class BlockDescriptions {
    private BlockDescriptions() {}

    public static BlockMatcher parse(List<String> descriptions) {
        List<IBlockState> states = new ArrayList<>();
        for (String desc : descriptions) {
            int at = desc.indexOf('@'), bracket = desc.indexOf('[');
            if (at < 0 && bracket < 0 && desc.indexOf(':') != desc.lastIndexOf(':')) {
                at = desc.lastIndexOf(':');
            }
            int sep = at >= 0 ? at : bracket;
            String name = sep < 0 ? desc : desc.substring(0, sep);
            ResourceLocation id = NamespaceAliases.parse(name);
            boolean wildcard = sep < 0
                    || desc.endsWith("[*]")
                    || at >= 0 && ("*".equals(desc.substring(at + 1)) || "-1".equals(desc.substring(at + 1)));
            int meta = -1;
            if (!wildcard && at >= 0) {
                meta = Integer.parseInt(desc.substring(at + 1));
                if (meta < 0 || meta > 15) {
                    throw new IllegalArgumentException("Metadata outside [0,15]");
                }
            }
            if (!Block.REGISTRY.containsKey(id)) {
                List<Block> resolved = LegacyBlockAliases.resolveBlocks(id, meta);
                if (resolved.isEmpty()) {
                    throw new IllegalArgumentException("Unknown block " + id);
                }
                if (descriptions.size() == 1 && resolved.size() == 1) {
                    return BlockMatcher.wildcard(resolved.get(0));
                }
                for (Block b : resolved) {
                    states.addAll(b.getBlockState().getValidStates());
                }
                continue;
            }
            Block block = Block.REGISTRY.getObject(id);
            if (wildcard) {
                if (descriptions.size() == 1) {
                    return BlockMatcher.wildcard(block);
                }
                states.addAll(block.getBlockState().getValidStates());
            } else if (at >= 0) {
                states.add(block.getStateFromMeta(meta));
            } else {
                if (!desc.endsWith("]")) {
                    throw new IllegalArgumentException("Unclosed block properties");
                }
                IBlockState state = block.getDefaultState();
                for (String pair :
                        desc.substring(bracket + 1, desc.length() - 1).split(",")) {
                    String[] property = pair.trim().split("=", 2);
                    IProperty<?> key = block.getBlockState().getProperty(property[0].trim());
                    if (key == null || property.length != 2) {
                        throw new IllegalArgumentException("Unknown property " + pair);
                    }
                    state = apply(state, key, property[1].trim());
                }
                states.add(state);
            }
        }
        return BlockMatcher.of(states.toArray(new IBlockState[0]));
    }

    private static <T extends Comparable<T>> IBlockState apply(IBlockState state, IProperty<T> key, String name) {
        T parsed = key.parseValue(name).orNull();
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid value " + name + " for " + key.getName());
        }
        return state.withProperty(key, parsed);
    }
}
