package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.Arrays;

import static com.monarchcape.physics.ClothMath.easing;
import static com.monarchcape.physics.ClothMath.smooth;
import static com.monarchcape.physics.TrainLinks.BACK_OFFSET;
import static com.monarchcape.physics.TrainLinks.EPSILON;
import static com.monarchcape.physics.TrainLinks.LINKS;
import static com.monarchcape.physics.TrainLinks.wrap;

/**
 * The middle line of the cape on the ground, as a chain of short links with heavy friction. A link moves only when the
 * one before it pulls, pushes or bends it, so what lies on the floor stays there while the player turns on the spot,
 * and only the cloth next to the player gathers around them.
 *
 * Neighbouring links can only bend so far. When the player walks back over the train, it is therefore drawn around a
 * narrow turn, where a free chain would slide through itself and leave the cape lying on its face.
 *
 * The cape is described flat and straight, as in {@link CapeRigs#GROUND}: how far across, and how far behind the player.
 * {@link #place} bends that along the chain. Positions are in the simulation's local space.
 */
final class GroundTrain {
    /** Links it takes from the collar down to the heels. */
    static final int LINKS_TO_HEELS = 3;
    /** Height above the nodes at which the cloth meets walls. */
    static final float ABOVE_FLOOR = 0.07f;

    /** Radius of the tightest turn. */
    private static final float TIGHTEST_TURN = 0.62f;
    /** Most that a link can turn, in radians. A long cape has long links and so turns in wider curves, or it would lie in corners. */
    private static final float MOST_BEND = 0.48f;
    /** Beyond this turn, in radians, the train is wound around the player and gets dragged along. */
    private static final float MAX_WINDING = 200f * Mth.DEG_TO_RAD;
    /** Hanging links whose weight halves how fast the cape unwinds. */
    private static final float LINKS_THAT_ANCHOR = 1f;
    /** Fractions per second. */
    private static final float UNBEND_RATE = 14f;
    private static final float UNBEND_RATE_AT_REST = 0.7f;
    private static final float UNBEND_RATE_WHILE_TURNING = 4f;
    private static final float UNWIND_RATE = 5f;

    /** Force that cloth on the ground resists, as a multiple of its weight. */
    private static final float FRICTION = 0.45f;
    /** Force that lifts cloth off the ground even when it already lies downwind. */
    private static final float LIFTING_FORCE = 1.1f;

    /** Links can be pushed together to this part of their length, which bunches the cloth up. */
    private static final float SHORTEST_LINK = 0.45f;
    /** Cloth that falls down from above spreads out to at least this part. */
    private static final float SPREADING_LINK = 0.8f;
    /** Part of its length that cloth has to cover sideways while landing to keep its own direction. */
    private static final float LEANING = 0.5f;
    private static final float STRAIGHTENING_RATE = 25f;
    private static final float SECONDS_TO_SETTLE = 1.5f;

    /** Links that lead a cape past the player's side, and how far it hangs away from their back there. */
    private static final int LINKS_PAST_PLAYER = 3;
    private static final float DRAPED_OFFSET = 0.18f;
    /** Cosine of the angle from straight behind the player at which both sides are twisted alike, a little past the side. */
    private static final float LEAST_TWISTED = -0.2f;
    private static final float LEAST_TWISTED_IN_FALL = 0.3f;

    /** Links per second. */
    private static final float ROLL_RATE = 45f;
    /** How far from the feet their weight still holds the cloth, along it and in links. */
    private static final float FOOT_SIZE = 0.8f;
    private static final int LINKS_HELD_AHEAD = 3;
    /** Cloth hangs at least this far behind the one it hangs from. */
    private static final float HANGING_OFFSET = 0.06f;
    /**
     * Steepness of cloth that is lifted off the ground, as height lost per length. It leaves in a shallow curve and, if
     * nothing holds it up for a while, ends up hanging almost straight down.
     */
    private static final float LIFTED_SLOPE = 0.5f;
    private static final float HANGING_SLOPE = 0.95f;
    private static final float SECONDS_TO_HANG = 1.1f;
    /** Distance up to which cloth that lies on a slope stays where it is. Without that it would never come to rest there. */
    private static final float STICKING = 0.03f;
    /** Height above the ground up to which there is hardly any wind. Cloth lower than this sinks onto it, whatever is up there. */
    private static final float SHELTERED = 1.5f;
    private static final float FALL_RATE = 16f;
    private static final float RISE_RATE = 45f;
    /** Height below which a node counts as partly on the ground. */
    private static final float OFF_GROUND = 0.12f;
    /** Height the sides lose per block away from the middle where only the middle is held up. */
    private static final float SIDE_SLOPE = 1.3f;
    private static final int SAMPLES_TO_SIDE = 2;

    private static final float TUG_RATE = 40f;
    /** Length of cloth that is tugged fully. The effect ends at twice this length. */
    private static final float TUG_REACH = 3f;
    /** Distance from the player's centre to the outer side of their legs, with some room. */
    private static final float LEG_ROOM = 0.45f;
    /** Distance that the middle of the cape keeps from walls: next to the player, more with every link, and at most. */
    private static final float WALL_ROOM_AT_BACK = 0.1f;
    private static final float WALL_ROOM_PER_LINK = 0.05f;
    private static final float WALL_ROOM = 0.35f;
    /** Each of them takes a node around one corner of a wall. */
    private static final int MOST_PULLS = 3;

