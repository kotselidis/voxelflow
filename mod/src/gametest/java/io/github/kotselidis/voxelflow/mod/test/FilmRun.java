package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleFunction;

/** Films the storm scene with a moving camera and nothing else on screen. Needs ffmpeg. */
public class FilmRun extends ClientScene {
    private static final String WARNING = "A storm is coming! Everyone, get inside!";

    private record View(Vec3 from, Vec3 at) {
        View towards(View other, double share) {
            return new View(from.lerp(other.from, share), at.lerp(other.at, share));
        }
    }

    /** A camera move; {@code path} takes 0 to 1. */
    private record Shot(DoubleFunction<View> path, int ticks) {
    }

    private Marker camera;
    private volatile Shot shot;
    // Only touched by the render thread.
    private Shot running;
    private int age;
    private Vec3 centre;

    public FilmRun() {
        super("film");
    }

    @Override
    void play() {
        openWorld(Difficulty.PEACEFUL, 16);
        centre = Vec3.atBottomCenterOf(mc.player.blockPosition());
        command("gamerule spawn_mobs false");
        command("gamerule advance_time false");
        command("time set 9000");
        command("voxelflow demo");
        sleep(3);
        ClientTickEvents.END_CLIENT_TICK.register(client -> moveCamera());

        Vec3 spot = centre.add(0, 0, 1);
        Villager hero = onServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SPECTATOR);
            Villager v = villagers(server).stream()
                    .min(Comparator.comparingDouble(o -> o.distanceToSqr(spot))).orElseThrow();
            v.snapTo(spot.x, spot.y, spot.z, 0, 0);
            v.setYBodyRot(0);
            v.setYHeadRot(0);
            // Waits for its cue.
            v.setNoAi(true);
            return v;
        });
        move(spot.x, spot.y, spot.z + 3.5, 180, 0);
        View wide = view(-32, 17, 31, 0, 2, 0);
        cut(wide, wide, 20);
        mc.execute(() -> {
            if (!mc.gui.hud.isHidden()) {
                mc.gui.hud.toggle();
            }
            mc.options.fov().set(55);
        });
        // Waits for the model to load.
        LOGGER.info("Before filming: {}", ask(hero, "Hello"));
        sleep(5);

        Path folder = Path.of("film").toAbsolutePath();
        Path clean = folder.resolve("storm.mp4");
        double said;
        double answered;
        try (FrameRecorder recorder = new FrameRecorder(clean)) {
            cut(wide, view(4, 13, 25, 0, 1, 0), 7);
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
        caption(clean, folder.resolve("storm-captioned.mp4"), said, answered);
        List<Vec3> outside = onServer(server -> villagers(server).stream()
                .filter(v -> v.level().canSeeSky(v.blockPosition())).map(v -> v.position().subtract(centre)).toList());
        LOGGER.info("Villagers still outside: {}", outside);
    }

    /** Shows what the player said, as the film has no other sign of it. */
    private static void caption(Path in, Path out, double from, double to) {
        try {
            Path text = Files.writeString(in.resolveSibling("caption.txt"), "“" + WARNING + "”");
            String filter = String.format(Locale.ROOT, "drawtext=textfile=%s:fontcolor=white:fontsize=h/18:"
                            + "borderw=3:bordercolor=black@0.7:x=(w-text_w)/2:y=h*0.84:enable='between(t,%.2f,%.2f)'",
                    text.getFileName(), from - 0.8, Math.max(to, from + 2.2));
            Process ffmpeg = new ProcessBuilder(List.of("ffmpeg", "-y", "-loglevel", "error", "-i", in.toString(),
                    "-vf", filter, "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                    out.toString())).directory(in.getParent().toFile()).inheritIO().start();
            if (ffmpeg.waitFor() != 0) {
                throw new IOException("ffmpeg failed");
            }
            Files.delete(text);
            LOGGER.info("Captioned {}", out);
        } catch (IOException | InterruptedException e) {
            LOGGER.error("Could not add the caption", e);
        }
    }

    /** Clears the space between the camera and the villager it is about to show, and keeps it clear until {@link #release}. */
    private void clearView(Villager hero) {
        onServer(server -> {
            AABB space = new AABB(centre.x - 4, centre.y - 1, centre.z - 1, centre.x + 6, centre.y + 3, centre.z + 14);
            int moved = 0;
            for (Villager v : villagers(server)) {
                if (v != hero && space.contains(v.position())) {
                    v.getNavigation().stop();
                    v.snapTo(centre.x + 15 + moved % 4, centre.y, centre.z + 4 + moved / 4);
                    moved++;
                }
                if (v.getZ() > centre.z - 3) {
                    v.setNoAi(true);
                }
            }
            return moved;
        });
    }

    private void release() {
        onServer(server -> {
            for (Villager v : villagers(server)) {
                if (v.isNoAi()) {
                    // Nudges add up while a villager cannot move, and would throw it across the square.
                    v.setDeltaMovement(Vec3.ZERO);
                    v.setNoAi(false);
                }
            }
            return null;
        });
    }

    private List<Villager> villagers(MinecraftServer server) {
        return server.overworld().getEntitiesOfClass(Villager.class, AABB.ofSize(centre, 120, 120, 120));
    }

    private String ask(Villager villager, String line) {
        return say(villager, line).join();
    }

    private CompletableFuture<String> say(Villager villager, String line) {
        return this.<CompletableFuture<String>>onServer(
                server -> VoxelFlowMod.dialogue().talk(player(server), villager, line));
    }

    /** Coordinates are relative to the middle of the village. */
    private View view(double x, double y, double z, double atX, double atY, double atZ) {
        return new View(centre.add(x, y, z), centre.add(atX, atY, atZ));
    }

    /** Jumps to {@code from}, then glides to {@code to}. */
    private void cut(View from, View to, double seconds) {
        shot = new Shot(t -> from.towards(to, t * t * (3 - 2 * t)), (int) (seconds * 20));
    }

    /** Moves once per tick; the game itself smooths the steps in between. */
    private void moveCamera() {
        Shot next = shot;
        if (next == null || mc.level == null) {
            return;
        }
        if (camera == null) {
            camera = new Marker(EntityTypes.MARKER, mc.level);
        }
        boolean cut = next != running;
        if (cut) {
            running = next;
            age = 0;
        }
        View view = next.path.apply(Math.min(1, age++ / (double) next.ticks));
        Vec3 d = view.at.subtract(view.from);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        if (!cut) {
            // The short way round.
            yaw = camera.getYRot() + Mth.wrapDegrees(yaw - camera.getYRot());
            camera.setOldPosAndRot();
        }
        camera.setPos(view.from);
        camera.setYRot(yaw);
        camera.setXRot(pitch);
        if (cut) {
            camera.setOldPosAndRot();
        }
        Entity current = mc.getCameraEntity();
        if (current != camera) {
            mc.setCameraEntity(camera);
        }
    }
}
