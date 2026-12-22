package com.monarchcape.render;

import com.mojang.blaze3d.platform.NativeImage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The example textures placed in the textures folder, meant as starting points for the player's own. */
final class SampleTextures {
    private static final int SIZE = 128;
    private static final int GOLD = 0xFFF5C636;
    private static final int TRANSPARENT = 0x00000000;

    private interface Painter {
        int colorAt(int x, int y);
    }

    private SampleTextures() {}

    static void writeMissing(Path folder) throws IOException {
        write(folder.resolve("sample_gold_trim.png"), SampleTextures::goldTrim);
        write(folder.resolve("sample_tattered_hem.png"), SampleTextures::tatteredHem);
        write(folder.resolve("sample_starry_lining.png"), SampleTextures::starryLining);
    }

    private static void write(Path file, Painter painter) throws IOException {
        if (Files.exists(file)) {
            return;
        }
        try (NativeImage image = new NativeImage(SIZE, SIZE, false)) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    image.setPixel(x, y, painter.colorAt(x, y));
                }
            }
            image.writeToFile(file);
        }
    }

    static int gray(int level) {
        return 0xFF000000 | (level << 16) | (level << 8) | level;
    }

    /** Gold border and emblem on white cloth, which takes on whatever color is picked. */
    private static int goldTrim(int x, int y) {
        boolean border = x < 5 || x >= 123 || y >= 121;
        boolean innerLine = ((x == 9 || x == 118) && y < 118) || (y == 116 && x >= 9 && x <= 118);
        double diamond = Math.abs(x - 64) + Math.abs(y - 46) * 0.75;
        boolean emblem = diamond <= 6 || (diamond >= 13 && diamond <= 18);
        if (border || innerLine || emblem) {
            return GOLD;
        }
        return gray(((x + y * 2) & 3) == 0 ? 250 : 242);
    }

    /** Ragged hem, to show that transparent pixels are cut out. */
    private static int tatteredHem(int x, int y) {
        double jag = Math.sin(x * 0.32) * 7.0 + Math.cos(x * 0.78) * 4.5 + Math.sin(x * 1.45) * 2.5;
        int hem = (int) Math.round(112 + jag);
        if (y > hem) {
            return TRANSPARENT;
        }
        int shadow = y == hem ? 45 : y > hem - 8 ? 22 : 0;
        int weave = ((x + y) & 3) == 0 ? 5 : 0;
        return gray(245 - shadow + weave);
    }

    /** Night sky, made for the inner side. */
    private static int starryLining(int x, int y) {
        int hash = (x * 73856093) ^ (y * 19349663);
        if ((hash & 0xFF) == 0x3A) {
            return 0xFFFFF4C2;
        }
        if ((hash & 0x7F) == 0x15) {
            return 0xFF93C5FD;
        }
        return 0xFF000000 | ((18 + y / 8) << 16) | ((22 + y / 10) << 8) | (46 + y / 5);
    }
}
