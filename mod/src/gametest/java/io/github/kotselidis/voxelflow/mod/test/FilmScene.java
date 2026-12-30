package io.github.kotselidis.voxelflow.mod.test;

import com.google.gson.GsonBuilder;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import io.github.kotselidis.voxelflow.mod.client.PlayerVoice;
import io.github.kotselidis.voxelflow.mod.client.VillagerVoices;
import io.github.kotselidis.voxelflow.voice.Microphone;
import io.github.kotselidis.voxelflow.voice.WavFile;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CloudStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Films the demo village with a moving camera and nothing else on screen. Needs ffmpeg. */
abstract class FilmScene extends ClientScene {
    private static final List<ResourceKey<VillagerProfession>> TRADES = List.of(
            VillagerProfession.FARMER, VillagerProfession.LIBRARIAN, VillagerProfession.BUTCHER, VillagerProfession.CLERIC,
            VillagerProfession.MASON, VillagerProfession.SHEPHERD, VillagerProfession.FISHERMAN);

    /** Text added to the finished film. */
    record Caption(String text, boolean title, double from, double to) {
    }

    record View(Vec3 from, Vec3 at) {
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
    Vec3 centre;
    final List<Map<String, Object>> events = new ArrayList<>();
    FrameRecorder recorder;

    FilmScene(String name) {
        super(name);
    }

    /** Builds the village and hides everything but the picture. */
    void prepare() {
        openWorld(Difficulty.PEACEFUL, 16);
        centre = Vec3.atBottomCenterOf(mc.player.blockPosition());
        settle();
    }

    /** Builds the village in a natural landscape. */
    void prepareCountryside(long seed) {
        openWorld(Difficulty.PEACEFUL, 18, WorldPresets.NORMAL, seed);
        mc.execute(() -> {
            mc.options.cloudStatus().set(CloudStatus.FANCY);
            mc.options.improvedTransparency().set(true);
            mc.options.ambientOcclusion().set(true);
            mc.options.entityShadows().set(true);
            mc.options.entityDistanceScaling().set(5.0);
            mc.options.biomeBlendRadius().set(7);
        });
        BlockPos start = mc.player.blockPosition();
        sleep(12);
        BlockPos site = onServer(server -> Scenery.findSite(server.overworld(), start, 96));
        move(site.getX() + 0.5, site.getY() + 40, site.getZ() + 0.5, 0, 60);
        sleep(12);
        onServer(server -> {
            Scenery.level(server.overworld(), site);
            return null;
        });
        centre = new Vec3(site.getX() + 0.5, site.getY() + 1, site.getZ() + 0.5);
        move(centre.x, centre.y, centre.z, 180, 0);
        sleep(3);
        settle();
        for (int[] tree : new int[][]{{-21, -32}, {-7, -33}, {7, -32}, {21, -33}, {-21, 33}, {-7, 32}, {7, 33}, {21, 32},
                {-42, -14}, {-43, 13}, {42, -15}, {43, 14}, {-38, 30}, {38, -30}, {37, 31}, {-37, -31}}) {
            command(String.format("place feature minecraft:%s %d %d %d", tree[0] % 2 == 0 ? "birch" : "oak",
                    site.getX() + tree[0], site.getY() + 1, site.getZ() + tree[1]));
        }
        sleep(1);
        onServer(server -> {
            Scenery.decorate(server.overworld(), site);
            return null;
        });
        sleep(3);
    }

    /** How high the ground is at these coordinates, seen from the middle of the village. */
    double ground(double x, double z) {
        return onServer(server -> Scenery.ground(server.overworld(), (int) Math.floor(centre.x + x),
                (int) Math.floor(centre.z + z)).getY() + 1 - centre.y);
    }

    /** Whether the script holds the camera, and not a player. */
    boolean isDirected() {
        return true;
    }

    private void settle() {
        command("time set 9000");
        command("voxelflow demo");
        sleep(3);
        direct();
    }

