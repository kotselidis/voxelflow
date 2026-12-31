package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.kotselidis.voxelflow.dialogue.DialogueService;
import io.github.kotselidis.voxelflow.dialogue.ProperNames;
import io.github.kotselidis.voxelflow.mod.Settings;
import io.github.kotselidis.voxelflow.voice.Hearing;
import io.github.kotselidis.voxelflow.voice.Microphone;
import io.github.kotselidis.voxelflow.voice.SystemMicrophone;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lets a player speak to the nearest villager while holding a key. A speech recognition model, the file that
 * voxelflow.hearing names, writes down the words on this computer; the sound itself is not kept or sent anywhere.
 */
public final class PlayerVoice implements ClientModInitializer {
    public static final String KEY = "key.voxelflow.speak";
    /** For the same, but the words say what to create. */
    public static final String WISH_KEY = "key.voxelflow.wish";

    /** Told about everything the player says. */
    public interface Listener {
        /** On the render thread, as the player starts to speak. The result is told what was said. */
        Heard speaking();
    }

    /** Called on the hearing thread, with an empty text when no words were recognised. */
    public interface Heard {
        void said(String text, short[] samples, double millis);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final String MODEL = Settings.get("hearing");
    private static final int UPDATE_MILLIS = 250;
    /** People let go of the key a little early. */
    private static final int TAIL_MILLIS = 200;
    private static volatile Listener listener;
    private static volatile Microphone microphone = new SystemMicrophone();

    // Only touched by the hearing thread.
    private Hearing hearing;
    private volatile boolean held;
    private volatile boolean busy;

    public static void listen(Listener listener) {
        PlayerVoice.listener = listener;
    }

    /** Listens to something other than the computer's own microphone. */
    public static void use(Microphone microphone) {
        PlayerVoice.microphone = microphone;
    }

    @Override
    public void onInitializeClient() {
        if (MODEL == null) {
            return;
        }
        ExecutorService executor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("voxelflow-hearing").daemon().factory());
        KeyMapping key = KeyMappingHelper.registerKeyMapping(
                new KeyMapping(KEY, InputConstants.KEY_V, KeyMapping.Category.MULTIPLAYER));
        KeyMapping wish = KeyMappingHelper.registerKeyMapping(
                new KeyMapping(WISH_KEY, InputConstants.KEY_B, KeyMapping.Category.MULTIPLAYER));
        executor.execute(() -> {
            try {
                hearing = new Hearing(Path.of(MODEL));
                // The first time takes longer, which should not hold up the player.
                short[] noise = new short[Microphone.RATE * 2];
                for (int i = 0; i < noise.length; i++) {
                    noise[i] = (short) (2000 * Math.sin(i * 0.05));
                }
                hearing.understand(noise);
                LOGGER.info("Villagers can hear you");
            } catch (Exception | LinkageError e) {
                LOGGER.error("Could not load the speech recognition model", e);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            held = (key.isDown() || wish.isDown()) && mc.player != null;
            if (held && !busy) {
                busy = true;
                String command = wish.isDown() ? "create " : "talk ";
                Listener l = listener;
                Heard heard = l == null ? (text, samples, millis) -> { } : l.speaking();
                executor.execute(() -> {
                    try {
                        hear(mc, heard, command);
                    } catch (IOException e) {
                        LOGGER.warn("Could not listen", e);
                        show(mc, "No microphone found");
                    } catch (RuntimeException e) {
                        LOGGER.error("Could not understand the player", e);
                        show(mc, "Something went wrong while listening");
                    } finally {
                        waitForRelease();
                        busy = false;
                    }
                });
            }
        });
    }

    private void hear(Minecraft mc, Heard heard, String command) throws IOException {
        if (hearing == null) {
            show(mc, "Villagers cannot hear you: the speech recognition model did not load");
            return;
        }
        Microphone source = microphone;
        source.start();
        short[] samples;
        try {
            show(mc, "Listening…");
            long end = System.nanoTime() + Microphone.MAX_SECONDS * 1_000_000_000L;
            while (held && System.nanoTime() < end) {
                pause(UPDATE_MILLIS);
                String soFar = ProperNames.restore(hearing.understand(source.soFar()));
                if (!soFar.isEmpty()) {
                    show(mc, soFar + "…");
                }
            }
            pause(TAIL_MILLIS);
        } finally {
            samples = source.stop();
        }
        long start = System.nanoTime();
        String text = ProperNames.restore(hearing.understand(samples));
        double millis = (System.nanoTime() - start) / 1e6;
        heard.said(text, samples, millis);
        if (text.isEmpty()) {
            show(mc, Hearing.loudest(samples) == 0 ? "The microphone is silent. Is the game allowed to use it?" : "No words recognised");
            return;
        }
        String said = text.length() > DialogueService.MAX_MESSAGE ? text.substring(0, DialogueService.MAX_MESSAGE) : text;
        LOGGER.info("Heard \"{}\" in {} ms", said, Math.round(millis));
        show(mc, "“" + said + "”");
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.connection.sendCommand(command + said);
            }
        });
    }

    private void waitForRelease() {
        while (held) {
            pause(50);
        }
    }

    private static void show(Minecraft mc, String text) {
        mc.execute(() -> mc.gui.hud.setOverlayMessage(Component.literal(text), false));
    }

    private static void pause(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
