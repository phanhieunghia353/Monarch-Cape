package com.monarchcape.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
import com.monarchcape.util.Colors;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Settings as stored in the config file. Field and enum constant names are part of the file format. */
public class MonarchCapeConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("monarchcape");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("monarch-cape-v6.json");

    private static final int WHITE = 0xFFFFFFFF;
    /** Brightness of the inner side when one color is picked for the whole cape. */
    private static final float INNER_SHADE = 0.54f;

    private static MonarchCapeConfig instance;
    private static boolean unreadableFileOnDisk = false;

    public enum HeroPose {
        NONE("none"),
        @SerializedName(value = "OUTSTRETCHED", alternate = "SENTRY_OUTSTRETCHED") // Name used before 0.1.0-beta.7
        OUTSTRETCHED("outstretched"),
        MONARCH_CROSSED("crossed"),
        EMPEROR_BEHIND_BACK("behind_back"),
        HERO_HANDS_ON_HIPS("on_hips"),
        DIVINE_ASCENSION("raised");

        private final String key;

        HeroPose(String key) {
            this.key = key;
        }

        public Component label() {
            return Component.translatable("monarchcape.pose." + key);
        }
    }

    /** Which side of the cape the color picker changes. */
    public enum ColorEditTarget {
        BOTH_UNIFIED("both"),
        OUTER_ONLY("outer"),
        INNER_ONLY("inner");

        private final String key;

        ColorEditTarget(String key) {
            this.key = key;
        }

        public Component label() {
            return Component.translatable("monarchcape.color." + key);
        }

        public ColorEditTarget next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public boolean enabled = true;
    public boolean hideVanillaCape = true;
    public boolean renderOnOtherPlayers = false;

    public HeroPose activePose = HeroPose.NONE;
    public HeroPose lastSelectedPose = HeroPose.OUTSTRETCHED;
    public float skyArmAngle = 1.20f;

    public ColorEditTarget colorTarget = ColorEditTarget.BOTH_UNIFIED;
    public int outerColor = 0xFF990E18;
    public int innerColor = 0xFF4D060C;

    /** File names in the textures folder; empty for the built-in cloth. */
    public String outerTexture = "";
    public String innerTexture = "";

    public float scaleWidth = 1.00f;
    public float scaleLength = 1.00f;

    public float windAngleDeg = 180.0f;
    public boolean windRelativeToPlayer = true;
    public float windStrength = 1.00f;
    public float waveAmplitude = 1.50f;
    public float waveSpeed = 1.00f;
    public float waveFrequency = 2.50f;
    public float pleatDepth = 0.10f;

    public int activeColor() {
        return colorTarget == ColorEditTarget.INNER_ONLY ? innerColor : outerColor;
    }

    public void applyPickedColor(int rgb) {
        int color = Colors.opaque(rgb);
        switch (colorTarget) {
            case BOTH_UNIFIED -> {
                outerColor = color;
                // White shows a texture's own colors, so it must not darken a custom inner texture
                boolean showInnerTexture = color == WHITE && !innerTexture.isEmpty();
                innerColor = showInnerTexture ? WHITE : Colors.shade(color, INNER_SHADE);
            }
            case OUTER_ONLY -> outerColor = color;
            case INNER_ONLY -> innerColor = color;
        }
    }

    public void selectPose(HeroPose pose) {
        activePose = pose;
        if (pose != HeroPose.NONE) {
            lastSelectedPose = pose;
        }
    }

    /** Turns the last selected pose on, or the current one off. */
    public void togglePose() {
        if (activePose == HeroPose.NONE) {
            activePose = lastSelectedPose;
        } else {
            lastSelectedPose = activePose;
            activePose = HeroPose.NONE;
        }
    }

    public static MonarchCapeConfig get() {
        if (instance == null) {
            load();
        }
        return instance;
    }

    public static void load() {
        if (Files.exists(CONFIG_PATH)) {
            instance = read();
            if (instance != null) {
                return;
            }
            unreadableFileOnDisk = true;
        }
        instance = new MonarchCapeConfig();
        save();
    }

    private static MonarchCapeConfig read() {
        try (Reader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
            MonarchCapeConfig loaded = GSON.fromJson(reader, MonarchCapeConfig.class);
            if (loaded != null) {
                loaded.replaceInvalidValues();
            }
            return loaded;
        } catch (Exception e) {
            LOGGER.warn("Could not read {}, falling back to defaults", CONFIG_PATH, e);
            return null;
        }
    }

    /** Gson leaves null behind for unknown enum constants and explicit nulls. */
    private void replaceInvalidValues() {
        if (activePose == null) activePose = HeroPose.NONE;
        if (lastSelectedPose == null || lastSelectedPose == HeroPose.NONE) lastSelectedPose = HeroPose.OUTSTRETCHED;
        if (colorTarget == null) colorTarget = ColorEditTarget.BOTH_UNIFIED;
        if (outerTexture == null) outerTexture = "";
        if (innerTexture == null) innerTexture = "";
    }

    public static void save() {
        if (instance == null) {
            return;
        }
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            if (unreadableFileOnDisk && Files.exists(CONFIG_PATH)) {
                backUpUnreadableFile();
            }
            // Write to a temp file, then swap it in, so a crash mid-write cannot truncate the real config
            Path temp = CONFIG_PATH.resolveSibling("monarch-cape-v6.json.tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(instance, writer);
            }
            Files.move(temp, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("Could not save {}", CONFIG_PATH, e);
        }
    }

    /** Settings that could not be read are never overwritten. If moving them fails, saving is skipped. */
    private static void backUpUnreadableFile() throws IOException {
        Path backup = CONFIG_PATH.resolveSibling("monarch-cape-v6.broken-" + System.currentTimeMillis() + ".json");
        Files.move(CONFIG_PATH, backup);
        unreadableFileOnDisk = false;
        LOGGER.warn("Kept the unreadable config as {}", backup);
    }
}
