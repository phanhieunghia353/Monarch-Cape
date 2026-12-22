package com.monarchcape.render;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.NativeImage;
import com.monarchcape.MonarchCapeClient;
import com.monarchcape.config.MonarchCapeConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Provides the built-in cloth texture and loads the player's own PNGs. An empty file name means the built-in cloth. */
public final class MonarchTextureManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(MonarchCapeClient.MOD_ID);
    private static final Identifier DEFAULT_CLOTH = MonarchCapeClient.id("textures/entity/royal_mantle_weave.png");
    private static final Path TEXTURES_DIR = FabricLoader.getInstance().getConfigDir().resolve("monarch-cape").resolve("textures");

    private static final Map<String, Identifier> LOADED = new HashMap<>();
    /** Files that are missing or failed to decode; remembered so the render loop does not hit the disk every frame. */
    private static final Set<String> UNUSABLE = new HashSet<>();
    private static boolean initialized = false;
    private static int loadCount = 0;

    private MonarchTextureManager() {}

    public static void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        registerDefaultCloth();
        try {
            Files.createDirectories(TEXTURES_DIR);
            SampleTextures.writeMissing(TEXTURES_DIR);
        } catch (IOException e) {
            LOGGER.warn("Could not prepare {}", TEXTURES_DIR, e);
        }
    }

    public static Identifier getOuterTexture() {
        return resolve(MonarchCapeConfig.get().outerTexture);
    }

    public static Identifier getInnerTexture() {
        return resolve(MonarchCapeConfig.get().innerTexture);
    }

    private static boolean isDefault(String fileName) {
        return fileName == null || fileName.isBlank();
    }

    private static Identifier resolve(String fileName) {
        ensureInitialized();
        if (isDefault(fileName) || UNUSABLE.contains(fileName)) {
            return DEFAULT_CLOTH;
        }
        Identifier loaded = LOADED.get(fileName);
        return loaded != null ? loaded : load(fileName);
    }

    private static Identifier load(String fileName) {
        try (InputStream in = Files.newInputStream(TEXTURES_DIR.resolve(fileName))) {
            NativeImage image = NativeImage.read(in);
            String safeName = fileName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
            Identifier id = MonarchCapeClient.id("dynamic/custom_" + (++loadCount) + "_" + safeName);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Monarch Cape " + fileName, image));
            LOADED.put(fileName, id);
            return id;
        } catch (Exception e) {
            LOGGER.warn("Could not load cape texture {}", fileName, e);
            UNUSABLE.add(fileName);
            return DEFAULT_CLOTH;
        }
    }

    /** Forgets a file, so it is read from disk again the next time it is needed. */
    private static void unload(String fileName) {
        UNUSABLE.remove(fileName);
        Identifier id = LOADED.remove(fileName);
        if (id != null) {
            Minecraft.getInstance().getTextureManager().release(id);
        }
    }

    /** True for the built-in cloth and for files that load correctly. */
    public static boolean isUsable(String fileName) {
        return isDefault(fileName) || !resolve(fileName).equals(DEFAULT_CLOTH);
    }

    /** Picks up files that were edited on disk. */
    public static void reloadCustomTextures() {
        List.copyOf(LOADED.keySet()).forEach(MonarchTextureManager::unload);
        UNUSABLE.clear();
    }

    /** Returns the choice before or after the current one: the built-in cloth, then every PNG in the folder. */
    public static String cycleTexture(String current, int delta) {
        List<String> choices = listTextures();
        int index = Math.max(0, choices.indexOf(current));
        String next = choices.get(Math.floorMod(index + delta, choices.size()));
        UNUSABLE.remove(next); // Picking a file again retries it, in case it was fixed on disk
        return next;
    }

    private static List<String> listTextures() {
        ensureInitialized();
        List<String> names = new ArrayList<>();
        names.add("");
        try (Stream<Path> files = Files.list(TEXTURES_DIR)) {
            files.filter(Files::isRegularFile)
                    .map(file -> file.getFileName().toString())
                    .filter(MonarchTextureManager::isPng)
                    .sorted()
                    .forEach(names::add);
        } catch (IOException e) {
            LOGGER.warn("Could not list {}", TEXTURES_DIR, e);
        }
        return names;
    }

    private static boolean isPng(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".png");
    }

    /** Copies a PNG into the textures folder. Returns its file name, or null if it is not a usable image. */
    public static String importPng(Path source) {
        ensureInitialized();
        if (!Files.isRegularFile(source)) {
            return null;
        }
        String name = source.getFileName().toString();
        if (!isPng(name)) {
            return null;
        }
        // Decode before copying so a broken file never replaces a good one of the same name
        try (InputStream in = Files.newInputStream(source); NativeImage ignored = NativeImage.read(in)) {
            Path target = TEXTURES_DIR.resolve(name);
            if (!source.toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize())) {
                Files.createDirectories(TEXTURES_DIR);
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOGGER.warn("Could not import {}", source, e);
            return null;
        }
        unload(name);
        return isUsable(name) ? name : null;
    }

    public static void openTexturesFolder() {
        ensureInitialized();
        Blaze3D.openPath(TEXTURES_DIR);
    }

    /** Near-white cloth, so it takes on the picked color. */
    private static void registerDefaultCloth() {
        int size = 64;
        NativeImage image = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int diagonal = (x + y * 2) & 3;
                int cross = (x * 2 - y) & 3;
                int level = 245 + (diagonal == 0 ? 6 : diagonal == 2 ? -4 : 0) + (cross == 1 ? 4 : 0);
                image.setPixel(x, y, SampleTextures.gray(level));
            }
        }
        Minecraft.getInstance().getTextureManager().register(DEFAULT_CLOTH, new DynamicTexture(() -> "Monarch Cape cloth", image));
    }
}
