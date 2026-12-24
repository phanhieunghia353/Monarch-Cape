package com.monarchcape.physics;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;

/** Remembers the block tops read during a tick. The cloth asks for the same few blocks many times per frame. */
final class BlockCache implements BlockTops {
    /** NaN means not read yet. */
    private final Long2DoubleOpenHashMap known = new Long2DoubleOpenHashMap();
    private BlockTops source;

    BlockCache() {
        known.defaultReturnValue(Double.NaN);
    }

    /** Forgets everything and reads from these blocks from now on. */
    void restart(BlockTops source) {
        this.source = source;
        known.clear();
    }

    boolean readsFrom(BlockTops blocks) {
        return source == blocks;
    }

    @Override
    public double top(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        double top = known.get(key);
        if (Double.isNaN(top)) {
            top = source.top(x, y, z);
            known.put(key, top);
        }
        return top;
    }
}