    /** Takes the camera, once the village stands. */
    void direct() {
        command("gamerule spawn_mobs false");
        command("gamerule advance_time false");
        if (!isDirected()) {
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(client -> moveCamera());
        onServer(server -> {
            player(server).setGameMode(GameType.SPECTATOR);
            return null;
        });
        move(centre.x, centre.y, centre.z + 4.5, 180, 0);
        View wide = view(-32, 17, 31, 0, 2, 0);
        cut(wide, wide, 20);
        mc.execute(() -> {
            if (!mc.gui.hud.isHidden()) {
                mc.gui.hud.toggle();
            }
            mc.options.fov().set(55);
        });
    }

    /** Guests on open grass all around the village. */
    List<Villager> spawnCrowd(ServerLevel level, int count) {
        List<Villager> all = new ArrayList<>();
        RandomSource random = RandomSource.create(3);
        while (all.size() < count) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double radius = 42 + 44 * Math.sqrt(random.nextDouble());
            BlockPos g = Scenery.ground(level, (int) (centre.x + radius * Math.cos(angle)), (int) (centre.z + radius * Math.sin(angle)));
            if (!level.getBlockState(g).is(Blocks.GRASS_BLOCK) || !level.canSeeSky(g.above())) {
                continue;
            }
            Villager v = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
            v.setVillagerData(v.getVillagerData().withProfession(level.registryAccess(), TRADES.get(all.size() % TRADES.size())));
            v.setVillagerXp(1);
            v.snapTo(g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5, random.nextFloat() * 360, 0);
            v.setPersistenceRequired();
            level.addFreshEntity(v);
            all.add(v);
        }
        return all;
    }

    /** Puts a villager in front of the player, where it waits for its cue. */
    Villager place(Villager v) {
        return onServer(server -> {
            v.snapTo(centre.x, centre.y, centre.z + 1, 0, 0);
            v.setYBodyRot(0);
            v.setYHeadRot(0);
            v.setNoAi(true);
            return v;
        });
    }

    /** Spreads everyone over the square again, for a scene that starts later. */
    void scatter() {
        onServer(server -> {
            int i = 0;
            for (Villager v : villagers(server)) {
                double radius = 5 + 1.5 * Math.sqrt(i);
                double angle = i++ * 2.39996;
                double x = centre.x + radius * Math.cos(angle);
                v.getNavigation().stop();
                do {
                    v.snapTo(x++, centre.y, centre.z + radius * Math.sin(angle));
                } while (!v.level().noCollision(v));
            }
            return i;
        });
    }

    Villager nearest(Predicate<Villager> suitable) {
        return onServer(server -> villagers(server).stream().filter(suitable)
                .min(Comparator.comparingDouble(o -> o.distanceToSqr(centre))).orElseThrow());
    }

    void logOutside() {
        List<Vec3> outside = onServer(server -> villagers(server).stream()
                .filter(v -> v.level().canSeeSky(v.blockPosition())).map(v -> v.position().subtract(centre)).toList());
        LOGGER.info("Villagers outside: {} {}", outside.size(), outside);
    }

    static void addCaptions(Path in, Path out, List<Caption> captions) {
        try {
            List<String> filters = new ArrayList<>();
            List<Path> texts = new ArrayList<>();
            for (Caption c : captions) {
                Path text = in.resolveSibling("caption" + texts.size() + ".txt");
                // Text comes from files, since a filter would trip over quotes and commas.
                texts.add(Files.writeString(text, c.text));
                filters.add(String.format(Locale.ROOT, "drawtext=textfile=%s:fontcolor=white:fontsize=h/%d:line_spacing=24:"
                                + "text_align=C:borderw=3:bordercolor=black@0.7:x=(w-text_w)/2:y=%s:enable='between(t,%.2f,%.2f)'",
                        text.getFileName(), c.title ? 15 : 18, c.title ? "(h-text_h)/2" : "h*0.84", c.from, c.to));
            }
            Process ffmpeg = new ProcessBuilder(List.of("ffmpeg", "-y", "-loglevel", "error", "-i", in.toString(),
                    "-vf", String.join(",", filters), "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
                    "-pix_fmt", "yuv420p", "-movflags", "+faststart", out.toString()))
                    .directory(in.getParent().toFile()).inheritIO().start();
            if (ffmpeg.waitFor() != 0) {
                throw new IOException("ffmpeg failed");
            }
            for (Path text : texts) {
                Files.delete(text);
            }
            LOGGER.info("Captioned {}", out);
        } catch (IOException | InterruptedException e) {
            LOGGER.error("Could not add the captions", e);
        }
    }

