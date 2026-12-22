package com.monarchcape.gui;

import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.physics.CapeSimManager;
import com.monarchcape.render.MonarchTextureManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/** The cape studio: a panel beside the game with tabs for wind, colors and poses. It does not pause the game. */
public class WindControlScreen extends Screen {
    private static final int GOLD = 0xFFF5C62A;
    private static final int GREEN = 0xFF4ADE80;
    private static final int LIGHT_GRAY = 0xFFCBD5E1;

    /** Panel height needed by the one-column layout; anything shorter (e.g. 1080p at GUI scale 4) uses the compact one. */
    private static final int FULL_LAYOUT_MIN_HEIGHT = 296;
    private static final int PADDING = 10;
    private static final int TEXT_HEIGHT = 9;
    private static final int THUMBNAIL_SIZE = 19;
    private static final int ARROW_WIDTH = 18;
    private static final long TOAST_MILLIS = 3500L;
    private static final String BROKEN_PNG = "monarchcape.toast.broken_png";

    private enum Tab {
        WIND("monarchcape.tab.wind"),
        COLORS("monarchcape.tab.colors"),
        POSES("monarchcape.tab.poses");

        private final String key;

        Tab(String key) {
            this.key = key;
        }

        Component label(boolean selected) {
            return selected ? Component.literal("§e§l" + translate(key)) : Component.translatable(key);
        }
    }

    /** Which side of the cape gets a file dropped onto the window. */
    private enum DropTarget {
        OUTER("monarchcape.texture.drop_outer"),
        INNER("monarchcape.texture.drop_inner"),
        BOTH("monarchcape.texture.drop_both");

        private final String key;

        DropTarget(String key) {
            this.key = key;
        }

        Component label() {
            return Component.translatable(key);
        }

        DropTarget next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    // Static, so reopening the screen returns to where the player left off
    private static Tab currentTab = Tab.WIND;
    private static DropTarget dropTarget = DropTarget.OUTER;

    private final Screen parent;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int contentX;
    private int contentWidth;
    private boolean compact;
    private int outerRowY;
    private int innerRowY;
    private PaintColorPickerWidget colorPicker;
    private String toast = "";
    private long toastUntil = 0L;

    public WindControlScreen(Screen parent) {
        super(Component.translatable("monarchcape.screen.title"));
        this.parent = parent;
    }

    private static String translate(String key) {
        return Component.translatable(key).getString();
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(266, this.width - 16);
        this.panelHeight = Math.min(352, this.height - 12);
        this.panelX = 10;
        this.panelY = Math.max(6, (this.height - this.panelHeight) / 2);
        this.contentX = panelX + PADDING;
        this.contentWidth = panelWidth - PADDING * 2;
        this.compact = panelHeight < FULL_LAYOUT_MIN_HEIGHT;

        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        int tabY = panelY + 22;
        addTabButtons(tabY);
        int y = tabY + 23;
        switch (currentTab) {
            case WIND -> initWindTab(cfg, y);
            case COLORS -> initColorsTab(cfg, y);
            case POSES -> initPosesTab(cfg, y);
        }
        addFooter(cfg);
    }

    private Button addButton(Component label, int x, int y, int width, int height, Button.OnPress onPress) {
        return this.addRenderableWidget(Button.builder(label, onPress).bounds(x, y, width, height).build());
    }

    private void addTabButtons(int y) {
        int tabWidth = (contentWidth - 6) / 3;
        int x = contentX;
        for (Tab tab : Tab.values()) {
            boolean last = tab == Tab.POSES;
            int width = last ? contentX + contentWidth - x : tabWidth; // The last tab takes up the rounding
            addButton(tab.label(tab == currentTab), x, y, width, 18, b -> showTab(tab));
            x += tabWidth + 3;
        }
    }

    private void addFooter(MonarchCapeConfig cfg) {
        int halfWidth = (contentWidth - 4) / 2;
        addButton(enabledLabel(cfg), contentX, footerY(), halfWidth, 19, b -> {
            cfg.enabled = !cfg.enabled;
            if (!cfg.enabled) {
                CapeSimManager.clearAll();
            }
            b.setMessage(enabledLabel(cfg));
        });
        addButton(Component.translatable("monarchcape.button.save_close"),
                contentX + halfWidth + 4, footerY(), halfWidth, 19, b -> this.onClose());
    }