    interface Ground {
        /** Height of the ground, or negative infinity over a deep pit. */
        float heightAt(float x, float z);
    }

    private final Ground ground;
    private final WallCollider walls;
    private final TrainLinks links = new TrainLinks();
    private final TrainFold fold = new TrainFold(links);
    private final TrainTwist twist = new TrainTwist(links);
    private final TrainWidth width = new TrainWidth(links);

    private final float[] x = links.x, y = links.y, z = links.z;
    private final float[] heading = links.heading, bend = links.bend, length = links.length, drop = links.drop;
    private final float[] airborne = links.airborne, hanging = links.hanging;
    private final boolean[] under = links.under;
    /** How fast the air turns each link, in radians per second. */
    private final float[] spin = new float[LINKS + 1];
    /** Part of each link that is not stretched out, 0 to 1. */
    private final float[] slack = new float[LINKS + 1];
    /** How many links hang down beyond each node. */
    private final float[] anchor = new float[LINKS + 1];
    /** Height at which each node is held by the cloth beyond it or beside it that lies on something. */
    private final float[] held = new float[LINKS + 1];

    private float playerX, playerY, playerZ;
    private float lastX, lastZ;
    /** The link under the player's feet, or 0 if they do not stand on their cape. */
    private int footLink;
    /** Links that the upper layer has been drawn on but that have not turned over yet. */
    private float roll;
    /** From 1 to 0 after flying. Until then the cape falls as a whole instead of being pushed by the part that lies. */
    private float landing;
    /** 0 to 1, whether the player has walked lately, and whether they have walked or turned. */
    private float walking, activity;
    /** How strongly the player has been turning lately, from 0 to 1. */
    private float tug;

    /** The air during this step, see {@link HeavyWind}. */
    private float force, downwind, swiftness, streamingSlope;
    /** Which way around the player a cape goes that the air meets from the hem, -1 or 1. */
    private float lean;
    /** 0 to 1, how much the air carries the cloth. */
    private float carried;
    /** Height the whole train is kept above the ground by a storm. */
    private float hover;

    private final Vector3f spot = new Vector3f();
    private final Vector3f base = new Vector3f();
    private final Vector3f cameFrom = new Vector3f(), leader = new Vector3f();

    GroundTrain(Ground ground, WallCollider walls) {
        this.ground = ground;
        this.walls = walls;
    }

    /** Lays the train out straight behind the player. */
    void reset(float playerX, float playerY, float playerZ, float bodyYaw, float scaleWidth, float scaleLength) {
        measure(scaleWidth, scaleLength);
        moveTo(playerX, playerY, playerZ);
        float yaw = bodyYaw * Mth.DEG_TO_RAD;
        tug = activity = landing = 0f;
        links.beside = false;
        for (int i = 0; i <= LINKS; i++) {
            float distance = links.distanceOf(i);
            x[i] = playerX + Mth.sin(yaw) * distance;
            y[i] = playerY + links.sculpted[i];
            z[i] = playerZ - Mth.cos(yaw) * distance;
            heading[i] = yaw;
            length[i] = links.linkLength;
            drop[i] = i == 0 ? 0f : links.sculptedDrop(i);
        }
        lastX = x[0];
        lastZ = z[0];
        Arrays.fill(under, false);
        for (float[] values : new float[][]{bend, hanging, airborne, slack, spin}) {
            Arrays.fill(values, 0f);
        }
        twist.reset();
        width.reset();
        links.findLowerLayer();
        fold.find();
        fold.straightenFacing();
    }

    private void measure(float scaleWidth, float scaleLength) {
        links.measure(scaleLength);
        width.measure(scaleWidth);
    }

    private void moveTo(float playerX, float playerY, float playerZ) {
        this.playerX = playerX;
        this.playerY = playerY;
        this.playerZ = playerZ;
    }

    void translate(float dx, float dy, float dz) {
        links.translate(dx, dy, dz);
        lastX += dx;
        lastZ += dz;
    }

    /**
     * Continues from a cape that comes down after flying, right after a {@link #reset}.
     *
     * @param joints      positions of the middle spine, collar first
     * @param widths      distance between both sides at each joint
     * @param innerSideUp whether it was blown ahead of the player, which leaves the inner side on top
     * @param side        0 if it passed under the feet, so that the player now stands on it, or else the side it is on: 1 to
     *                    their right, -1 to their left
     */
    void land(Vector3f[] joints, float[] widths, boolean innerSideUp, float side) {
        landing = 1f;
        width.spreadLike(widths);
        links.beside = innerSideUp && side != 0f;
        links.besideSign = side < 0f ? -1f : 1f;
        for (int i = 1; i <= LINKS; i++) {
            if (innerSideUp && i <= LINKS_TO_HEELS) {
                hangDownBack(i);
            } else if (links.beside && i <= LINKS_TO_HEELS + LINKS_PAST_PLAYER) {
                leadAside(i);
            } else {
                under[i] = innerSideUp;
                layWhereItWas(i, joints);
            }
        }
    }

