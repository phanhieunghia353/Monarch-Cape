package com.monarchcape.physics;

import net.minecraft.util.Mth;

/**
 * Moves one player's cape. The simulation runs at a steady rate, however fast the game draws. It is up to one step ahead, with
 * the player going on as they do now, and every displayed frame shows the cape on its way there. So a high frame rate looks
 * smoother without costing more, and the cape moves the same on every computer.
 */
public final class CapeAnimator {
    public static final int COLS = CapeSimulation.COLS;
    public static final int ROWS = CapeSimulation.ROWS;
    private static final int COUNT = CapeSimulation.NODE_COUNT;

    /** The cloth splits each step in two, see {@link CapeCloth}. With longer ones it gets into the player more often. */
    static final int STEPS_PER_SECOND = 60;
    private static final double STEP = 1.0 / STEPS_PER_SECOND;
    /** Frames that take at least this long are steps themselves. */
    private static final double SLOW_FRAME = 0.85 * STEP;
    /** Time over which the speed of the player is measured, at least. */
    private static final double SHORTEST_MEASURE = 0.5 * STEP;
    /** At a very low frame rate the steps get longer instead of more. */
    private static final int MOST_STEPS_PER_FRAME = 6;
    /** After a longer break or a longer way than this the cape starts over. */
    private static final double LONGEST_BREAK = 0.6;
    private static final double TELEPORT_DISTANCE = 8.0;
    private static final double SAME_FRAME = 5.0e-6;
    /** Down to this part of its length the cape goes exactly where the shoulders go. */
    private static final float MOVES_WITH_SHOULDERS = 0.3f;
    private static final float NO_GROUND = -1.0e6f;

    /** Vertices of the cape, row by row from the collar, with their normals on the outer side. */
    public static final class Surface {
        public final float[] x = new float[COUNT], y = new float[COUNT], z = new float[COUNT];
        public final float[] nx = new float[COUNT], ny = new float[COUNT], nz = new float[COUNT];
        /** Height that the cloth at each vertex cannot get below, because of the ground. */
        public final float[] lowest = new float[COUNT];
        private double playerX, playerY, playerZ;
    }

    /** Where the player was in a frame, and in which pose. */
    private static final class Player {
        double x, y, z, clock;
        float yaw;
        final BodyShield pose = new BodyShield();

        void set(double x, double y, double z, float yaw, double clock) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.clock = clock;
        }

        /** Goes on as from one frame to another, until a certain time. */
        void follow(Player from, Player to, double time) {
            double t = (time - from.clock) / (to.clock - from.clock);
            float turned = Mth.wrapDegrees(to.yaw - from.yaw) * (float) (t - 1.0);
            set(Mth.lerp(t, from.x, to.x), Mth.lerp(t, from.y, to.y), Mth.lerp(t, from.z, to.z), to.yaw + turned, time);
            pose.follow(from.pose, to.pose, (float) t, turned * Mth.DEG_TO_RAD);
        }