    private int footerY() {
        return panelY + panelHeight - 25;
    }

    private void showTab(Tab tab) {
        currentTab = tab;
        this.init(this.width, this.height);
    }

    private void initWindTab(MonarchCapeConfig cfg, int y) {
        int compassSize = compact ? 86 : 98;
        this.addRenderableWidget(new WindCompassWidget(contentX, y, compassSize));

        int x = contentX + compassSize + 8;
        int width = contentWidth - compassSize - 8;
        int halfWidth = (width - 4) / 2;
        int rightX = x + halfWidth + 4;
        addButton(windModeLabel(cfg), x, y, width, 19, b -> {
            cfg.windRelativeToPlayer = !cfg.windRelativeToPlayer;
            b.setMessage(windModeLabel(cfg));
        });
        addButton(Component.translatable("monarchcape.wind.back"), x, y + 23, halfWidth, 18, b -> cfg.windAngleDeg = 180f);
        addButton(Component.translatable("monarchcape.wind.front"), rightX, y + 23, halfWidth, 18, b -> cfg.windAngleDeg = 0f);
        addButton(Component.translatable("monarchcape.wind.left"), x, y + 44, halfWidth, 18, b -> cfg.windAngleDeg = 270f);
        addButton(Component.translatable("monarchcape.wind.right"), rightX, y + 44, halfWidth, 18, b -> cfg.windAngleDeg = 90f);
        addButton(Component.translatable("monarchcape.wind.to_colors"), x, y + 66, width, 19, b -> showTab(Tab.COLORS));

        int top = y + compassSize + (compact ? 4 : 6);
        addWindSlider(0, top, cfg.windStrength, 0.0f, 1.8f, percent("monarchcape.slider.strength"), v -> cfg.windStrength = (float) v);
        addWindSlider(1, top, cfg.waveAmplitude, 0.0f, 2.4f, percent("monarchcape.slider.wave_height"), v -> cfg.waveAmplitude = (float) v);
        addWindSlider(2, top, cfg.waveFrequency, 0.8f, 3.5f, decimal("monarchcape.slider.wave_count", "%.1f"), v -> cfg.waveFrequency = (float) v);
        addWindSlider(3, top, cfg.waveSpeed, 0.2f, 2.5f, decimal("monarchcape.slider.wave_speed", "%.2f"), v -> cfg.waveSpeed = (float) v);
        addWindSlider(4, top, cfg.scaleWidth, 0.4f, 2.2f, percent("monarchcape.slider.width"), v -> cfg.scaleWidth = (float) v);
        addWindSlider(5, top, cfg.scaleLength, 0.4f, 2.2f, percent("monarchcape.slider.length"), v -> cfg.scaleLength = (float) v);
    }

    private static DoubleFunction<Component> percent(String key) {
        return value -> Component.translatable(key, Math.round(value * 100));
    }

    private static DoubleFunction<Component> decimal(String key, String format) {
        return value -> Component.translatable(key, String.format(Locale.ROOT, format, value));
    }

    /** Places slider number {@code index} in one full-width column, or in two columns when the panel is short. */
    private void addWindSlider(
            int index, int top, float current, float min, float max,
            DoubleFunction<Component> label, DoubleConsumer onChange
    ) {
        int x = contentX;
        int y = top + index * 20;
        int width = contentWidth;
        if (compact) {
            width = (contentWidth - 4) / 2;
            x += (index % 2) * (width + 4);
            y = top + (index / 2) * 19;
        }
        this.addRenderableWidget(new FloatSlider(x, y, width, 18, current, min, max, label, onChange));
    }

