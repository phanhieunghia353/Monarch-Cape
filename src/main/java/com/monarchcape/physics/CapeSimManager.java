package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** Owns one cape per player and decides who wears a cape and in which state of flight they are. */
public final class CapeSimManager {
    /**
     * How long the player must be off the ground before the cape opens into its sky shape. A flat jump lasts 12 ticks
     * and one that lands 2 blocks lower lasts 15, so ordinary jumping keeps the ground train.
     * Creative flight and elytra open it at once.
     */
    private static final int SKY_MODE_DELAY_TICKS = 16;
    private static final int PRUNE_INTERVAL_TICKS = 100;
    private static final int PREVIEW_IDLE_TICKS = 20;
    /** Player models drawn in menus are not entities in the level and have this id. */
    private static final int MENU_MODEL_ID = 0;
    private static final double SECONDS_PER_TICK = 0.05;

    private static final Int2ObjectMap<CapeAnimator> ANIMATORS = new Int2ObjectOpenHashMap<>();
    private static ClientLevel currentLevel;
    private static LevelBlockTops currentBlocks;
    private static int offGroundTicks = 0;
    private static int ticksSincePrune = 0;

    private static boolean renderingPreview = false;
    private static CapeAnimator previewAnimator;
    private static int previewIdleTicks = 0;

    private CapeSimManager() {}

    public static void clearAll() {
        ANIMATORS.clear();
        previewAnimator = null;
    }

    /** The blocks capes collide with, or null while the client is not in a world. */
    public static BlockTops blocks() {
        return currentBlocks;
    }

    public static void setRenderingPreview(boolean rendering) {
        renderingPreview = rendering;
    }

    /**
     * The inventory preview draws the same entity id as the world, but with its own body yaw and an ageInTicks fixed
     * to the end of the tick. Sharing one simulation makes time jump back and forth every frame, so the cape flaps
     * several times too fast. The preview therefore gets its own cape and its own clock.
     */
    public static CapeAnimator animatorFor(AvatarRenderState state) {
        if (!renderingPreview) {
            return ANIMATORS.computeIfAbsent(state.id, id -> new CapeAnimator());
        }
        previewIdleTicks = 0;
        if (previewAnimator == null) {
            previewAnimator = new CapeAnimator();
            CapeAnimator inWorld = ANIMATORS.get(state.id);
            if (inWorld != null) {
                previewAnimator.copyFlightFrom(inWorld);
            }
        }
        return previewAnimator;
    }

    /** Whether a player is drawn as part of a menu instead of the world. */
    public static boolean isInMenu(AvatarRenderState state) {
        return renderingPreview || state.id == MENU_MODEL_ID;
    }

    /** Time in seconds: the player's own in the world, so that it stops with the game, and real time in menus. */
    public static double clockFor(AvatarRenderState state) {
        return isInMenu(state) ? System.nanoTime() * 1.0e-9 : state.ageInTicks * SECONDS_PER_TICK;
    }

    public static boolean shouldRenderFor(AvatarRenderState state) {
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        if (!cfg.enabled || state.isInvisible || state.isSpectator) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && state.id == mc.player.getId()) {
            return true;
        }
        if (mc.gui.screen() != null && (mc.player == null || state.id == MENU_MODEL_ID)) {
            return true;
        }
        return cfg.renderOnOtherPlayers;
    }

    public static boolean isAirborne(AvatarRenderState state) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!showsLocalPlayer(state, player)) {
            return state.isFallFlying;
        }
        return isOffGround(player)
                && opensInAir(player.getAbilities().flying || player.isFallFlying(), offGroundTicks);
    }

    static boolean opensInAir(boolean flying, int offGroundTicks) {
        return flying || offGroundTicks >= SKY_MODE_DELAY_TICKS;
    }

    /** 0 when not falling, up to 1 at high speed. Only known for the local player. */
    public static float freefallIntensity(AvatarRenderState state) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!showsLocalPlayer(state, player) || !isOffGround(player) || player.getAbilities().flying) {
            return 0.0f;
        }
        return freefallIntensity(-player.getDeltaMovement().y, player.fallDistance);
    }

    /** @param fallSpeed in blocks per tick */
    static float freefallIntensity(double fallSpeed, double fallDistance) {
        if (fallSpeed <= 0.22 || fallDistance <= 1.2f) {
            return 0.0f;
        }
        return (float) Math.min(1.0, (fallSpeed - 0.22) / 0.85);
    }

    public static MonarchCapeConfig.HeroPose activePose(AvatarRenderState state) {
        boolean posedByGame = state.isFallFlying || state.isVisuallySwimming || state.isPassenger;
        if (posedByGame || !shouldRenderFor(state)) {
            return MonarchCapeConfig.HeroPose.NONE;
        }
        return MonarchCapeConfig.get().activePose;
    }

    private static boolean showsLocalPlayer(AvatarRenderState state, LocalPlayer player) {
        return player != null && (state.id == player.getId() || state.id == MENU_MODEL_ID);
    }

    private static boolean isOffGround(LocalPlayer player) {
        return !player.onGround() && !player.isInWater() && !player.isPassenger();
    }

    /**
     * Runs once per client tick: counts how long the player has been off the ground and drops cloth state
     * that belongs to a previous world or to entities that no longer exist.
     */
    public static void tick(Minecraft mc) {
        offGroundTicks = mc.player != null && isOffGround(mc.player) ? offGroundTicks + 1 : 0;

        if (mc.level != currentLevel) {
            currentLevel = mc.level; // Null after leaving a world, so the old level can be freed
            currentBlocks = currentLevel == null ? null : new LevelBlockTops(currentLevel);
            clearAll();
        }
        renderingPreview = false; // Safety net in case a preview render was aborted by an exception
        if (previewAnimator != null && ++previewIdleTicks >= PREVIEW_IDLE_TICKS) {
            previewAnimator = null;
        }
        if (currentLevel != null && ++ticksSincePrune >= PRUNE_INTERVAL_TICKS) {
            ticksSincePrune = 0;
            ANIMATORS.keySet().removeIf(id -> id != MENU_MODEL_ID && currentLevel.getEntity(id) == null);
        }
    }
}