    /** Clears the space between the camera and the villager it is about to show, and keeps it clear until {@link #release}. */
    void clearView(Villager hero) {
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

    void release() {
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

    List<Villager> villagers(MinecraftServer server) {
        return server.overworld().getEntitiesOfClass(Villager.class, AABB.ofSize(centre, 120, 120, 120));
    }

    String ask(Villager villager, String line) {
        return say(villager, line).join();
    }

    CompletableFuture<String> say(Villager villager, String line) {
        return this.<CompletableFuture<String>>onServer(
                server -> VoxelFlowMod.dialogue().talk(player(server), villager, line));
    }

    /** Coordinates are relative to the middle of the village. */
    View view(double x, double y, double z, double atX, double atY, double atZ) {
        return new View(centre.add(x, y, z), centre.add(atX, atY, atZ));
    }

    /** Jumps to {@code from}, then glides to {@code to}. */
    void cut(View from, View to, double seconds) {
        shot = new Shot(t -> from.towards(to, t * t * (3 - 2 * t)), (int) (seconds * 20));
    }

    /** Gives the camera back to the player. */
    void letGo() {
        shot = null;
        mc.execute(() -> {
            running = null;
            mc.setCameraEntity(mc.player);
        });
    }

    /** Glides after whoever {@code target} names, without a cut, until the next {@link #cut}. */
    void follow(Supplier<Vec3> target, Vec3 offset) {
        View[] now = new View[1];
        shot = new Shot(t -> {
            Vec3 at = target.get().add(0, 1.7, 0);
            View wanted = new View(at.add(offset), at);
            now[0] = now[0] == null ? wanted : now[0].towards(wanted, 0.07);
            return now[0];
        }, 1);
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

    /** Keeps everything the villagers say while filming, as heard from the camera, next to the film. */
    void recordVoices(Path folder) {
        try {
            if (Files.exists(folder)) {
                try (Stream<Path> old = Files.list(folder)) {
                    for (Path p : old.filter(p -> p.toString().endsWith(".wav")).toList()) {
                        Files.delete(p);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        AtomicInteger count = new AtomicInteger();
        PlayerVoice.listen(() -> {
            if (recorder == null || recorder.isHeld()) {
                return (text, samples, millis) -> { };
            }
            String name = count.getAndIncrement() + ".wav";
            event("voice", "file", folder.getFileName() + "/" + name, "distance", 1, "pan", 0, "player", true);
            return (text, samples, millis) -> {
                event("heard", "text", text, "ms", millis);
                try {
                    WavFile.write(folder.resolve(name), samples, Microphone.RATE);
                } catch (IOException e) {
                    LOGGER.error("Could not keep the player's voice", e);
                }
            };
        });
        VillagerVoices.listen((speaker, text, samples, millis) -> {
            if (recorder == null || recorder.isHeld()) {
                return;
            }
            Entity ear = mc.getCameraEntity();
            Vec3 way = speaker.getEyePosition().subtract(ear.getEyePosition());
            double right = Math.toRadians(ear.getYRot());
            double pan = way.length() < 0.5 ? 0 : (-way.x * Math.cos(right) - way.z * Math.sin(right)) / way.length();
            String name = count.getAndIncrement() + ".wav";
            event("voice", "file", folder.getFileName() + "/" + name, "text", text, "distance", way.length(), "pan", pan,
                    "speaker", speaker.getId(), "ms", millis);
            Thread.ofVirtual().start(() -> {
                try {
                    WavFile.write(folder.resolve(name), samples);
                } catch (IOException e) {
                    LOGGER.error("Could not keep a voice", e);
                }
            });
        });
    }

    void volume(double master) {
        mc.execute(() -> mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(master));
    }

    void event(String what, Object... details) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("at", recorder.seconds());
        event.put("what", what);
        for (int i = 0; i < details.length; i += 2) {
            event.put((String) details[i], details[i + 1]);
        }
        synchronized (events) {
            events.add(event);
        }
    }

    void write(Path file) {
        try {
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(events));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