    private void initColorsTab(MonarchCapeConfig cfg, int y) {
        int targetWidth = contentWidth - 78;
        addButton(cfg.colorTarget.label(), contentX, y, targetWidth, 18, b -> {
            cfg.colorTarget = cfg.colorTarget.next();
            b.setMessage(cfg.colorTarget.label());
            colorPicker.syncFromConfig();
        });
        addButton(Component.translatable("monarchcape.color.original"), contentX + targetWidth + 4, y, 74, 18, b -> {
            cfg.applyPickedColor(0xFFFFFF); // White leaves the colors of a texture unchanged
            colorPicker.syncFromConfig();
        });
        y += compact ? 20 : 22;

        this.colorPicker = new PaintColorPickerWidget(contentX, y, contentWidth, compact ? 72 : 96);
        this.addRenderableWidget(this.colorPicker);
        y += compact ? 74 : 102;

        int rowStep = compact ? 20 : 23;
        this.outerRowY = y;
        addTextureRow(y, "monarchcape.texture.outer", cfg.outerTexture, delta -> {
            cfg.outerTexture = MonarchTextureManager.cycleTexture(cfg.outerTexture, delta);
            onTexturePicked(cfg.outerTexture);
        });
        y += rowStep;
        this.innerRowY = y;
        addTextureRow(y, "monarchcape.texture.inner", cfg.innerTexture, delta -> {
            cfg.innerTexture = MonarchTextureManager.cycleTexture(cfg.innerTexture, delta);
            onTexturePicked(cfg.innerTexture);
        });
        y += rowStep;
        addFileButtons(cfg, y);
    }

    private interface TextureCycler {
        void cycle(int delta);
    }

    /** Previous, name and next buttons, leaving room for the thumbnail on the left. */
    private void addTextureRow(int y, String labelKey, String fileName, TextureCycler cycler) {
        int x = contentX + THUMBNAIL_SIZE + 5;
        int nameWidth = contentX + contentWidth - x - (ARROW_WIDTH + 2) * 2;
        addButton(Component.literal("<"), x, y, ARROW_WIDTH, 19, b -> cycler.cycle(-1));
        x += ARROW_WIDTH + 2;
        addButton(Component.translatable(labelKey, shortName(fileName)), x, y, nameWidth, 19, b -> cycler.cycle(1));
        x += nameWidth + 2;
        addButton(Component.literal(">"), x, y, ARROW_WIDTH, 19, b -> cycler.cycle(1));
    }

    private void onTexturePicked(String fileName) {
        if (!MonarchTextureManager.isUsable(fileName)) {
            showToast(BROKEN_PNG);
        }
        showTab(Tab.COLORS);
    }

    private void addFileButtons(MonarchCapeConfig cfg, int y) {
        int third = (contentWidth - 6) / 3;
        addButton(dropTarget.label(), contentX, y, third + 10, 18, b -> {
            dropTarget = dropTarget.next();
            b.setMessage(dropTarget.label());
        });
        addButton(Component.translatable("monarchcape.texture.open_folder"), contentX + third + 13, y, third - 2, 18, b -> {
            MonarchTextureManager.openTexturesFolder();
            showToast("monarchcape.toast.folder_opened");
        });
        int reloadX = third * 2 + 14;
        addButton(Component.translatable("monarchcape.texture.reload"), contentX + reloadX, y, contentWidth - reloadX, 18, b -> {
            MonarchTextureManager.reloadCustomTextures();
            boolean usable = MonarchTextureManager.isUsable(cfg.outerTexture) && MonarchTextureManager.isUsable(cfg.innerTexture);
            showToast(usable ? "monarchcape.toast.reloaded" : BROKEN_PNG);
        });
    }

    private void initPosesTab(MonarchCapeConfig cfg, int y) {
        y += 14; // Room for the hint
        for (MonarchCapeConfig.HeroPose pose : MonarchCapeConfig.HeroPose.values()) {
            String marker = pose == cfg.activePose ? "§6§l✦ " : "§7○ ";
            addButton(Component.literal(marker + pose.label().getString()), contentX, y, contentWidth, compact ? 18 : 20, b -> {
                cfg.selectPose(pose);
                MonarchCapeConfig.save();
                showTab(Tab.POSES);
            });
            y += compact ? 19 : 23;
        }
        y += compact ? 2 : 4;
        this.addRenderableWidget(new FloatSlider(
                contentX, y, contentWidth, 18, cfg.skyArmAngle, 0.45f, 1.75f,
                angle -> Component.translatable("monarchcape.pose.arm_spread", Math.round(Math.toDegrees(angle))),
                angle -> cfg.skyArmAngle = (float) angle));
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (paths.isEmpty()) {
            return;
        }
        String imported = null;
        for (Path path : paths) {
            String fileName = MonarchTextureManager.importPng(path);
            if (fileName != null) {
                imported = fileName;
            }
        }
        if (imported == null) {
            showToast("monarchcape.toast.import_failed");
            return;
        }
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        if (dropTarget != DropTarget.INNER) {
            cfg.outerTexture = imported;
        }
        if (dropTarget != DropTarget.OUTER) {
            cfg.innerTexture = imported;
        }
        MonarchCapeConfig.save();
        showTab(Tab.COLORS);
        showToast("monarchcape.toast.imported");
    }

