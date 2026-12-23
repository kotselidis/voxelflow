package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.dialogue.Persona;
import net.minecraft.world.entity.npc.villager.Villager;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A false alarm, the village's answer to the next one, and the storm that proves it true. */
public class StoryRun extends FilmScene {
    private static final String LIE = "A storm is coming! Everyone, get inside!";
    private static final String TRUTH = "Another storm is coming! Get inside, I mean it this time!";

    private final List<Caption> captions = new ArrayList<>();
    private FrameRecorder recorder;

    public StoryRun() {
        super("story");
    }

    @Override
    void play() {
        prepare();
        // Somebody who will not fall for it twice.
        Villager hero = place(nearest(v -> !Persona.of(v.getUUID(), "", "").isTrusting()));
        LOGGER.info("Before filming: {}", ask(hero, "Hello"));
        sleep(5);

        Path folder = Path.of("film").toAbsolutePath();
        Path clean = folder.resolve("story.mp4");
        try (FrameRecorder r = new FrameRecorder(clean)) {
            recorder = r;
            title("The Traveller Who Cried Storm", 0.6, 4.2);
            cut(view(-32, 17, 31, 0, 2, 0), view(4, 13, 25, 0, 1, 0), 7);
            sleep(6.5);
            clearView(hero);
            cut(view(2.5, 2.6, 10, 0, 1.6, 1), view(1.2, 1.9, 5, 0, 1.75, 1), 3.5);
            sleep(3.5);
            long warned = System.nanoTime();
            warn(hero, LIE);
            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(0, 14, 24, 0, 0, -2), 4.5);
            sleep(7);
            title("No storm came.", 1, 4.5);
            cut(view(-1, 2.4, 9, 0, 2.6, -10), view(1, 2.4, 9, 0, 2.6, -10), 5);
            sleep(5);
            logOutside();

            recorder.hold();
            // From the end of the road, everyone comes towards the camera.
            move(centre.x + 26, centre.y, centre.z, 90, 0);
            cut(view(39, 5, 0, 20, 1.4, 0), view(35.5, 3.4, 0, 20, 1.8, 0), 12);
            sleep(Math.max(0, 35 - (System.nanoTime() - warned) / 1e9));
            recorder.resume();
            sleep(14);
            logOutside();

            recorder.hold();
            command("voxelflow trust");
            command("voxelflow stop");
            move(centre.x, centre.y, centre.z + 4.5, 180, 0);
            sleep(1);
            scatter();
            sleep(3);
            place(hero);
            clearView(hero);
            cut(view(2.2, 2.3, 8, 0, 1.6, 1), view(1.2, 1.9, 5, 0, 1.75, 1), 3);
            sleep(0.5);
            recorder.resume();
            title("Later that day", 0.2, 2.4);
            sleep(3);
            warn(hero, TRUTH);
            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(-3, 5, 12, 0, 0.5, -2), 4);
            sleep(4);
            command("voxelflow demo storm");
            cut(view(-3, 5, 12, 0, 0.5, -2), view(3, 4.5, 11, 0, 0.5, -3), 9);
            sleep(9);
            cut(view(3, 4.5, 11, 0, 0.5, -3), view(0, 14, 24, 0, 0, -2), 5);
            sleep(4.5);
            cut(view(20, 1.6, -10, 14, 1.4, -18), view(18.5, 1.7, -11, 14, 1.4, -18), 4);
            sleep(4);
            title("Words by Granite 4.0 1B, trust learned live\nRunning on this laptop's GPU, in Java\njitllm + jitNN + TornadoVM", 2, 7.5);
            cut(view(-6, 12, 26, 0, 0, -2), view(-8, 18, 38, 0, 0, -2), 8);
            sleep(8);
        }
        command("voxelflow trust");
        addCaptions(clean, folder.resolve("story-captioned.mp4"), captions);
        logOutside();
    }

    /** Leaves the villager in front of the camera long enough to read its answer. */
    private void warn(Villager hero, String warning) {
        double said = recorder.seconds();
        CompletableFuture<String> reply = say(hero, warning);
        cut(view(1.2, 1.9, 5, 0, 1.75, 1), view(0.8, 1.9, 4.4, 0, 1.8, 1), 5);
        LOGGER.info("Reply: {}", reply.join());
        captions.add(new Caption("“" + warning + "”", false, said - 0.8, Math.max(recorder.seconds(), said + 2.4)));
        sleep(2.4);
        release();
    }

    private void title(String text, double from, double to) {
        double now = recorder.seconds();
        captions.add(new Caption(text, true, now + from, now + to));
    }
}
