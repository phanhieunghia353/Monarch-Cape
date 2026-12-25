package com.monarchcape;

import com.mojang.blaze3d.platform.InputConstants;
import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.gui.WindControlScreen;
import com.monarchcape.physics.CapeSimManager;
import com.monarchcape.render.CapeRenderer;
import com.monarchcape.render.MonarchTextureManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class MonarchCapeClient implements ClientModInitializer {
    public static final String MOD_ID = "monarchcape";

    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(id("main"));

    private KeyMapping openStudioKey;
    private KeyMapping togglePoseKey;

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitializeClient() {
        MonarchCapeConfig.load();
        CapeRenderer.register();
        openStudioKey = registerKey("key.monarchcape.open_wind_studio", InputConstants.KEY_K);
        togglePoseKey = registerKey("key.monarchcape.toggle_sky_pose", InputConstants.KEY_V);
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    private static KeyMapping registerKey(String name, int defaultKey) {
        return KeyMappingHelper.registerKeyMapping(
                new KeyMapping(name, InputConstants.Type.KEYBOARD, defaultKey, CATEGORY));
    }

    private void onClientTick(Minecraft client) {
        if (client.level != null) {
            MonarchTextureManager.ensureInitialized();
        }
        CapeSimManager.tick(client);
        CapeRenderer.releaseUnused();

        while (openStudioKey.consumeClick()) {
            if (!(client.gui.screen() instanceof WindControlScreen)) {
                client.gui.setScreen(new WindControlScreen(client.gui.screen()));
            }
        }
        while (togglePoseKey.consumeClick()) {
            togglePose(client);
        }
    }

    private static void togglePose(Minecraft client) {
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        cfg.togglePose();
        MonarchCapeConfig.save();
        if (client.player == null) {
            return;
        }
        String message = cfg.activePose == MonarchCapeConfig.HeroPose.NONE
                ? "§7" + Component.translatable("monarchcape.pose.disabled").getString()
                : "§6§l✦ " + Component.translatable("monarchcape.pose.enabled", cfg.activePose.label()).getString() + " ✦";
        client.player.sendOverlayMessage(Component.literal(message));
    }
}