    /** Down to the heels, from where the cape goes on in front. */
    private void hangDownBack(int i) {
        x[i] = playerX + Mth.sin(heading[0]) * (BACK_OFFSET + HANGING_OFFSET * i);
        z[i] = playerZ - Mth.cos(heading[0]) * (BACK_OFFSET + HANGING_OFFSET * i);
        drop[i] = i == 1 ? drop[i] : HANGING_SLOPE * links.linkLength;
    }

    private void leadAside(int i) {
        under[i] = true;
        heading[i] = heading[0] + links.besideSign * Mth.HALF_PI;
        bend[i] = heading[i] - heading[i - 1];
        x[i] = x[i - 1] + Mth.sin(heading[i] + Mth.PI) * links.linkLength;
        z[i] = z[i - 1] - Mth.cos(heading[i] + Mth.PI) * links.linkLength;
        drop[i] = 0f;
    }

    /** Lays a link the way the cape leaned in the air. Laid flat, a cape that comes down from high up reaches further than before. */
    private void layWhereItWas(int i, Vector3f[] joints) {
        int j = links.jointBeyond(i);
        float t = links.shareOfJoint(i, j);
        Vector3f from = joints[j - 1], to = joints[j];
        float leanX = to.x - from.x, leanZ = to.z - from.z;
        float turn = wrap(links.headingAlong(i, leanX, leanZ) - heading[i - 1]);
        // What does not fit where it comes down goes on the same way, not back again
        turn = Math.abs(turn) > Mth.HALF_PI ? 0f : turn;
        // Cloth that stands upright in the air has no direction of its own and falls the way the part below it lies
        turn *= smooth(Mth.sqrt(leanX * leanX + leanZ * leanZ) / links.jointDistance(j) / LEANING - 0.5f);
        float sharpest = sharpestBend();
        bend[i] = Mth.clamp(turn, -sharpest, sharpest);
        heading[i] = heading[i - 1] + bend[i];

        float dx = Mth.lerp(t, from.x, to.x) - x[i - 1], dz = Mth.lerp(t, from.z, to.z) - z[i - 1];
        length[i] = Mth.clamp(Mth.sqrt(dx * dx + dz * dz), links.linkLength * SPREADING_LINK, links.linkLength);
        x[i] = x[i - 1] + Mth.sin(heading[i] + links.reversal(i)) * length[i];
        z[i] = z[i - 1] - Mth.cos(heading[i] + links.reversal(i)) * length[i];
        // Still in the air, so the links move freely. Taken for cloth on the ground they would push past each other
        airborne[i] = Mth.clamp((Mth.lerp(t, from.y, to.y) - playerY - 0.1f) / 0.3f, 0f, 1f);
    }

    void step(float playerX, float playerY, float playerZ, float bodyYaw, float scaleWidth, float scaleLength, HeavyWind wind, float dt) {
        measure(scaleWidth, scaleLength);
        moveTo(playerX, playerY, playerZ);
        followShoulders(heading[0] + wrap(bodyYaw * Mth.DEG_TO_RAD - heading[0]), dt);
        feelAir(wind);

        float unbend = easing(Mth.lerp(Math.max(activity, carried), UNBEND_RATE_AT_REST, UNBEND_RATE), dt);
        if (twist.isTurning()) { // The turn around the player takes as long as the rest
            unbend = easing(UNBEND_RATE_WHILE_TURNING, dt);
        }
        roll = Math.min(roll + ROLL_RATE * dt, 2f);
        links.remember();
        links.findLowerLayer();
        if (links.beside && twistsLessTurnedOver()) {
            twist.start();
        }
        footLink = links.beside ? links.firstUnder : findFootLink();
        findAnchors();
        findHeld();
        for (int i = 1; i <= LINKS; i++) {
            if (links.beside && i < links.firstUnder + LINKS_PAST_PLAYER) {
                leadPastPlayer(i, dt);
            } else if (under[i] && !turnsOver(i) && !isBlownAway(i)) {
                layUnder(i, dt);
            } else {
                drag(i, unbend, dt);
            }
        }
        landing = Math.max(0f, landing - dt / SECONDS_TO_SETTLE);
        width.step(wind, Math.max(tug, landing), walking, carried, dt);
        twist.step(carried, dt);
        if (carried <= 0f && !links.hasLowerLayer()) {
            tugStraight(dt);
        }
        layStraight(dt);
        fold.find();
        fold.straightenFacing();
        width.findRoom(walls, playerX, playerY, playerZ, dt);
        width.taperEdges();
    }

    /** Moves the collar along. Cloth that nobody pulls at keeps the folds it fell into. */
    private void followShoulders(float body, float dt) {
        float turned = dt > 0f ? Math.abs(body - heading[0]) / dt : 0f;
        x[0] = playerX + Mth.sin(body) * BACK_OFFSET;
        y[0] = playerY + links.sculpted[0];
        z[0] = playerZ - Mth.cos(body) * BACK_OFFSET;
        heading[0] = body;
        float walked = dt > 0f ? Mth.sqrt(Mth.square(x[0] - lastX) + Mth.square(z[0] - lastZ)) / dt : 0f;
        lastX = x[0];
        lastZ = z[0];

        float calm = (float) Math.exp(-3f * dt);
        activity = Math.max(Mth.clamp(walked + turned, 0f, 1f), activity * calm);
        walking = Math.max(Math.min(1f, walked), walking * calm);
        tug = Math.max(Math.min(1f, turned / 6f), tug * calm);
    }

