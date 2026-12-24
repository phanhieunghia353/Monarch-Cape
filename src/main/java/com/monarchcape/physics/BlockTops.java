package com.monarchcape.physics;

/** The solid blocks the cape can touch. */
public interface BlockTops {
    double NONE = Double.NEGATIVE_INFINITY;

    /** World height of the top of the block at a position, or {@link #NONE} if there is nothing solid. */
    double top(int x, int y, int z);
}
