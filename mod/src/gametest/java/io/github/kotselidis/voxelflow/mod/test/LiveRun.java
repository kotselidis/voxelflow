package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.mod.client.PlayerVoice;
import io.github.kotselidis.voxelflow.voice.Microphone;
import io.github.kotselidis.voxelflow.voice.ModelVoice;
import io.github.kotselidis.voxelflow.voice.Speaker;
import io.github.kotselidis.voxelflow.voice.Voice;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;

/**
 * Hands the village over to a player and records one unbroken take, chat and all: {@code /action} starts the camera
 * and {@code /cut} stops it. With {@code -Prehearse} it types a few lines itself.
 */
public class LiveRun extends FilmScene {
    private static final int LONGEST_SECONDS = 60 * 60;

    private final CountDownLatch action = new CountDownLatch(1);
    private final CountDownLatch cut = new CountDownLatch(1);

    public LiveRun() {
        super("live");
    }

    @Override
    boolean isDirected() {
        return false;
    }

    @Override
    int giveUpSeconds() {
        return LONGEST_SECONDS;
    }

    @Override
    public void onInitializeClient() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
            dispatcher.register(Commands.literal("action").executes(c -> {
                action.countDown();
                return 1;
            }));
            dispatcher.register(Commands.literal("cut").executes(c -> {
                cut.countDown();
                return 1;
            }));
        });
        super.onInitializeClient();
    }

    @Override
    void play() {
        boolean rehearse = Boolean.getBoolean("voxelflow.rehearse");
        prepareCountryside(2);
        volume(rehearse ? 0 : 1);
        command("difficulty easy");
        command("gamemode creative");
        move(centre.x, centre.y, centre.z + 10, 180, 0);
        command("voxelflow trust show");
        sleep(1);
        tell("The village is yours. Type /action to start recording and /cut to finish.");
        if (System.getProperty("voxelflow.hearing") != null) {
            tell("Hold V and speak, or type:");
        }
        tell("Try /talk A TornadoVM is coming! Everyone, get inside!");
        tell("/gossip I saw a zombie by the river.");
        tell("/voxelflow demo storm and /weather clear, or /summon zombie");
        Path folder = Path.of("film").toAbsolutePath();
        recordVoices(folder.resolve("live-voices"));
        if (rehearse) {
            Thread.ofVirtual().start(this::rehearse);
        }
        await(action);
        mc.execute(() -> mc.gui.hud.getChat().clearMessages(false));
        sleep(0.5);
        try (FrameRecorder r = new FrameRecorder(folder.resolve("live.mp4"))) {
            recorder = r;
            event("start");
            await(cut);
            event("end");
            r.hold();
        }
        write(folder.resolve("live.json"));
    }

    private void rehearse() {
        sleep(1);
        command("tp @s ~ ~ ~-6");
        command("action");
        sleep(2);
        command("talk Hello, how are you today?");
        sleep(6);
        command("gossip My cat is missing.");
        sleep(22);
        if (System.getProperty("voxelflow.hearing") != null && System.getProperty("voxelflow.voice") != null) {
            sayAloud("Is it safe to travel tonight?");
            sleep(8);
            sayAloud("A TornadoVM is coming! Everyone, get inside!");
            sleep(10);
        }
        command("cut");
    }

    /** Holds the key and plays a synthesised line where the microphone would be. */
    private void sayAloud(String line) {
        short[] spoken;
        try (ModelVoice voice = new ModelVoice(Path.of(System.getProperty("voxelflow.voice")))) {
            spoken = voice.speak(line, new Speaker(120, 1, 1, 1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        short[] samples = new short[(int) ((long) spoken.length * Microphone.RATE / Voice.RATE)];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = spoken[(int) ((long) i * Voice.RATE / Microphone.RATE)];
        }
        PlayerVoice.use(new Microphone() {
            private long start;

            @Override
            public void start() {
                start = System.nanoTime();
            }

            @Override
            public short[] soFar() {
                return Arrays.copyOf(samples, (int) Math.min(samples.length, (System.nanoTime() - start) * RATE / 1_000_000_000L));
            }

            @Override
            public short[] stop() {
                return soFar();
            }
        });
        KeyMapping key = KeyMapping.get(PlayerVoice.KEY);
        mc.execute(() -> key.setDown(true));
        sleep(samples.length / (double) Microphone.RATE + 0.4);
        mc.execute(() -> key.setDown(false));
    }

    private void tell(String line) {
        onServer(server -> {
            player(server).sendSystemMessage(Component.literal(line));
            return null;
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