    private void showToast(String key) {
        this.toast = translate(key);
        this.toastUntil = System.currentTimeMillis() + TOAST_MILLIS;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (this.minecraft.level == null) {
            super.extractBackground(g, mouseX, mouseY, partialTick);
        }
        g.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xD80D1017);
        g.outline(panelX, panelY, panelWidth, panelHeight, 0xFFD4AF37);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        drawTitleAndStatus(g);
        if (currentTab == Tab.COLORS) {
            drawThumbnail(g, MonarchTextureManager.getOuterTexture(), outerRowY, 0xFFE2E8F0);
            drawThumbnail(g, MonarchTextureManager.getInnerTexture(), innerRowY, 0xFF94A3B8);
            int hintY = innerRowY + 46;
            if (hintY + TEXT_HEIGHT <= footerY()) {
                drawCentered(g, "§7" + translate("monarchcape.texture.hint"), hintY, LIGHT_GRAY);
            }
        } else if (currentTab == Tab.POSES) {
            drawCentered(g, "§7" + translate("monarchcape.pose.hint"), panelY + 47, LIGHT_GRAY);
        }
    }

    /**
     * Toasts and the tip go on a line under the panel. If the panel fills the height of the screen there is no such
     * line, so toasts replace the title instead.
     */
    private void drawTitleAndStatus(GuiGraphicsExtractor g) {
        int statusX = panelX + 6;
        int statusY = panelY + panelHeight + 4;
        boolean roomForStatus = statusY + TEXT_HEIGHT <= this.height;
        boolean showingToast = System.currentTimeMillis() < toastUntil;

        if (showingToast && !roomForStatus) {
            drawCentered(g, "§a✦ " + toast, panelY + 8, GREEN);
        } else {
            drawCentered(g, "✦ " + translate("monarchcape.screen.header") + " ✦", panelY + 8, GOLD);
        }
        if (!roomForStatus) {
            return;
        }
        if (showingToast) {
            g.text(this.getFont(), Component.literal("§a✦ " + toast), statusX, statusY, GREEN, true);
        } else if (this.minecraft.level != null) {
            g.text(this.getFont(), Component.translatable("monarchcape.screen.tip"), statusX, statusY, 0xFFE2E8F0, true);
        }
    }

    private void drawCentered(GuiGraphicsExtractor g, String text, int y, int color) {
        g.centeredText(this.getFont(), Component.literal(text), panelX + panelWidth / 2, y, color);
    }

    private void drawThumbnail(GuiGraphicsExtractor g, Identifier texture, int y, int border) {
        g.blit(texture, contentX, y, contentX + THUMBNAIL_SIZE, y + THUMBNAIL_SIZE, 0f, 1f, 0f, 1f);
        g.outline(contentX, y, THUMBNAIL_SIZE, THUMBNAIL_SIZE, border);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
    }

    @Override
    public void removed() {
        MonarchCapeConfig.save();
    }

    private static String shortName(String fileName) {
        if (fileName.isBlank()) {
            return translate("monarchcape.texture.default");
        }
        String name = fileName.endsWith(".png") ? fileName.substring(0, fileName.length() - 4) : fileName;
        return name.length() > 17 ? name.substring(0, 16) + "…" : name;
    }

    private static Component windModeLabel(MonarchCapeConfig cfg) {
        return Component.translatable(cfg.windRelativeToPlayer ? "monarchcape.wind.follow_player" : "monarchcape.wind.world");
    }

    private static Component enabledLabel(MonarchCapeConfig cfg) {
        return Component.translatable(cfg.enabled ? "monarchcape.button.cape_on" : "monarchcape.button.cape_off");
    }
}