    private void feelAir(HeavyWind wind) {
        force = wind.force();
        downwind = wind.downwind();
        swiftness = wind.swiftness();
        streamingSlope = wind.slope();
        lean = leaningSide();
        carried = smooth((force - 0.5f) / 1.1f);
        // In a storm even the hem stays off the ground
        hover = 0.5f * Mth.clamp((force - 1.3f) / 1.5f, 0f, 1f);
    }

    /** The side of the player the cape is already on. Its links must agree on that, or they would tangle. */
    private float leaningSide() {
        float sin = Mth.sin(downwind), cos = Mth.cos(downwind);
        float sum = 0f;
        for (int i = 1; i <= LINKS; i++) {
            // Distance from the line downwind through the player's back
            sum += (x[i] - x[0]) * cos + (z[i] - z[0]) * sin;
        }
        return sum >= 0f ? -1f : 1f;
    }

    /**
     * The collar holds the cape across the shoulders. Leading ahead of the player it is twisted least with its inner side
     * up, and leading behind them with its outer side up. Nothing but the ground keeps it in the other position.
     */
    private boolean twistsLessTurnedOver() {
        int far = Math.min(LINKS, links.firstUnder + 12);
        float dx = x[far] - x[0], dz = z[far] - z[0];
        float turnedBack = Mth.lerp(landing, LEAST_TWISTED, LEAST_TWISTED_IN_FALL); // While it comes down it still swings past its place
        return dx * Mth.sin(heading[0]) - dz * Mth.cos(heading[0]) > turnedBack * Mth.sqrt(dx * dx + dz * dz);
    }

    /** The link of the lower layer the player stands on, or 0. */
    private int findFootLink() {
        int nearest = 0;
        float best = FOOT_SIZE * FOOT_SIZE;
        for (int i = Math.max(1, links.firstUnder - 1); i <= LINKS && links.hasLowerLayer(); i++) {
            float distance = Mth.square(x[i] - playerX) + Mth.square(z[i] - playerZ);
            if (distance < best && Math.abs(y[i] - playerY) < 0.6f) {
                best = distance;
                nearest = i;
            }
        }
        return nearest;
    }

    /** What hangs down over an edge is heavy. A twist further up winds around the player rather than lift all of it. */
    private void findAnchors() {
        anchor[LINKS] = 0f;
        for (int i = LINKS - 1; i >= 0; i--) {
            anchor[i] = anchor[i + 1] + links.steepness(i + 1) * airborne[i + 1] * (1f - carried);
        }
    }

    /**
     * Cloth that lies on something high holds up the cloth it is joined to. Without that only the part above a post would be up
     * there, and the part between it and the player would lead through the post.
     */
    private void findHeld() {
        float beyond = Float.NEGATIVE_INFINITY;
        for (int i = LINKS; i >= 1; i--) {
            held[i] = Math.max(beyond, heldAtSides(i));
            float height = Math.max(held[i], ground.heightAt(x[i], z[i]) + restingHeight(i));
            beyond = height - HANGING_SLOPE * links.clothLength(i);
        }
    }

    private float heldAtSides(int i) {
        float sin = Mth.sin(links.facing[i]), cos = Mth.cos(links.facing[i]), highest = Float.NEGATIVE_INFINITY;
        for (int k = -SAMPLES_TO_SIDE; k <= SAMPLES_TO_SIDE; k++) {
            float across = width.edgeAt(i, k) * Math.abs(k) / SAMPLES_TO_SIDE;
            highest = Math.max(highest, ground.heightAt(x[i] + cos * across, z[i] + sin * across) - SIDE_SLOPE * Math.abs(across));
        }
        return highest + restingHeight(i);
    }

    /** Whether the player stands on their cape. */
    boolean isStoodOn() {
        return footLink > 0 && !links.beside;
    }

    /** Whether the player's weight holds a link: everything between their shoulders and a little ahead of their feet. */
    private boolean isHeldByFeet(int i) {
        return isStoodOn() && i <= footLink + LINKS_HELD_AHEAD;
    }

    /** Whether a link belongs to the upper layer of a cape the player stands on. */
    private boolean hangsAtHeels(int i) {
        return footLink > 0 && i < links.firstUnder;
    }