        void set(Player other) {
            set(other.x, other.y, other.z, other.yaw, other.clock);
            pose.set(other.pose);
        }
    }

    /** The cape in the displayed frame, relative to the player. */
    public final Surface shown = new Surface();

    final CapeSimulation simulation = new CapeSimulation();
    /** The cape before and after the last step. */
    private Surface before = new Surface(), after = new Surface();

    private final float[] shoulderX = new float[COLS], shoulderY = new float[COLS], shoulderZ = new float[COLS];
    private final float[] stepShoulderX = new float[COLS], stepShoulderY = new float[COLS], stepShoulderZ = new float[COLS];
    /** The player in this frame, in the one before, in those of the last two steps, and at the end of a step. */
    private final Player now = new Player(), last = new Player(), atStep = new Player(), beforeStep = new Player(), then = new Player();
    /** Seconds from the displayed frame to the last step. */
    private double ahead;
    private boolean started;
    private int frame, steps;

    /** Collision against the player's posed body, to be filled in before each {@link #advance}. */
    public BodyShield bodyShield() {
        return now.pose;
    }

    public float skyBlend() {
        return simulation.skyBlend();
    }

    /** A number that changes whenever {@link #shown} does. */
    public int frame() {
        return frame;
    }

    /** A number that changes with every step of the simulation. */
    public int step() {
        return steps;
    }

    void copyFlightFrom(CapeAnimator other) {
        simulation.copyFlightFrom(other.simulation);
    }

    public void setShoulderAnchor(int col, float x, float y, float z) {
        shoulderX[col] = x;
        shoulderY[col] = y;
        shoulderZ[col] = z;
    }

    /** Shader mods draw the same frame several times. The cape only moves on for the first. */
    public boolean isNewFrame(double clock) {
        return !started || Math.abs(clock - last.clock) >= SAME_FRAME;
    }

    /**
     * Moves on to a new frame.
     *
     * @param blocks            the blocks to collide with, or null for flat ground
     * @param clock             time in seconds
     * @param airborne          whether the cape should open into its flying shape
     * @param freefallIntensity 0 to 1, how much the cape should stream upwards
     */
    public void advance(BlockTops blocks, double x, double y, double z, float bodyYaw, double clock, boolean airborne, float freefallIntensity) {
        now.set(x, y, z, bodyYaw, clock);
        double passed = clock - last.clock;
        double moved = Mth.square(x - last.x) + Mth.square(y - last.y) + Mth.square(z - last.z);
        if (!started || passed > LONGEST_BREAK || moved > TELEPORT_DISTANCE * TELEPORT_DISTANCE) {
            startOver();
        } else if (passed > 0.0) {
            ahead -= passed;
            if (ahead < 0.0) {
                if (passed < SLOW_FRAME) {
                    Player recent = clock - atStep.clock >= SHORTEST_MEASURE ? atStep : beforeStep;
                    ahead += STEP;
                    then.follow(recent, now, clock + ahead);
                    step(blocks, (float) STEP, airborne, freefallIntensity);
                } else { // The last step ends right at this frame, so there is nothing to guess
                    int needed = Math.clamp(Math.round(-ahead / STEP), 1, MOST_STEPS_PER_FRAME);
                    double length = -ahead / needed;
                    for (int s = needed - 1; s >= 0; s--) {
                        then.follow(last, now, clock - s * length);
                        step(blocks, (float) length, airborne, freefallIntensity);
                    }
                    ahead = 0.0;
                }
                beforeStep.set(atStep);
                atStep.set(now);
            }
        }
        last.set(now);
        show();
        frame++;
    }

    private void startOver() {
        simulation.bodyShield.set(now.pose);
        simulation.setShoulders(shoulderX, shoulderY, shoulderZ);
        simulation.reset(now.x, now.y, now.z, now.yaw);
        keep(after, now);
        keep(before, now);
        beforeStep.set(now);
        atStep.set(now);
        ahead = 0.0;
        started = true;
        steps++;
    }

    /** Takes the cape to where the player is {@link #then}. */
    private void step(BlockTops blocks, float length, boolean airborne, float freefallIntensity) {
        float turn = (then.yaw - now.yaw) * Mth.DEG_TO_RAD, sin = Mth.sin(turn), cos = Mth.cos(turn);
        for (int c = 0; c < COLS; c++) {
            stepShoulderX[c] = shoulderX[c] * cos - shoulderZ[c] * sin;
            stepShoulderY[c] = shoulderY[c];
            stepShoulderZ[c] = shoulderZ[c] * cos + shoulderX[c] * sin;
        }
        simulation.bodyShield.set(then.pose);
        simulation.setShoulders(stepShoulderX, stepShoulderY, stepShoulderZ);
        simulation.step(blocks, then.x, then.y, then.z, then.yaw, length, airborne, freefallIntensity);
        Surface oldest = before;
        before = after;
        after = oldest;
        keep(after, then);
        steps++;
    }

    private void keep(Surface out, Player player) {
        System.arraycopy(simulation.rx, 0, out.x, 0, COUNT);
        System.arraycopy(simulation.ry, 0, out.y, 0, COUNT);
        System.arraycopy(simulation.rz, 0, out.z, 0, COUNT);
        System.arraycopy(simulation.nx, 0, out.nx, 0, COUNT);
        System.arraycopy(simulation.ny, 0, out.ny, 0, COUNT);
        System.arraycopy(simulation.nz, 0, out.nz, 0, COUNT);
        for (int i = 0; i < COUNT; i++) {
            out.lowest[i] = Math.clamp(simulation.groundBelow[i], NO_GROUND, out.y[i]);
        }
        out.playerX = player.x;
        out.playerY = player.y;
        out.playerZ = player.z;
    }

    /**
     * Works out the cape between the last two steps. Where the player did not go on as expected, its upper part is moved along
     * to the shoulders. The rest keeps its place in the world, so that what lies on the ground lies still.
     */
    private void show() {
        double x = now.x, y = now.y, z = now.z;
        float t = Math.clamp((float) (1.0 - ahead / STEP), 0f, 1f);
        blend(shown.x, before.x, after.x, (float) (before.playerX - x), (float) (after.playerX - x), t);
        blend(shown.y, before.y, after.y, (float) (before.playerY - y), (float) (after.playerY - y), t);
        blend(shown.z, before.z, after.z, (float) (before.playerZ - z), (float) (after.playerZ - z), t);
        blend(shown.lowest, before.lowest, after.lowest, (float) (before.playerY - y), (float) (after.playerY - y), t);
        blend(shown.nx, before.nx, after.nx, 0f, 0f, t);
        blend(shown.ny, before.ny, after.ny, 0f, 0f, t);
        blend(shown.nz, before.nz, after.nz, 0f, 0f, t);
        for (int c = 0; c < COLS; c++) {
            float dx = shoulderX[c] - shown.x[c], dy = shoulderY[c] - shown.y[c], dz = shoulderZ[c] - shown.z[c];
            for (int r = 0; r < ROWS; r++) {
                int i = CapeSimulation.idx(c, r);
                float along = ClothMath.smooth((1f - (float) r / (ROWS - 1)) / (1f - MOVES_WITH_SHOULDERS));
                shown.x[i] += dx * along;
                shown.y[i] = Math.max(shown.y[i] + dy * along, r == 0 ? NO_GROUND : shown.lowest[i]);
                shown.z[i] += dz * along;
            }
        }
    }

    private static void blend(float[] out, float[] from, float[] to, float moveFrom, float moveTo, float t) {
        float move = Mth.lerp(t, moveFrom, moveTo);
        for (int i = 0; i < COUNT; i++) {
            out[i] = from[i] + (to[i] - from[i]) * t + move;
        }
    }
}
