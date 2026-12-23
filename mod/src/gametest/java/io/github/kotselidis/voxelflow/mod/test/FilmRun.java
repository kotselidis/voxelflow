package io.github.kotselidis.voxelflow.mod.test;

import net.minecraft.world.entity.npc.villager.Villager;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** One warning empties the village. */
public class FilmRun extends FilmScene {
    private static final String WARNING = "A storm is coming! Everyone, get inside!";

    public FilmRun() {
        super("film");
    }

    @Override
    void play() {
        prepare();
        Villager hero = place(nearest(v -> true));
        // Waits for the model to load.
        LOGGER.info("Before filming: {}", ask(hero, "Hello"));
        sleep(5);

        Path folder = Path.of("film").toAbsolutePath();
        Path clean = folder.resolve("storm.mp4");
        double said;
        double answered;
        try (FrameRecorder recorder = new FrameRecorder(clean)) {
            cut(view(-32, 17, 31, 0, 2, 0), view(4, 13, 25, 0, 1, 0), 7);
            sleep(7);

            clearView(hero);
            View close = view(1.2, 1.9, 5, 0, 1.75, 1);
            cut(view(2.5, 2.6, 10, 0, 1.6, 1), close, 5);
            sleep(1.5);
            command("voxelflow demo storm");
            sleep(3.5);
            said = recorder.seconds();
            CompletableFuture<String> reply = say(hero, WARNING);
            cut(close, view(0.8, 1.9, 4.4, 0, 1.8, 1), 6);
            LOGGER.info("Reply: {}", reply.join());
            answered = recorder.seconds();
            sleep(1.8);
            release();

            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(0, 14, 24, 0, 0, -2), 4.5);
            sleep(4.2);
            cut(view(20, 1.6, -10, 14, 1.4, -18), view(18.5, 1.7, -11, 14, 1.4, -18), 4.5);
            sleep(4.5);
            cut(view(0, 4, 9, 0, 1, -6), view(-6, 17, 36, 0, 0, -2), 10);
            sleep(11);
        }
        addCaptions(clean, folder.resolve("storm-captioned.mp4"), List.of(
                new Caption("“" + WARNING + "”", false, said - 0.8, Math.max(answered, said + 2.2))));
        logOutside();
    }
}