    /**
     * A cape beside the player hangs down their back, turns with every link and leads away to the side. From there the wind
     * and the cloth behind it move it, only not through the legs.
     */
    private void leadPastPlayer(int i, float dt) {
        float body = heading[0];
        int first = links.firstUnder;
        if (i < first) {
            heading[i] = body;
            layLink(i, DRAPED_OFFSET, 0f, dt);
            heading[i] = body + (heading[first] - body) * i / first;
        } else {
            // Pulled by the cloth behind it, and by the wind as far as that lifts it. The legs only keep it from their side
            float dx = x[i] - x[i - 1], dz = z[i] - z[i - 1];
            float pulled = heading[i] + wrap((float) Math.atan2(dx, -dz) + Mth.PI - heading[i]);
            float blown = pulled + wrap(downwind + Mth.PI - pulled) * easing(6f * carried, dt);
            float away = Mth.clamp((blown - body) * links.besideSign, i == first ? 1.2f : 0.6f, 0.9f * Mth.PI);
            heading[i] += easing(20f, dt) * (body + links.besideSign * away - heading[i]);
            layLink(i, Math.min(links.linkLength, Mth.sqrt(dx * dx + dz * dz)), 0f, dt);
        }
        bend[i] = heading[i] - heading[i - 1];
        spin[i] = 0f;
    }

    /**
     * Walking over a cape that lies ahead peels it off the ground from the heels on. The lower layer stays where it is, and
     * the shoulders draw the upper one over it. A link turns over once the node before it has passed its end, when it is
     * folded to nothing, so the fold follows at half the player's speed.
     */
    private boolean turnsOver(int i) {
        float behind = (x[i] - x[i - 1]) * Mth.sin(heading[i - 1]) - (z[i] - z[i - 1]) * Mth.cos(heading[i - 1]);
        if (links.beside || i != links.firstUnder || roll < 1f || behind <= 0f) {
            return false;
        }
        under[i] = false;
        links.firstUnder++;
        roll -= 1f;
        spin[i] = 0f;
        length[i] = 0f;
        return true;
    }

    /** Whether the air moves a link of the lower layer. The fold itself is held by the cloth on both sides of it. */
    private boolean isBlownAway(int i) {
        if (i == links.firstUnder || isHeldByFeet(i)) {
            return false;
        }
        return airborne[i] > 0.3f || force * Math.abs(Mth.sin(downwind - heading[i])) > FRICTION || force > LIFTING_FORCE;
    }

    /** Cloth of the lower layer lies still until the link before it is stretched out and pulls. */
    private void layUnder(int i, float dt) {
        float dx = x[i] - x[i - 1], dz = z[i] - z[i - 1];
        float distance = Mth.sqrt(dx * dx + dz * dz);
        float pulled = Math.min(1f, links.linkLength / Math.max(distance, EPSILON));
        x[i] = x[i - 1] + dx * pulled;
        z[i] = z[i - 1] + dz * pulled;
        boolean folded = i == links.firstUnder;
        if (folded) { // In the middle, so its ends say nothing about the way it faces
            float next = i < LINKS ? heading[i + 1] : heading[i];
            heading[i] += easing(UNBEND_RATE, dt) * (0.5f * (heading[i - 1] + next) - heading[i]);
        } else if (distance > 0.3f * links.linkLength) {
            heading[i] += wrap(links.headingAlong(i, dx, dz) - heading[i]);
        }
        bend[i] = heading[i] - heading[i - 1];
        spin[i] = 0f;

        float floor = ground.heightAt(x[i], z[i]) + restingHeight(i);
        sink(i, y[i - 1] - Math.max(floor, held[i]), HANGING_SLOPE * links.clothLength(i), dt);
        length[i] = Math.min(distance, links.linkLength);
        hanging[i] = Math.max(0f, hanging[i] - 4f * dt);
        airborne[i] = Mth.clamp((y[i] - floor) / OFF_GROUND, 0f, 1f);
        slack[i] = folded ? 0f : slackOf(i);
    }

    /** Lets a node go down or up towards a height below the one before it, given as the height lost and the most there can be. */
    private void sink(int i, float needed, float most, float dt) {
        float aim = Mth.clamp(needed, -HANGING_SLOPE * links.clothLength(i), most);
        drop[i] = Mth.lerp(easing(aim < drop[i] ? RISE_RATE : FALL_RATE, dt), drop[i], aim);
        y[i] = y[i - 1] - drop[i];
    }

    private float slackOf(int i) {
        return 1f - Math.min(1f, Mth.sqrt(length[i] * length[i] + drop[i] * drop[i]) / links.clothLength(i));
    }

    /** Height above the ground at which a node comes to rest. */
    private float restingHeight(int i) {
        float sculpted = links.sculpted[i];
        if (!links.hasLowerLayer()) {
            return sculpted;
        }
        // The cape reaches the ground at the fold, however close to the heels that is
        return Math.min(sculpted, Math.max(0.04f, 0.95f * (1f - i / Math.max(1f, links.firstUnder - 1f))));
    }

