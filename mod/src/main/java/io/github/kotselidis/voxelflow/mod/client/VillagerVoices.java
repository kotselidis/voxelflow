package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.mod.Speech;
import io.github.kotselidis.voxelflow.mod.Settings;
import io.github.kotselidis.voxelflow.voice.LipMotion;
import io.github.kotselidis.voxelflow.voice.ModelVoice;
import io.github.kotselidis.voxelflow.voice.Speaker;
import io.github.kotselidis.voxelflow.voice.SpeechSynthesiser;
import io.github.kotselidis.voxelflow.voice.Voice;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Speaks villagers' lines and plays them from where the villager stands. The voices come from the speech model in
 * the folder that voxelflow.voice names or, without one, from a simple synthesiser on the GPU.
 */
public final class VillagerVoices implements ClientModInitializer {
    /** Told about every line on the render thread, just as it starts to play. */
    public interface Listener {
        void spoken(LivingEntity speaker, String text, short[] samples, double millis);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final int MOST_AT_ONCE = 10;
    private static final String MODEL = Settings.get("voice");
    private static volatile Listener listener;

    private final List<VoiceSound> playing = new ArrayList<>();
    // Only touched by the voice thread.
    private Voice voice;
    private volatile boolean failed;

    public static void listen(Listener listener) {
        VillagerVoices.listener = listener;
    }

    @Override
    public void onInitializeClient() {
        failed = MODEL == null && !GpuRuntime.isAvailable();
        ExecutorService executor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("voxelflow-voice").daemon().factory());
        ClientPlayNetworking.registerGlobalReceiver(Speech.TYPE, (speech, context) -> {
            Minecraft mc = context.client();
            if (mc.level == null || !(mc.level.getEntity(speech.speaker()) instanceof LivingEntity speaker)) {
                return;
            }
            if (failed) {
                // Nobody hears it, but the lips move all the same.
                Lips.speak(speaker, LipMotion.of(speech.text()));
                return;
            }
            Speaker voice = Speaker.of(speaker.getUUID(), speaker.isBaby());
            executor.execute(() -> speak(mc, speaker, speech.text(), voice));
        });
        // Getting ready should not hold up the first line.
        executor.execute(() -> synthesise("Hello there, traveler. Is a storm coming?", new Speaker(120, 1, 1, 1)));
    }

    private void speak(Minecraft mc, LivingEntity speaker, String text, Speaker voice) {
        long start = System.nanoTime();
        short[] samples = synthesise(text, voice);
        double millis = (System.nanoTime() - start) / 1e6;
        if (samples == null || samples.length == 0) {
            mc.execute(() -> Lips.speak(speaker, LipMotion.of(text)));
            return;
        }
        LipMotion lips = LipMotion.of(samples, Voice.RATE);
        mc.execute(() -> {
            playing.removeIf(sound -> !mc.getSoundManager().isActive(sound));
            if (speaker.isRemoved()) {
                return;
            }
            Lips.speak(speaker, lips);
            if (playing.size() >= MOST_AT_ONCE) {
                return;
            }
            VoiceSound sound = new VoiceSound(speaker, samples);
            playing.add(sound);
            mc.getSoundManager().play(sound);
            Listener l = listener;
            if (l != null) {
                l.spoken(speaker, text, samples, millis);
            }
        });
    }

    private static Voice open() {
        if (MODEL != null) {
            try {
                return new ModelVoice(Path.of(MODEL));
            } catch (Exception | LinkageError e) {
                if (!GpuRuntime.isAvailable()) {
                    throw new IllegalStateException("Could not load the speech model", e);
                }
                LOGGER.warn("Could not load the speech model; using the simple voices", e);
            }
        }
        return new SpeechSynthesiser();
    }

    private short[] synthesise(String text, Speaker speaker) {
        if (failed) {
            return null;
        }
        try {
            if (voice == null) {
                voice = open();
            }
            return voice.speak(text, speaker);
        } catch (Throwable e) {
            failed = true;
            LOGGER.error("Villagers have lost their voices", e);
            return null;
        }
    }
}
