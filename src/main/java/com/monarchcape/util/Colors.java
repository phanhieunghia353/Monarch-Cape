package com.monarchcape.util;

import net.minecraft.util.Mth;

import java.awt.Color;

/** Helpers for opaque ARGB colors. */
public final class Colors {
    private static final int OPAQUE = 0xFF000000;

    private Colors() {}

    public static int opaque(int rgb) {
        return OPAQUE | rgb;
    }

    public static int shade(int argb, float factor) {
        int r = scaleChannel((argb >>> 16) & 0xFF, factor);
        int g = scaleChannel((argb >>> 8) & 0xFF, factor);
        int b = scaleChannel(argb & 0xFF, factor);
        return OPAQUE | (r << 16) | (g << 8) | b;
    }

    private static int scaleChannel(int value, float factor) {
        return Mth.clamp(Math.round(value * factor), 0, 255);
    }

    /** Returns hue, saturation and brightness, each from 0 to 1. */
    public static float[] toHsv(int argb) {
        return Color.RGBtoHSB((argb >>> 16) & 0xFF, (argb >>> 8) & 0xFF, argb & 0xFF, null);
    }

    public static int fromHsv(float hue, float saturation, float value) {
        return OPAQUE | Color.HSBtoRGB(hue, Mth.clamp(saturation, 0f, 1f), Mth.clamp(value, 0f, 1f));
    }

    /** Dark or white text, whichever reads better on the given background. */
    public static int textOn(int background) {
        int r = (background >>> 16) & 0xFF;
        int g = (background >>> 8) & 0xFF;
        int b = background & 0xFF;
        int luminance = (r * 299 + g * 587 + b * 114) / 1000;
        return luminance > 145 ? 0xFF0F172A : 0xFFFFFFFF;
    }
}
