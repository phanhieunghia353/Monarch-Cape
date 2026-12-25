package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

import static com.monarchcape.physics.ClothMath.smooth;
import static com.monarchcape.physics.TrainLinks.EPSILON;
import static com.monarchcape.physics.TrainLinks.LINKS;

/**
 * The loop where the upper layer of a cape turns into the lower one, while the player walks over the part that lies ahead.
 * Both layers are stretched out next to it, so its place follows from how far they reach, and it moves on evenly instead of
 * from link to link.
 */
final class TrainFold {
    /** Half the height of the loop, and how far the upper layer takes to come down to the lower. */
    private static final float LOOP_RADIUS = 0.2f;
    private static final float LOOP_LENGTH = 2.2f;
    /** Length on both sides over which cloth moves over from one layer to the other. */
    private static final float MOVING_OVER = 0.8f;
    /** Links on both sides of the fold that are taken for straight. */
    private static final int LINKS_AT_FOLD = 3;

    private final TrainLinks links;
    private final float[] x, z;
    /** 0 to 1, how much the cape lies in a loop. */
    private float amount;
    /** Where the cloth turns back, in links from the collar, and the direction in which the loop points. */
    private float position, directionX, directionZ;
    /** The straight links next to the loop. */
    private int from, to;

    TrainFold(TrainLinks links) {
        this.links = links;
        x = links.x;
        z = links.z;
    }

    float amount() {
        return amount;
    }

    float position() {
        return position;
    }

    boolean covers(float position) {
        return amount > 0f && position > from && position < to;
    }

    void find() {
        int first = links.firstUnder;
        amount = !links.hasLowerLayer() || links.beside ? 0f
                : smooth((first - GroundTrain.LINKS_TO_HEELS - 2f) / 4f) * smooth((LINKS - first) / 4f);
        if (amount == 0f) {
            return;
        }
        from = Math.max(1, first - LINKS_AT_FOLD - 1);
        to = Math.min(LINKS, first + LINKS_AT_FOLD);
        float dx = x[from] - x[Math.max(0, from - 2)], dz = z[from] - z[Math.max(0, from - 2)];
        float ex = x[to - 1] - x[to], ez = z[to - 1] - z[to];
        float size = Mth.sqrt(Mth.square(dx + ex) + Mth.square(dz + ez));
        if (size < EPSILON) {
            amount = 0f;
            return;
        }
        directionX = (dx + ex) / size;
        directionZ = (dz + ez) / size;
        float cloth = (to - from) * links.linkLength;
        float apart = Mth.clamp((x[to] - x[from]) * directionX + (z[to] - z[from]) * directionZ, -cloth, cloth);
        position = from + 0.5f * (cloth + apart) / links.linkLength;
    }

    /** The links in a fold point anywhere. The cloth there faces the same way as the straight cloth on both sides of it. */
    void straightenFacing() {
        float[] heading = links.heading, facing = links.facing;
        System.arraycopy(heading, 0, facing, 0, heading.length);
        for (int i = from + 1; amount > 0f && i < to; i++) {
            float straight = Mth.lerp((float) (i - from) / (to - from), heading[from], heading[to]);
            facing[i] = Mth.lerp(amount, heading[i], straight);
        }
        for (int i = 1; i < facing.length; i++) {
            links.turn[i] = facing[i] - facing[i - 1];
        }
    }

    /** Bends the cloth around the fold, in a loop as wide as its stiffness makes it. */
    void bendAround(float at, Vector3f point) {
        boolean upper = at < position;
        int straight = upper ? from : to;
        float along = (upper ? at - straight : straight - at) * links.linkLength;
        float toFold = Math.abs(at - position) * links.linkLength;
        // Rounded, so that the cloth slows down and turns back instead of stopping short
        float rounding = LOOP_RADIUS * (float) Math.exp(-toFold / LOOP_RADIUS);
        float weight = amount * smooth((at - from) / 2f) * smooth((to - at) / 2f);
        // The layers need not lie exactly above each other
        float aside = (x[to] - x[from]) * directionZ - (z[to] - z[from]) * directionX;
        aside *= 0.5f * (upper ? 1f : -1f) * (1f - smooth(toFold / MOVING_OVER));
        point.x += (x[straight] + directionX * (along - rounding) + directionZ * aside - point.x) * weight;
        point.z += (z[straight] + directionZ * (along - rounding) - directionX * aside - point.z) * weight;
    }

    /** Height that the loop adds to each layer. It comes down to nothing on both sides. */
    float heightAt(float at) {
        if (amount == 0f) {
            return 0f;
        }
        float toFold = (at - position) * links.linkLength;
        float open = toFold / Mth.sqrt(toFold * toFold + LOOP_RADIUS * LOOP_RADIUS); // -1 above to 1 below
        float height = LOOP_RADIUS * (1f - open);
        return amount * (toFold < 0f ? Mth.lerp(smooth(-toFold / LOOP_LENGTH), height, 0f) : height);
    }
}