    /**
     * Moves a link after the one before it.
     *
     * @param unbend part of a bend that is too sharp to take out in this step
     */
    private void drag(int i, float unbend, float dt) {
        float before = heading[i];
        boolean hangs = hangsAtHeels(i);
        float distance = measureBend(i, hangs);
        // Seen from above a link that hangs down is only a dot, so it keeps the direction of the cloth it hangs from
        float dot = Mth.clamp(1.5f - distance / (0.6f * links.linkLength), 0f, 1f);
        float steep = hangs ? dot : Math.max(links.steepness(i), dot * airborne[i]);
        bend[i] *= 1f - steep;

        float torque = torque(i);
        float sliding = 0.7f * Mth.clamp((force * Math.abs(torque) - FRICTION) / 0.5f, 0f, 1f);
        float free = isHeldByFeet(i) ? 0f : Math.max(Math.max(carried, landing) * airborne[i], sliding);
        float turning = torque * swiftness * Math.min(1f, force) / (1f + i * 0.045f);
        // Cloth resists sharp folds, so each part also turns with the one it hangs from
        spin[i] = Mth.lerp(easing(5f, dt), spin[i], i == 1 ? turning : Mth.lerp(0.45f, turning, spin[i - 1]));
        if (free > 0.001f) {
            float carry = 1f - (float) Math.pow(1f - Math.min(free, 0.9999f), dt * 60f);
            bend[i] = Mth.lerp(carry, bend[i], before + spin[i] * dt - heading[i - 1]);
            distance = Mth.lerp(easing(6f * carried, dt), Mth.lerp(carry, distance, length[i]), links.linkLength);
        }
        limitBend(i, unbend, dt);
        heading[i] = heading[i - 1] + bend[i];
        layLink(i, distance, steep, dt);
        slideAlongWalls(i);
    }

    /**
     * Reads the bend of a link from where its ends are now.
     *
     * @return its length seen from above
     */
    private float measureBend(int i, boolean hangs) {
        float dx = x[i] - x[i - 1], dz = z[i] - z[i - 1];
        float distance = Mth.sqrt(dx * dx + dz * dz);
        if (hangs && dx * Mth.sin(heading[i - 1]) - dz * Mth.cos(heading[i - 1]) < HANGING_OFFSET) {
            distance = HANGING_OFFSET; // The player's legs keep it behind them
            bend[i] = 0f;
        } else if (distance > EPSILON) {
            bend[i] += wrap(links.headingAlong(i, dx, dz) - heading[i - 1] - bend[i]);
        }
        if (Math.abs(bend[i]) > Mth.TWO_PI) { // Spun around faster than the train could follow
            bend[i] = wrap(bend[i]);
        }
        return distance;
    }

    /**
     * How the air turns a link downwind, the short way, from -1 to 1. Cloth in the air is free to follow, cloth on the ground
     * only slides once the air pushes harder than friction holds it.
     */
    private float torque(int i) {
        float off = wrap(downwind - heading[i] - links.reversal(i));
        if (Math.abs(off) > 1.7f && off * lean < 0f) {
            off += Mth.TWO_PI * lean;
        }
        float size = Math.abs(off);
        return Math.signum(off) * (size < Mth.HALF_PI ? Math.abs(Mth.sin(off)) : Math.max(0.35f, Mth.sin(Math.min(size, Mth.PI))));
    }

    private float sharpestBend() {
        return Math.min(MOST_BEND, links.linkLength / TIGHTEST_TURN);
    }

    /** Takes out what is bent too sharply or wound too far around the player. */
    private void limitBend(int i, float unbend, float dt) {
        float sharpest = sharpestBend();
        float tooSharp = bend[i] - Mth.clamp(bend[i], -sharpest, sharpest);
        float anchored = anchor[i] / (anchor[i] + LINKS_THAT_ANCHOR);
        bend[i] -= tooSharp * unbend * (1f - anchored);
        float winding = heading[i - 1] + bend[i] - heading[0], loosest = MAX_WINDING + anchored * Mth.PI;
        bend[i] -= (winding - Mth.clamp(winding, -loosest, loosest)) * easing(UNWIND_RATE, dt) * (1f - anchored);
    }

    /**
     * Places a node on the ground or lets it hang from the one before it. Height uses up length, so lifting the cloth
     * pulls the node closer. Nothing pushes it back when the cloth comes down again: the train stays where it was
     * pulled to, and the spare cloth sags until the player walks on.
     */
    private void layLink(int i, float distance, float steep, float dt) {
        float sin = Mth.sin(heading[i] + links.reversal(i)), cos = Mth.cos(heading[i] + links.reversal(i));
        boolean hangs = hangsAtHeels(i);
        float cloth = links.clothLength(i);
        // A link that has just turned over is short and stays so until it is pulled
        float shortest = hangs ? 0f : Math.min(length[i], links.linkLength * SHORTEST_LINK);
        float flat = Mth.clamp(distance, shortest, links.linkLength);

        float floor = ground.heightAt(x[i - 1] + sin * flat, z[i - 1] - cos * flat) + restingHeight(i) + hoverAt(i);
        float lowest = Math.max(floor, held[i]), rise = lowest - y[i - 1], climbs = HANGING_SLOPE * cloth;
        if (rise > climbs) { // Up along the side of a block, not into it
            flat *= climbs / rise;
        }
        float slope = hangs ? HANGING_SLOPE : Math.min(streamingSlopeAt(y[i] - lowest), Mth.lerp(hanging[i] * hanging[i], LIFTED_SLOPE, HANGING_SLOPE));
        float steepest = slope * cloth;
        if (slope >= 0f) {
            float stretched = Mth.sqrt(Math.max(0f, cloth * cloth - flat * flat));
            steepest = Math.max(links.sculptedDrop(i) * (1f - 0.75f * carried), Math.max(steepest, stretched));
        }
        float height = y[i];
        sink(i, y[i - 1] - lowest, Math.min(steepest, climbs), dt);
        float reach = Mth.sqrt(Math.max(0f, cloth * cloth - drop[i] * drop[i]));
        length[i] = hangs ? Math.min(flat, reach) : Mth.lerp(steep, Math.min(flat, reach), reach);

        spot.set(x[i - 1] + sin * length[i], y[i], z[i - 1] - cos * length[i]);
        y[i] = height;
        follow(i, STICKING * Math.min(1f, 2f * Math.abs(drop[i]) / cloth));
        boolean held = y[i] <= floor + 0.03f;
        hanging[i] = Mth.clamp(hanging[i] + (held ? -4f : 1f / SECONDS_TO_HANG) * dt, 0f, 1f);
        airborne[i] = Mth.clamp((y[i] - floor + hover) / OFF_GROUND, 0f, 1f);
        slack[i] = slackOf(i);
    }

