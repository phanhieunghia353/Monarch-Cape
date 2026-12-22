package com.monarchcape.gui;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** A dial for the wind direction. 0° points up (front or north) and angles increase clockwise. */
public class WindCompassWidget extends AbstractWidget {
    private static final int GOLD = 0xFFF5C62A;
    private static final int SLATE = 0xFF94A3B8;
    private static final float ARROWHEAD_ANGLE = 2.62f;
    private static final float ARROWHEAD_LENGTH = 9.0f;

    public WindCompassWidget(int x, int y, int size) {
        super(x, y, size, size, Component.translatable("monarchcape.wind.compass"));
    }

    private int centerX() {
        return this.getX() + this.getWidth() / 2;
    }

    private int centerY() {
        return this.getY() + this.getHeight() / 2;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        int radius = Math.min(this.getWidth(), this.getHeight()) / 2 - 6;
        drawDial(g, radius, cfg.windStrength);
        drawLabels(g, radius, cfg.windRelativeToPlayer);
        drawArrow(g, radius, cfg.windAngleDeg);
    }

    private void drawDial(GuiGraphicsExtractor g, int radius, float windStrength) {
        int cx = centerX(), cy = centerY();
        g.fill(this.getX(), this.getY(), this.getX() + this.getWidth(), this.getY() + this.getHeight(), 0xB810131C);
        g.outline(this.getX(), this.getY(), this.getWidth(), this.getHeight(), this.isHovered ? GOLD : 0xAA94A3B8);
        drawCircle(g, cx, cy, radius, 0x8894A3B8);

        int strengthRadius = Math.max(4, Math.round(radius * Mth.clamp(windStrength / 2.0f, 0.08f, 1.0f)));
        drawCircle(g, cx, cy, strengthRadius, 0x55EAB937);

        g.horizontalLine(cx - radius + 12, cx + radius - 12, cy, 0x3394A3B8);
        g.verticalLine(cx, cy - radius + 12, cy + radius - 12, 0x3394A3B8);
    }

    private void drawLabels(GuiGraphicsExtractor g, int radius, boolean relativeToPlayer) {
        int cx = centerX(), cy = centerY();
        Font font = Minecraft.getInstance().font;
        String top = direction(relativeToPlayer ? "front" : "north");
        String bottom = direction(relativeToPlayer ? "back" : "south");
        String left = direction(relativeToPlayer ? "left" : "west");
        String right = direction(relativeToPlayer ? "right" : "east");
        g.centeredText(font, top, cx, cy - radius + 4, 0xFFCBD5E1);
        g.centeredText(font, bottom, cx, cy + radius - 11, GOLD);
        g.text(font, left, cx - radius + 4, cy - 4, SLATE, true);
        g.text(font, right, cx + radius - font.width(right) - 4, cy - 4, SLATE, true);
    }

    private void drawArrow(GuiGraphicsExtractor g, int radius, float angleDeg) {
        int cx = centerX(), cy = centerY();
        float angle = angleDeg * Mth.DEG_TO_RAD;
        float dirX = Mth.sin(angle);
        float dirY = -Mth.cos(angle);
        int tailX = Math.round(cx - dirX * (radius * 0.42f));
        int tailY = Math.round(cy - dirY * (radius * 0.42f));
        int tipX = Math.round(cx + dirX * (radius * 0.72f));
        int tipY = Math.round(cy + dirY * (radius * 0.72f));

        drawThickLine(g, tailX, tailY, tipX, tipY, GOLD);
        drawArrowheadSide(g, tipX, tipY, angle + ARROWHEAD_ANGLE);
        drawArrowheadSide(g, tipX, tipY, angle - ARROWHEAD_ANGLE);
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFFE2E8F0);
        g.fill(tipX - 2, tipY - 2, tipX + 3, tipY + 3, 0xFFFFE066);
        g.centeredText(Minecraft.getInstance().font, Math.round(angleDeg) + "°", cx, cy + 8, 0xFFFFFFFF);
    }

    private static void drawArrowheadSide(GuiGraphicsExtractor g, int tipX, int tipY, float angle) {
        int x = Math.round(tipX + Mth.sin(angle) * ARROWHEAD_LENGTH);
        int y = Math.round(tipY - Mth.cos(angle) * ARROWHEAD_LENGTH);
        drawThickLine(g, tipX, tipY, x, y, GOLD);
    }

    private static String direction(String name) {
        return Component.translatable("monarchcape.compass." + name).getString();
    }

    private static void drawCircle(GuiGraphicsExtractor g, int cx, int cy, int radius, int color) {
        int steps = Math.max(48, radius * 4);
        for (int i = 0; i < steps; i++) {
            float angle = (float) (i * Math.PI * 2.0 / steps);
            int x = Math.round(cx + Mth.cos(angle) * radius);
            int y = Math.round(cy + Mth.sin(angle) * radius);
            g.fill(x, y, x + 1, y + 1, color);
        }
    }

    private static void drawThickLine(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            int x = Math.round(Mth.lerp(t, x0, x1));
            int y = Math.round(Mth.lerp(t, y0, y1));
            g.fill(x - 1, y - 1, x + 2, y + 2, color);
        }
    }

    private void pointAt(double mouseX, double mouseY) {
        double dx = mouseX - centerX();
        double dy = mouseY - centerY();
        if (dx * dx + dy * dy < 4.0) { // Too close to the centre to give a direction
            return;
        }
        double angle = Math.toDegrees(Math.atan2(dx, -dy));
        MonarchCapeConfig.get().windAngleDeg = (float) ((angle + 360.0) % 360.0);
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        pointAt(event.x(), event.y());
    }

    @Override
    protected void onDrag(MouseButtonEvent event, double dragX, double dragY) {
        pointAt(event.x(), event.y());
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        this.defaultButtonNarrationText(output);
    }
}
