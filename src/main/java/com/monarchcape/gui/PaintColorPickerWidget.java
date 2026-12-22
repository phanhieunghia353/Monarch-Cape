package com.monarchcape.gui;

import com.mojang.blaze3d.platform.NativeImage;
import com.monarchcape.MonarchCapeClient;
import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.util.Colors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import java.util.Locale;

/** Color picker with a hue/saturation field, a brightness bar, previews of both sides and a row of swatches. */
public class PaintColorPickerWidget extends AbstractWidget {
    private static final Identifier SPECTRUM_ID = MonarchCapeClient.id("gui/paint_spectrum");
    private static final int SPECTRUM_WIDTH = 96;
    private static final int SPECTRUM_HEIGHT = 64;
    private static final float MIN_BRIGHTNESS = 0.04f;

    private static final int BAR_WIDTH = 14;
    private static final int GAP = 6;
    private static final int SWATCH_HEIGHT = 15;
    private static final int SWATCH_GAP = 2;

    private static final int[] SWATCHES = {
            0xFF990E18, 0xFFDC2626, 0xFFEA580C, 0xFFF2BE24, 0xFF16A34A, 0xFF0284C7,
            0xFF142C5E, 0xFF581C87, 0xFFBE185D, 0xFFFFFFFF, 0xFF94A3B8, 0xFF14141A
    };

    private static DynamicTexture spectrum;
    private static float spectrumBrightness = -1.0f;

    private enum DragArea { NONE, SPECTRUM, BRIGHTNESS }

    private DragArea dragging = DragArea.NONE;
    private float hue;
    private float saturation;
    private float brightness;

    public PaintColorPickerWidget(int x, int y, int width, int height) {
        super(x, y, width, height, Component.translatable("monarchcape.color.picker"));
        syncFromConfig();
    }

    /** Moves the cursors to the color currently being edited. */
    public void syncFromConfig() {
        float[] hsv = Colors.toHsv(MonarchCapeConfig.get().activeColor());
        this.hue = hsv[0];
        this.saturation = hsv[1];
        this.brightness = Math.max(MIN_BRIGHTNESS, hsv[2]);
    }

    /** Redraws the spectrum texture when the brightness has changed noticeably. */
    private static void updateSpectrum(float brightness) {
        float rounded = Math.round(brightness * 50.0f) / 50.0f;
        if (spectrum != null && Math.abs(rounded - spectrumBrightness) < 0.005f) {
            return;
        }
        spectrumBrightness = rounded;
        if (spectrum == null) {
            NativeImage image = new NativeImage(SPECTRUM_WIDTH, SPECTRUM_HEIGHT, false);
            fillSpectrum(image, rounded);
            spectrum = new DynamicTexture(() -> "Monarch Cape color spectrum", image);
            Minecraft.getInstance().getTextureManager().register(SPECTRUM_ID, spectrum);
        } else if (spectrum.getPixels() != null) {
            fillSpectrum(spectrum.getPixels(), rounded);
            spectrum.upload();
        }
    }

    private static void fillSpectrum(NativeImage image, float brightness) {
        for (int y = 0; y < SPECTRUM_HEIGHT; y++) {
            float saturation = 1.0f - (float) y / (SPECTRUM_HEIGHT - 1);
            for (int x = 0; x < SPECTRUM_WIDTH; x++) {
                float hue = (float) x / (SPECTRUM_WIDTH - 1);
                image.setPixel(x, y, Colors.fromHsv(hue, saturation, brightness));
            }
        }
    }

    // Layout: spectrum, brightness bar and previews side by side, with the swatches below

    private int spectrumWidth() {
        return this.getWidth() - 86;
    }

    private int spectrumHeight() {
        return this.getHeight() - GAP - SWATCH_HEIGHT - 1;
    }

    private int barX() {
        return this.getX() + spectrumWidth() + GAP;
    }

    private int previewX() {
        return barX() + BAR_WIDTH + GAP;
    }

    private int swatchY() {
        return this.getY() + spectrumHeight() + GAP;
    }

    private int swatchWidth() {
        return (this.getWidth() - SWATCH_GAP * (SWATCHES.length - 1)) / SWATCHES.length;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        drawSpectrum(g);
        drawBrightnessBar(g);
        drawPreviews(g, cfg);
        drawSwatches(g, cfg.activeColor());
    }

    private void drawSpectrum(GuiGraphicsExtractor g) {
        updateSpectrum(this.brightness);
        int x = this.getX(), y = this.getY(), w = spectrumWidth(), h = spectrumHeight();
        g.blit(SPECTRUM_ID, x, y, x + w, y + h, 0f, 1f, 0f, 1f);
        g.outline(x - 1, y - 1, w + 2, h + 2, 0xFFCBD5E1);

        int cursorX = x + Math.round(this.hue * (w - 1));
        int cursorY = y + Math.round((1.0f - this.saturation) * (h - 1));
        g.outline(cursorX - 3, cursorY - 3, 7, 7, 0xFF000000);
        g.outline(cursorX - 2, cursorY - 2, 5, 5, 0xFFFFFFFF);
    }