    /** Moves a node to {@link #spot}. Friction holds it back: it only follows when it is drawn further than some distance. */
    private void follow(int i, float distance) {
        float dx = spot.x - x[i], dy = spot.y - y[i], dz = spot.z - z[i];
        float share = 1f - ClothMath.atMost(distance, dx, dy, dz);
        x[i] += dx * share;
        y[i] += dy * share;
        z[i] += dz * share;
    }

    /** How steeply the wind lets cloth hang that is this high above the ground. Air that comes from below still lifts it. */
    private float streamingSlopeAt(float height) {
        float calm = (1f - smooth(height / SHELTERED)) * smooth(streamingSlope / 0.2f);
        return Mth.lerp(calm, streamingSlope, 1f);
    }

    private float hoverAt(int i) {
        return hover * (footLink > 0 ? smooth(((i - footLink) * links.linkLength - 1f) / 2.5f) : smooth((i * links.linkLength - 0.5f) / 3f));
    }

    /** Walls stop the cape at the side it comes from. What is pulled on slides along them and around their corners. */
    private void slideAlongWalls(int i) {
        if (!walls.present()) {
            return;
        }
        spot.set(x[i] - playerX, y[i] - playerY + ABOVE_FLOOR, z[i] - playerZ);
        if (!walls.stop(spot, links.lastX[i] - playerX, links.lastZ[i] - playerZ, wallRoom(i))) {
            return;
        }
        // Pulled on by the one before it, it comes along until the link is no longer than it can be
        cameFrom.set(spot);
        leader.set(x[i - 1] - playerX, spot.y, z[i - 1] - playerZ);
        for (int pulls = 0; pulls < MOST_PULLS && walls.drawAfter(spot, cameFrom, leader, links.linkLength, wallRoom(i - 1)); pulls++) {
            walls.stop(spot, cameFrom.x, cameFrom.z, wallRoom(i - 1));
        }
        x[i] = spot.x + playerX;
        z[i] = spot.z + playerZ;
        float dx = x[i] - x[i - 1], dz = z[i] - z[i - 1];
        length[i] = Math.min(links.linkLength, Mth.sqrt(dx * dx + dz * dz));
        if (length[i] > 0.1f * links.linkLength) {
            bend[i] += wrap(links.headingAlong(i, dx, dz) - heading[i]);
            heading[i] = heading[i - 1] + bend[i];
        }
        spin[i] = 0f;
    }

    private static float wallRoom(int i) {
        return Math.min(WALL_ROOM, WALL_ROOM_AT_BACK + WALL_ROOM_PER_LINK * i);
    }

    /** Turning on the spot tugs at the cloth nearby, which takes out old curls instead of piling new ones on top. */
    private void tugStraight(float dt) {
        if (tug < 0.01f) {
            return;
        }
        for (int i = 2; i < LINKS; i++) {
            float nearby = Mth.clamp(2f - i * links.linkLength / TUG_REACH, 0f, 1f);
            moveBetweenNeighbours(i, easing(TUG_RATE * tug * nearby, dt));
        }
    }

    /** Cloth that comes down from above still has room to move, and small bends fall out of it. */
    private void layStraight(float dt) {
        if (landing <= 0f) {
            return;
        }
        float blend = easing(STRAIGHTENING_RATE * landing, dt);
        for (int i = links.hasLowerLayer() ? Math.max(2, links.firstUnder + 1) : 2; i < LINKS; i++) {
            if (under[i - 1] == under[i] && under[i] == under[i + 1]) {
                moveBetweenNeighbours(i, blend);
                heading[i] += (0.5f * (heading[i - 1] + heading[i + 1]) - heading[i]) * blend;
                bend[i] = heading[i] - heading[i - 1];
            }
        }
    }

    private void moveBetweenNeighbours(int i, float blend) {
        x[i] = Mth.lerp(blend, x[i], 0.5f * (x[i - 1] + x[i + 1]));
        z[i] = Mth.lerp(blend, z[i], 0.5f * (z[i - 1] + z[i + 1]));
    }

    /**
     * Where a point of the straight cape lies on the chain.
     *
     * @param across sideways from the middle, towards the player's left
     * @param height above flat ground
     * @param behind distance from the player's centre
     */
    void place(float across, float height, float behind, Vector3f out) {
        float position = links.positionOf(behind);
        int i = Mth.clamp(Mth.floor(position), 0, LINKS - 1);
        float t = position - i; // Outside 0 to 1 only beyond the ends of the chain
        float inside = Mth.clamp(t, 0f, 1f);
        float spread = width.spreadAt(i, inside);
        float angle = facingAt(i, inside, spread);
        float sin = Mth.sin(angle), cos = Mth.cos(angle);
        base.set(links.along(x, i, t), 0f, links.along(z, i, t));

        float open = across * width.at(i, inside);
        if (Math.abs(open) > Math.abs(across) && !isStoodOn() && (links.beside || !under[i + 1])) { // The player walks over the lower layer
            open = besidePlayer(across, open, playerX - base.x, playerZ - base.z, sin, cos);
        }
        float reach = TrainWidth.squeeze(open, links.curvature(i, inside, 3f + 5f * Math.min(1f, 2f * spread)));
        reach *= width.taperAt(open, i, inside);
        float turn = twist.leftAt(i, inside), raised = 0f;
        if (turn > 0f) { // One side goes up and over while the other stays down
            raised = (0.6f * width.halfAt(i, inside) - links.besideSign * reach) * Mth.sin(turn);
            reach *= Mth.cos(turn);
        }
        if (fold.covers(position)) {
            fold.bendAround(position, base);
        }

        float px = base.x + cos * reach, pz = base.z + sin * reach;
        float floor = ground.heightAt(px, pz) + height;
        float middle = Mth.lerp(inside, y[i] - links.sculpted[i], y[i + 1] - links.sculpted[i + 1]) + height;
        // Where the middle is held up in the air, the sides hang down until they reach the ground
        float free = Mth.clamp((behind - 0.5f) / 1.2f, 0f, 1f);
        float py = Math.min(middle, Math.max(middle - Math.abs(reach) * SIDE_SLOPE * free * (1f - carried), floor));
        out.set(px, raised == 0f ? py + fold.heightAt(position) : Math.max(py + raised, floor), pz);
    }

    /** Headings belong to links; blending between the middles of two links turns smoothly. */
    private float facingAt(int i, float t, float spread) {
        float[] facing = links.facing;
        float before = 0.5f * (facing[i] + facing[i + 1]);
        float after = i + 2 <= LINKS ? 0.5f * (facing[i + 1] + facing[i + 2]) : facing[i + 1];
        float angle = Mth.lerp(t, before, after);
        return spread > 0f ? Mth.lerp(Math.min(1f, 2f * spread), angle, broadFacing(i, t)) : angle;
    }

    /** Averaged over several links. The sides of a wide cape would magnify every little turn of a single one. */
    private float broadFacing(int link, float t) {
        float sum = 0f, weight = 0f;
        for (int i = Math.max(1, link - 3); i <= Math.min(LINKS, link + 5); i++) {
            float w = Math.max(0f, 1f - Math.abs(i - link - 0.5f - t) / 4f) * (under[i] == under[link + 1] ? 1f : fold.amount());
            sum += links.facing[i] * w;
            weight += w;
        }
        return sum / weight;
    }

    /** Cloth that spreads out next to the player only gets as far as their legs. */
    private static float besidePlayer(float across, float open, float toPlayerX, float toPlayerZ, float sin, float cos) {
        float side = toPlayerX * cos + toPlayerZ * sin, ahead = toPlayerX * sin - toPlayerZ * cos;
        if (side * across <= 0f) {
            return open;
        }
        float room = Math.max(Math.abs(across), Math.abs(side) - LEG_ROOM);
        float blocked = smooth(2f - Math.abs(ahead) / 0.8f);
        return Math.signum(open) * Mth.lerp(blocked, Math.abs(open), Math.min(Math.abs(open), room));
    }

    float carried() {
        return carried;
    }

    /** 0 to 1, whether the cape is folded over with the upper layer drawn along above the lower. */
    float looped() {
        return fold.amount();
    }

    /** Distance behind the player, along the cape, at which it is folded over. */
    float foldBehind() {
        return BACK_OFFSET + fold.position() * links.linkLength;
    }

    /** Distance behind the player, along the cape, where the part they stand on begins. */
    float stoodOnBehind() {
        return links.distanceOf(links.firstUnder - 1);
    }

    /** How much spare cloth there is at a distance behind the player, 0 to 1. */
    float slackAt(float behind) {
        float position = links.positionOf(behind);
        float sum = 0f, weight = 0f;
        for (int i = 1; i <= LINKS; i++) {
            float w = Math.max(0f, 1f - Math.abs(i - 0.5f - position) / 3f);
            sum += slack[i] * w;
            weight += w;
        }
        return weight == 0f ? 0f : sum / weight;
    }

    /** How much the cloth is bunched up at a distance behind the player, from 0 to 1. */
    float gatheringAt(float behind) {
        float position = links.positionOf(behind);
        int i = Mth.clamp(Mth.floor(position), 0, LINKS - 1);
        float turn = Math.abs(links.curvature(i, Mth.clamp(position - i, 0f, 1f), 3f)) * TIGHTEST_TURN;
        return Mth.clamp(turn, 0f, 1f);
    }
}