    private void drawBrightnessBar(GuiGraphicsExtractor g) {
        int x = barX(), y = this.getY(), h = spectrumHeight();
        int brightest = Colors.fromHsv(this.hue, this.saturation, 1.0f);
        g.fillGradient(x, y, x + BAR_WIDTH, y + h, brightest, 0xFF050507);
        g.outline(x - 1, y - 1, BAR_WIDTH + 2, h + 2, 0xFFCBD5E1);

        int cursorY = y + Math.round((1.0f - this.brightness) * (h - 1));
        g.fill(x - 2, cursorY - 1, x + BAR_WIDTH + 2, cursorY + 2, 0xFFF5C62A);
    }

    /** One box per side of the cape, with the hex code of the edited color underneath. */
    private void drawPreviews(GuiGraphicsExtractor g, MonarchCapeConfig cfg) {
        Font font = Minecraft.getInstance().font;
        int x = previewX(), y = this.getY();
        int w = this.getX() + this.getWidth() - x;
        int boxHeight = (spectrumHeight() - 14) / 2;
        drawPreview(g, font, x, y, w, boxHeight, cfg.outerColor, 0xFFE2E8F0, "monarchcape.color.outer_preview");
        drawPreview(g, font, x, y + boxHeight + 4, w, boxHeight, cfg.innerColor, 0xFF94A3B8, "monarchcape.color.inner_preview");

        String hex = String.format(Locale.ROOT, "#%06X", cfg.activeColor() & 0xFFFFFF);
        g.centeredText(font, hex, x + w / 2, y + boxHeight * 2 + 6, 0xFFF8FAFC);
    }

    private static void drawPreview(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int color, int border, String label) {
        g.fill(x, y, x + w, y + h, color);
        g.outline(x, y, w, h, border);
        g.centeredText(font, Component.translatable(label), x + w / 2, y + (h - 8) / 2, Colors.textOn(color));
    }

    private void drawSwatches(GuiGraphicsExtractor g, int activeColor) {
        int y = swatchY(), w = swatchWidth();
        for (int i = 0; i < SWATCHES.length; i++) {
            int x = this.getX() + i * (w + SWATCH_GAP);
            boolean selected = Colors.opaque(activeColor) == SWATCHES[i];
            g.fill(x, y, x + w, y + SWATCH_HEIGHT, SWATCHES[i]);
            g.outline(x, y, w, SWATCH_HEIGHT, selected ? 0xFFFACC15 : 0xFF475569);
        }
    }

    private DragArea areaAt(double mouseX, double mouseY) {
        if (mouseY < this.getY() || mouseY > this.getY() + spectrumHeight()) {
            return DragArea.NONE;
        }
        if (mouseX >= this.getX() && mouseX <= this.getX() + spectrumWidth()) {
            return DragArea.SPECTRUM;
        }
        if (mouseX >= barX() - 3 && mouseX <= barX() + BAR_WIDTH + 3) {
            return DragArea.BRIGHTNESS;
        }
        return DragArea.NONE;
    }

    private void pickSwatch(double mouseX, double mouseY) {
        int index = (int) ((mouseX - this.getX()) / (swatchWidth() + SWATCH_GAP));
        if (mouseY >= swatchY() && index >= 0 && index < SWATCHES.length) {
            MonarchCapeConfig.get().applyPickedColor(SWATCHES[index]);
            syncFromConfig();
        }
    }

    private void dragTo(double mouseX, double mouseY) {
        if (dragging == DragArea.NONE) {
            return;
        }
        float down = Mth.clamp((float) (mouseY - this.getY()) / Math.max(1, spectrumHeight() - 1), 0.0f, 1.0f);
        if (dragging == DragArea.SPECTRUM) {
            this.hue = Mth.clamp((float) (mouseX - this.getX()) / Math.max(1, spectrumWidth() - 1), 0.0f, 1.0f);
            this.saturation = 1.0f - down;
        } else {
            this.brightness = Math.max(MIN_BRIGHTNESS, 1.0f - down);
        }
        MonarchCapeConfig.get().applyPickedColor(Colors.fromHsv(this.hue, this.saturation, this.brightness));
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        dragging = areaAt(event.x(), event.y());
        if (dragging == DragArea.NONE) {
            pickSwatch(event.x(), event.y());
        } else {
            dragTo(event.x(), event.y());
        }
    }

    @Override
    protected void onDrag(MouseButtonEvent event, double dragX, double dragY) {
        dragTo(event.x(), event.y());
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        dragging = DragArea.NONE;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        this.defaultButtonNarrationText(output);
    }
}
