package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.Steering;
import io.github.kotselidis.voxelflow.hands.Gestures;
import io.github.kotselidis.voxelflow.hands.Hand;
import io.github.kotselidis.voxelflow.hands.HandWatch;
import io.github.kotselidis.voxelflow.hands.Poses;
import io.github.kotselidis.voxelflow.mod.Escape;
import io.github.kotselidis.voxelflow.mod.Foresight;
import io.github.kotselidis.voxelflow.mod.Mood;
import io.github.kotselidis.voxelflow.mod.Speech;
import io.github.kotselidis.voxelflow.mod.Volcano;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import io.github.kotselidis.voxelflow.mod.client.HandControl;
import io.github.kotselidis.voxelflow.mod.client.Looks;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A village on a hillside, a crowd that comes over the hills along a visible flow field, and a TornadoVM. */
public class HighlandsRun extends FilmScene {
    private static final int CROWD = 1200;
    private static final int MAP = 512;
    /** What to play, for a shorter run. "simple" turns improved transparency off. */
    private static final List<String> PARTS = List.of(System.getProperty("voxelflow.parts", "village,walk,flow,tornado,escape,speeds").split(","));

    /** To cut a flight short. */
    private static final int FLIGHT_SECONDS = Integer.getInteger("voxelflow.flight", 1000);

    private volatile boolean chasing;

    public HighlandsRun() {
        super("highlands");
    }

    @Override
    void play() {
        openWorld(Difficulty.PEACEFUL, 16, ResourceKey.create(Registries.WORLD_PRESET,
                Identifier.fromNamespaceAndPath("voxelflow", "highlands")), Long.getLong("voxelflow.seed", 11));
        mc.execute(() -> {
            mc.options.cloudStatus().set(CloudStatus.FANCY);
            mc.options.improvedTransparency().set(!PARTS.contains("simple"));
            mc.options.entityDistanceScaling().set(3.0);
        });
        build();
        Looks.set(true);
        command("time set 10600");
        sleep(4);

        if (PARTS.contains("walk")) {
            walk();
        }
        if (PARTS.stream().anyMatch(Set.of("village", "flow", "tornado", "escape")::contains)) {
            film();
        }
        if (PARTS.contains("faces")) {
            faces();
        }
        if (PARTS.contains("panic")) {
            panic();
        }
        if (PARTS.contains("clothes")) {
            clothes();
        }
        if (PARTS.contains("packed")) {
            packed();
        }
        if (PARTS.contains("volcano")) {
            volcano();
        }
        if (PARTS.contains("hands")) {
            hands();
        }
        if (PARTS.contains("camera")) {
            camera();
        }
        if (PARTS.contains("speeds")) {
            speeds();
        }
        if (PARTS.contains("fly")) {
            fly();
        }
        if (PARTS.contains("show")) {
            show();
        }
    }

    /** Somebody who goes straight for the nearest villager, but does not turn faster than a hand moves a mouse. */
    private void chase(Minecraft client) {
        if (!chasing || client.level == null || client.player == null) {
            return;
        }
        client.options.keyUp.setDown(true);
        Vec3 at = VoxelFlowMod.escape().place(client.getSingleplayerServer().overworld());
        if (at == null) {
            return;
        }
        client.level.getEntitiesOfClass(Villager.class, new AABB(at.x, -64, at.z, at.x, 320, at.z).inflate(90, 0, 90),
                        v -> Escape.isOutdoors(v) && v.onGround()
                                && Math.hypot(v.getX() - centre.x, v.getZ() - centre.z) < Steering.LIMIT)
                .stream().min(Comparator.comparingDouble(v -> Math.hypot(v.getX() - at.x, v.getZ() - at.z)))
                .ifPresent(v -> {
                    float wanted = (float) Math.toDegrees(Math.atan2(at.x - v.getX(), v.getZ() - at.z));
                    float turn = Mth.wrapDegrees(wanted - client.player.getYRot());
                    client.player.setYRot(client.player.getYRot() + Math.clamp(turn, -6f, 6f));
                });
    }

    private void takeSeat() {
        letGo();
        ClientTickEvents.END_CLIENT_TICK.register(this::chase);
        move(centre.x, centre.y, centre.z, 180, 0);
        command("gamemode creative");
        mc.execute(() -> {
            mc.options.fov().set(70);
            if (mc.gui.hud.isHidden()) {
                mc.gui.hud.toggle();
            }
        });
        sleep(1);
    }

    /** Waits until the player has landed, and tells how it goes. */
    private void fly(String name) {
        chasing = true;
        for (int s = 0; onServer(server -> VoxelFlowMod.escape().isFlying(player(server))); s++) {
            sleep(1);
            if (s == FLIGHT_SECONDS) {
                // As the player would.
                mc.execute(() -> mc.options.keyShift.setDown(true));
                sleep(0.3);
                mc.execute(() -> mc.options.keyShift.setDown(false));
            }
            if (s % 5 == 0) {
                LOGGER.info(this.<String>onServer(server -> {
                    ServerLevel level = server.overworld();
                    Foresight f = VoxelFlowMod.escape().foresight(level);
                    return String.format("Fly: caught %d; miss learned %.1f rule %.1f; walking %d; tick %.1f ms", VoxelFlowMod.escape().caught(level),
                            f == null ? 0 : f.learnedMiss(), f == null ? 0 : f.simpleMiss(), VoxelFlowMod.crowds().walking(level), server.getAverageTickTimeNanos() / 1e6);
                }));
            }
            if (s == 14 || s == 40) {
                screenshot(name);
            }
        }
        chasing = false;
        mc.execute(() -> mc.options.keyUp.setDown(false));
        sleep(2);
        LOGGER.info("Landed: camera with the player {}, at {} from the middle", mc.getCameraEntity() == mc.player, mc.player.position().subtract(centre));
        screenshot("landed");
    }

    private void fly() {
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld(), 300));
        takeSeat();
        for (int i = 0; i < Integer.getInteger("voxelflow.flights", 1); i++) {
            command("voxelflow fly");
            sleep(1);
            fly("fly");
        }
        onServer(server -> {
            guests.forEach(Villager::discard);
            return null;
        });
    }

    /** One villager for every feeling, then a talk, and then a run. */
    private void faces() {
        move(centre.x, centre.y, centre.z + 30, 180, 0);
        command("time set 6000");
        List<Villager> row = onServer(server -> {
            List<Villager> all = new ArrayList<>();
            Mood[] moods = Mood.values();
            villagers(server).forEach(Villager::discard);
            for (int i = 0; i < moods.length; i++) {
                Villager v = new Villager(EntityTypes.VILLAGER, server.overworld());
                v.snapTo(centre.x + (i - 3) * 1.1, centre.y, centre.z + 4, 0, 0);
                v.setYBodyRot(0);
                v.setYHeadRot(0);
                v.setNoAi(true);
                server.overworld().addFreshEntity(v);
                Mood.feel(v, moods[i], 20 * 600);
                all.add(v);
            }
            return all;
        });
        View close = view(0, 1.7, 9.2, 0, 1.35, 4);
        cut(close, close, 1);
        sleep(3);
        screenshot("moods");
        View left = view(-2.2, 1.65, 6.4, -2.2, 1.5, 4);
        cut(left, left, 1);
        sleep(1.5);
        screenshot("moods-left");
        View right = view(2.2, 1.65, 6.4, 2.2, 1.5, 4);
        cut(right, right, 1);
        sleep(1.5);
        screenshot("moods-right");
        onServer(server -> {
            for (Villager v : row) {
                ServerPlayNetworking.send(player(server), new Speech(v.getId(), "Have you heard about the storm? Everybody has to go home now, before it is too late!"));
            }
            return null;
        });
        cut(close, close, 1);
        for (int i = 0; i < 3; i++) {
            sleep(1.1);
            screenshot("talk-" + i);
        }
        onServer(server -> {
            for (int i = 0; i < row.size(); i++) {
                Villager v = row.get(i);
                v.setNoAi(false);
                v.snapTo(centre.x - 6 - i * 1.3, centre.y, centre.z + 3 + i % 3 * 1.2, -90, 0);
                Mood.feel(v, Mood.AFRAID, 400);
            }
            return VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre.x + 12, centre.y, centre.z + 4), 64, row);
        });
        View side = view(-1, 1.8, 10.5, -1, 1, 4);
        cut(side, side, 1);
        for (int i = 0; i < 4; i++) {
            sleep(0.6);
            screenshot("run-" + i);
        }
    }

    /** A TornadoVM comes up behind a crowd on the square, which runs towards the camera. */
    private void panic() {
        command("time set 6000");
        List<Villager> crowd = onServer(server -> {
            List<Villager> all = new ArrayList<>();
            villagers(server).forEach(Villager::discard);
            for (int i = 0; i < 40; i++) {
                Villager v = new Villager(EntityTypes.VILLAGER, server.overworld());
                v.snapTo(centre.x + (i % 10 - 4.5) * 1.2, centre.y, centre.z - 4 + i / 10 * 1.5, 0, 0);
                server.overworld().addFreshEntity(v);
                all.add(v);
            }
            return all;
        });
        View south = view(0, 2.6, 15, 0, 1.6, 0);
        cut(south, south, 1);
        sleep(1);
        onServer(server -> {
long now = server.overworld().getGameTime();
            // It is over the square ten seconds from now.
            Vec3 then = new Whirlwind(0, 0, now, 20 * 60, 7).place(now + 200);
            VoxelFlowMod.escape().start(server.overworld(), new Whirlwind(centre.x - then.x, centre.z - 6 - then.z, now, 20 * 60, 7));
            return null;
        });
        for (int i = 0; i < 40 && onServer(server -> crowd.stream().noneMatch(v -> Mood.of(v) == Mood.AFRAID)); i++) {
            sleep(0.25);
        }
        for (int i = 0; i < 6; i++) {
            sleep(0.4);
            screenshot("panic-" + i);
        }
        command("voxelflow stop");
        sleep(3);
        LOGGER.info("Feelings after it is gone: {}", this.<String>onServer(server -> crowd.stream().filter(Villager::isAlive)
                .collect(Collectors.groupingBy(Mood::of, Collectors.counting())).toString()));
        onServer(server -> {
            crowd.forEach(Villager::discard);
            return null;
        });
    }

    /** All kinds of clothes, something to hold, and a child. */
    private void clothes() {
        move(centre.x, centre.y, centre.z + 30, 180, 0);
        command("time set 6000");
        onServer(server -> {
            villagers(server).forEach(Villager::discard);
            var professions = server.registryAccess().lookupOrThrow(Registries.VILLAGER_PROFESSION);
            var types = server.registryAccess().lookupOrThrow(Registries.VILLAGER_TYPE);
            var worn = List.of(VillagerProfession.WEAPONSMITH, VillagerProfession.LIBRARIAN, VillagerProfession.FARMER, VillagerProfession.CARTOGRAPHER,
                    VillagerProfession.CLERIC, VillagerProfession.ARMORER, VillagerProfession.SHEPHERD, VillagerProfession.NONE);
            var from = List.of(VillagerType.PLAINS, VillagerType.TAIGA, VillagerType.DESERT, VillagerType.SNOW, VillagerType.SWAMP,
                    VillagerType.JUNGLE, VillagerType.SAVANNA, VillagerType.PLAINS);
            for (int i = 0; i < worn.size(); i++) {
                Villager v = new Villager(EntityTypes.VILLAGER, server.overworld());
                v.snapTo(centre.x + (i - 3.5) * 1.1, centre.y, centre.z + 4, 0, 0);
                v.setYBodyRot(0);
                v.setYHeadRot(0);
                v.setNoAi(true);
                v.setVillagerData(v.getVillagerData().withProfession(professions.getOrThrow(worn.get(i))).withType(types.getOrThrow(from.get(i))).withLevel(1 + i % 5));
                if (i == 2) {
                    v.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT));
                }
                if (i == 7) {
                    v.setBaby(true);
                }
                server.overworld().addFreshEntity(v);
                Mood.feel(v, Mood.values()[i % 7], 20 * 600);
            }
            return null;
        });
        for (int side = -1; side <= 1; side += 2) {
            View near = view(side * 2.2, 1.7, 7.2, side * 2.2, 1.35, 4);
            cut(near, near, 1);
            sleep(1.5);
            screenshot("clothes" + side);
        }
    }

    /** How fast it all is with hundreds of villagers right in front of the camera. */
    private void packed() {
        onServer(server -> {
            for (int i = 0; i < CROWD; i++) {
                Villager v = new Villager(EntityTypes.VILLAGER, server.overworld());
                v.snapTo(centre.x + (i % 40 - 19.5) * 0.8, centre.y, centre.z + 8 - i / 40 * 0.8, 0, 0);
                v.setNoAi(true);
                server.overworld().addFreshEntity(v);
                Mood.feel(v, Mood.values()[i % Mood.values().length], 20 * 600);
            }
            return null;
        });
        View over = view(0, 7, 16, 0, 0, 0);
        cut(over, over, 1);
        sleep(3);
        screenshot("packed");
        measure("1,200 villagers in front of the camera", 8);
    }

    /** One behind the village, which grows, erupts and is undone. */
    private void volcano() {
        command("time set " + System.getProperty("voxelflow.time", "11200"));
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld(), 200));
        move(centre.x, centre.y, centre.z + 26, 180, 0);
        sleep(1);
        command("create " + System.getProperty("voxelflow.wish", "make a huge angry volcano behind the village"));
        for (int i = 0; i < 40 && onServer(server -> VoxelFlowMod.volcanoes().in(server.overworld()) == null); i++) {
            sleep(0.25);
        }
        Volcano volcano = onServer(server -> VoxelFlowMod.volcanoes().in(server.overworld()));
        if (volcano == null) {
            LOGGER.error("Volcano: none came up");
            return;
        }
        Vec3 there = Vec3.atBottomCenterOf(volcano.centre()).subtract(centre);
        LOGGER.info("Volcano: at {} from the square", there);
        // From the other side of the village, with the houses in front.
        Vec3 way = there.multiply(1, 0, 1).normalize();
        Vec3 back = way.scale(-46).add(way.z * 12, 24, -way.x * 12);
        View wide = view(back.x, back.y, back.z, there.x, there.y + 26, there.z);
        cut(wide, wide, 1);
        for (int s = 0; s < Integer.getInteger("voxelflow.flight", 60); s++) {
            sleep(1);
            int second = s;
            LOGGER.info(this.<String>onServer(server -> String.format("Volcano: %d s, %s, %d blocks, %d columns of lava, %.1f ms a flow; %d afraid, %d walking; tick %.1f ms", second,
                    volcano.phase(), volcano.changed(), volcano.lavaColumns(), volcano.flowMillis(), guests.stream().filter(v -> Mood.of(v) == Mood.AFRAID).count(),
                    VoxelFlowMod.crowds().walking(server.overworld()), server.getAverageTickTimeNanos() / 1e6)));
            if (s % 5 == 4) {
                screenshot("volcano " + (s < 9 ? "0" : "") + (s + 1));
            }
            if (s == 24) {
                Vec3 far = way.scale(-40).add(way.z * 95, 30, -way.x * 95);
                View whole = view(far.x, far.y, far.z, there.x, there.y + 62, there.z);
                cut(whole, whole, 1);
            }
            if (s == 34) {
                measure("Volcano, cinematic", 4);
                Vec3 near = there.subtract(way.scale(62)).add(way.z * 26, 20, -way.x * 26);
                View close = view(near.x, near.y, near.z, there.x, there.y + 16, there.z);
                cut(close, close, 1);
            }
        }
        LOGGER.info("Volcano: {} of {} villagers alive", this.<Long>onServer(server -> guests.stream().filter(Villager::isAlive).count()), guests.size());
        cut(wide, wide, 1);
        command("undo");
        sleep(2);
        screenshot("volcano sinking");
        sleep(5);
        LOGGER.info("Volcano: gone {}", this.<Boolean>onServer(server -> VoxelFlowMod.volcanoes().in(server.overworld()) == null));
        screenshot("volcano undone");
        onServer(server -> {
            guests.forEach(Villager::discard);
            return null;
        });
    }

    /** What a player does who pulls a volcano up behind the village: a small one, wider and wider, higher and higher. */
    private void hands() {
        command("time set " + System.getProperty("voxelflow.time", "11200"));
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld(), 200));
        View seat = view(8, 24, 34, 0, 12, -40);
        cut(seat, seat, 1);
        sleep(1);
        Gestures gestures = new Gestures();
        // Seconds, then where a hand is and what it does, then where the other one is, if there is one.
        gesture(gestures, 2.5, 380, 170, 300, 171, Poses::pointing, 0, 0);
        during("hands pointing", () -> gesture(gestures, 1.5, 300, 171, 300, 171, Poses::pointing, 0, 0));
        gesture(gestures, 0.8, 300, 171, 300, 171, Poses::pinching, 0, 0);
        gesture(gestures, 1.5, 300, 171, 300, 120, Poses::pinching, 0, 0);
        during("hands lifting", () -> gesture(gestures, 1.5, 300, 120, 300, 120, Poses::pinching, 0, 0));
        gesture(gestures, 1, 300, 120, 300, 112, Poses::pinching, 420, 420);
        gesture(gestures, 1.5, 300, 112, 300, 105, Poses::pinching, 420, 500);
        during("hands wider", () -> gesture(gestures, 1.5, 300, 105, 300, 105, Poses::pinching, 500, 500));
        LOGGER.info("Hands: {} volcano before letting go", this.<String>onServer(server -> VoxelFlowMod.volcanoes().in(server.overworld()) == null ? "no" : "a"));
        gesture(gestures, 1, 300, 105, 300, 105, Poses::open, 0, 0);
        Volcano volcano = onServer(server -> VoxelFlowMod.volcanoes().in(server.overworld()));
        if (volcano == null) {
            LOGGER.error("Hands: none came up");
            screenshot("hands nothing");
            return;
        }
        screenshot("hands rising");
        LOGGER.info("Hands: {} from the square", Vec3.atBottomCenterOf(volcano.centre()).subtract(centre));
        gesture(gestures, 10, 300, 105, 330, 120, Poses::open, 0, 0);
        during("hands smoking", () -> gesture(gestures, 1.5, 330, 120, 330, 120, Poses::open, 0, 0));
        LOGGER.info("Hands: {} before the fist", volcano.phase());
        gesture(gestures, 1, 330, 150, 330, 150, Poses::fist, 0, 0);
        sleep(8);
        LOGGER.info("Hands: {} after it, {} columns of lava", volcano.phase(), volcano.lavaColumns());
        screenshot("hands erupting");
        sleep(6);
        screenshot("hands erupted");
        command("undo");
        sleep(6);
        // A pull that is lost halfway leaves nothing behind.
        gesture(gestures, 1, 300, 171, 300, 171, Poses::pointing, 0, 0);
        gesture(gestures, 1.5, 300, 171, 300, 100, Poses::pinching, 0, 0);
        sleep(2);
        // And one in the village is refused.
        gesture(gestures, 1, 320, 260, 320, 260, Poses::pointing, 0, 0);
        gesture(gestures, 1.5, 320, 260, 320, 160, Poses::pinching, 0, 0);
        during("hands refused", () -> gesture(gestures, 1.5, 320, 160, 320, 160, Poses::pinching, 0, 0));
        gesture(gestures, 0.5, 320, 160, 320, 160, Poses::open, 0, 0);
        sleep(1);
        LOGGER.info("Hands: {} volcano after a lost and a refused one", this.<String>onServer(server -> VoxelFlowMod.volcanoes().in(server.overworld()) == null ? "no" : "a"));
        onServer(server -> {
            guests.forEach(Villager::discard);
            return null;
        });
    }

    /** Takes a picture while something goes on, as hands that stop moving are taken for gone. */
    private void during(String picture, Runnable action) {
        Thread camera = Thread.ofPlatform().start(() -> screenshot(picture));
        action.run();
        try {
            camera.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private interface Pose {
        Hand at(double x, double y, double size);
    }

    private void gesture(Gestures gestures, double seconds, double fromX, double fromY, double toX, double toY, Pose pose, double otherFrom, double otherTo) {
        int steps = (int) (seconds * 30);
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            t = t * t * (3 - 2 * t);
            List<Hand> hands = new ArrayList<>();
            hands.add(pose.at(fromX + (toX - fromX) * t, fromY + (toY - fromY) * t, 62));
            if (otherFrom > 0) {
                hands.add(Poses.open(otherFrom + (otherTo - otherFrom) * t, 130, 62));
            }
            HandControl.saw(new HandWatch.View(hands, 640, 360, gestures.step(hands, 640, 360, 1 / 30.0), System.nanoTime()));
            sleep(1 / 30.0);
        }
    }

    /** Waits for a real page with a camera, and measures what looking at its pictures costs. */
    private void camera() {
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld(), 200));
        View seat = view(8, 24, 34, 0, 12, -40);
        cut(seat, seat, 1);
        sleep(3);
        measure("Hands off", 6);
        mc.execute(() -> LOGGER.info("Hands: open {}", HandControl.start()));
        for (int i = 0; i < 60 && HandControl.millis() == 0; i++) {
            sleep(0.5);
        }
        sleep(4);
        screenshot("camera");
        for (int i = 0; i < 2; i++) {
            LOGGER.info("Hands: {} ms for a picture", Math.round(HandControl.millis() * 10) / 10.0);
            measure("Hands on", 6);
        }
        mc.execute(HandControl::stop);
        onServer(server -> {
            guests.forEach(Villager::discard);
            return null;
        });
    }

    private static int everybody(MinecraftServer server) {
        return server.overworld().getEntities(EntityTypeTest.forClass(Villager.class), Villager::isAlive).size();
    }

    private void show() {
        takeSeat();
        Path film = Path.of("film", "show.mp4").toAbsolutePath();
        try (FrameRecorder r = PARTS.contains("filmed") ? new FrameRecorder(film) : null) {
            int before = onServer(HighlandsRun::everybody);
            command("voxelflow show");
            for (int s = 0; s < 90 && !onServer(server -> VoxelFlowMod.escape().isFlying(player(server))); s++) {
                sleep(1);
                if (s % 7 == 5) {
                    screenshot("show " + s);
                    LOGGER.info(this.<String>onServer(server -> String.format("Show: walking %d; tick %.1f ms; %s", VoxelFlowMod.crowds().walking(server.overworld()),
                            server.getAverageTickTimeNanos() / 1e6, VoxelFlowMod.crowds().solvers().times())));
                }
            }
            fly("flight");
            sleep(6);
            LOGGER.info("After the show: on {}, {} villagers instead of {}, look {}, camera with the player {}", VoxelFlowMod.show().isOn(),
                    onServer(HighlandsRun::everybody), before, Looks.isOn(), mc.getCameraEntity() == mc.player);
            screenshot("after");
        }
    }

    private void film() {
        Path film = Path.of("film", "highlands.mp4").toAbsolutePath();
        try (FrameRecorder r = new FrameRecorder(film)) {
            recorder = r;
            if (PARTS.contains("village")) {
                village();
            }
            recorder.hold();
            if (PARTS.contains("flow")) {
                flow();
            }
            if (PARTS.contains("tornado")) {
                tornado();
            }
            if (PARTS.contains("escape")) {
                escape();
            }
        }
    }

    private void village() {
        cut(view(-46, 26, 44, 0, 2, 0), view(-14, 15, 46, 2, 2, -4), 8);
        sleep(4);
        screenshot("village");
        sleep(4);
        recorder.hold();
        command("time set 11700");
        // Into the evening sun.
        View east = view(38, 13, 14, -20, 11, 2);
        cut(east, east, 1);
        sleep(2);
        recorder.resume();
        cut(east, view(28, 9, 18, -20, 10, 2), 7);
        sleep(4);
        screenshot("evening");
        sleep(3);
        recorder.hold();
        command("time set 10600");
    }

    /** Sends every villager from its door to the square, which shows that all the steps can be climbed. */
    private void walk() {
        int walkers = onServer(server -> {
            List<Villager> all = villagers(server);
            for (Villager v : all) {
                BlockPos bed = v.getBrain().getMemory(MemoryModuleType.HOME).orElseThrow().pos();
                // Heads lie against the wall opposite the door.
                v.snapTo(bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5 + (bed.getZ() < centre.z ? 8 : -8));
            }
            VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre), 128, all);
            return all.size();
        });
        // Those who have arrived go about their own business again.
        Set<Villager> arrived = new HashSet<>();
        for (int s = 0; s < 60 && arrived.size() < walkers; s++) {
            sleep(0.5);
            onServer(server -> arrived.addAll(villagers(server).stream().filter(v -> v.position().distanceTo(centre) < 11).toList()));
        }
        LOGGER.info("Walked from their doors to the square: {} of {}", arrived.size(), walkers);
        onServer(server -> {
            villagers(server).stream().filter(v -> !arrived.contains(v)).forEach(v -> LOGGER.warn("Did not arrive: at {}, home {}, walking {}",
                    v.position().subtract(centre), v.getBrain().getMemory(MemoryModuleType.HOME).map(h -> h.pos().subtract(BlockPos.containing(centre))),
                    VoxelFlowMod.isWalkingWithCrowd(v)));
            return null;
        });
        command("voxelflow stop");
    }

    private void flow() {
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld(), CROWD));
        // The first time includes compiling for the GPU.
        onServer(server -> VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre), MAP, List.of()));
        sleep(3);
        command("voxelflow stop");
        command("voxelflow flow show");
        View high = view(-40, 34, 52, 0, 0, 4);
        cut(high, high, 1);
        sleep(1);
        recorder.resume();
        onServer(server -> VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre), MAP, guests));
        cut(high, view(-30, 30, 56, 0, 0, 6), 6);
        sleep(1.2);
        screenshot("spreading");
        LOGGER.info("Flow field of {} by {} solved in {} ms", MAP, MAP, VoxelFlowMod.crowds().lastSolveMillis());
        sleep(4);
        cut(view(-9, 5, 40, -2, 0, 16), view(-6, 4, 27, 0, 0, 2), 7);
        sleep(3);
        screenshot("flow");
        sleep(3);
        cut(view(44, 24, 30, 6, 0, 2), view(26, 30, 44, 0, 0, 2), 7);
        sleep(4);
        screenshot("crowd");
        sleep(2);
        recorder.hold();
        onServer(server -> {
            guests.forEach(Villager::discard);
            return null;
        });
        command("voxelflow stop");
        command("voxelflow flow hide");
    }

    private void tornado() {
        move(centre.x, centre.y, centre.z + 4.5, 180, 0);
        sleep(0.5);
        command("time set 6000");
        command("voxelflow demo tornado");
        sleep(7);
        recorder.resume();
        // The whirlwind comes from the north-west.
        cut(view(16, 9, 30, -14, 12, -30), view(6, 6, 26, -6, 14, -40), 8);
        sleep(5);
        screenshot("tornado");
        sleep(2);
        cut(view(-34, 20, 40, 4, 12, -34), view(-24, 16, 44, 16, 14, -34), 7);
        sleep(5);
        screenshot("tornado-wide");
        sleep(1);
    }

    /** Everybody runs from a TornadoVM, along ways that bend round it. */
    private void escape() {
        command("voxelflow stop");
        command("time set 6000");
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld(), CROWD));
        command("voxelflow flow show");
        command("weather thunder");
        Whirlwind whirlwind = onServer(server -> {
            Whirlwind w = new Whirlwind(centre.x, centre.z, server.overworld().getGameTime(), 20 * 60, 7);
            VoxelFlowMod.escape().start(server.overworld(), w);
            return w;
        });
        View high = view(-24, 34, 10, -14, 0, -34);
        cut(high, high, 1);
        sleep(6);
        recorder.resume();
        cut(high, view(4, 32, 10, 12, 0, -36), 12);
        watch(whirlwind, 7);
        screenshot("escape");
        watch(whirlwind, 5);
        cut(view(4, 7, -8, 22, 7, -44), view(12, 6, -6, 44, 9, -34), 9);
        watch(whirlwind, 4);
        screenshot("escape-near");
        watch(whirlwind, 4);
        mc.execute(() -> mc.gui.hud.toggle());
        command("voxelflow solver switch");
        cut(view(0, 32, 14, 36, 0, -16), view(2, 32, 18, 38, 0, 2), 12);
        watch(whirlwind, 6);
        screenshot("escape-switched");
        watch(whirlwind, 4);
        command("voxelflow solver auto");
        mc.execute(() -> mc.gui.hud.toggle());
        recorder.hold();
        command("voxelflow flow hide");
        command("voxelflow stop");
        onServer(server -> {
            guests.forEach(Villager::discard);
            return null;
        });
    }

    private void watch(Whirlwind whirlwind, int seconds) {
        for (int s = 0; s < seconds; s++) {
            sleep(1);
            LOGGER.info(onServer(server -> {
                ServerLevel level = server.overworld();
                Vec3 at = whirlwind.place(level.getGameTime());
                double[] away = level.getEntitiesOfClass(Villager.class, new AABB(BlockPos.containing(centre)).inflate(200),
                        v -> level.canSeeSky(v.blockPosition())).stream()
                        .mapToDouble(v -> Math.hypot(v.getX() - at.x, v.getZ() - at.z)).sorted().toArray();
                Foresight f = VoxelFlowMod.escape().foresight(level);
                return String.format("Escape: miss learned %.1f rule %.1f; strength %.2f, closest %.1f, within 12 blocks %d, within 34 %d, of %d outside; walking %d; tick %.1f ms; %s",
                        f == null ? 0 : f.learnedMiss(), f == null ? 0 : f.simpleMiss(), whirlwind.strength(level.getGameTime()), away.length == 0 ? -1 : away[0],
                        Arrays.stream(away).filter(d -> d < 12).count(), Arrays.stream(away).filter(d -> d < 34).count(), away.length,
                        VoxelFlowMod.crowds().walking(level), server.getAverageTickTimeNanos() / 1e6, VoxelFlowMod.crowds().solvers().times());
            }));
        }
    }

    /** Tries the places around, those with the most suitable hills first. */
    private void build() {
        // Not from the player, who starts somewhere else every time.
        List<BlockPos> places = onServer(server -> places(server.overworld(), BlockPos.ZERO));
        for (BlockPos place : places) {
            move(place.getX() + 0.5, place.getY() + 1, place.getZ() + 0.5, 180, 0);
            sleep(0.5);
            centre = Vec3.atBottomCenterOf(place.above());
            command("voxelflow demo");
            sleep(1);
            int villagers = onServer(server -> villagers(server).size());
            LOGGER.info("Village at {}: {} villagers", place, villagers);
            if (villagers > 0) {
                int y = onServer(server -> Scenery.ground(server.overworld(), place.getX(), place.getZ()).getY());
                centre = new Vec3(centre.x, y + 1, centre.z);
                direct();
                return;
            }
        }
        throw new IllegalStateException("No place for a village");
    }

    private static List<BlockPos> places(ServerLevel level, BlockPos start) {
        List<BlockPos> all = new ArrayList<>();
        for (int z = -128; z <= 128; z += 32) {
            for (int x = -128; x <= 128; x += 32) {
                all.add(Scenery.ground(level, start.getX() + x, start.getZ() + z));
            }
        }
        // Enough hills to show, but not a cliff.
        return all.stream().sorted(Comparator.comparingDouble(p -> Math.abs(relief(level, p) - 20))).limit(12).toList();
    }

    private static int relief(ServerLevel level, BlockPos p) {
        int[] heights = Stream.iterate(0, i -> i + 1).limit(99).mapToInt(i ->
                Scenery.ground(level, p.getX() + (i % 11 - 5) * 8, p.getZ() + (i / 11 - 4) * 8).getY()).sorted().toArray();
        return heights[98] - heights[0];
    }

    private void speeds() {
        View wide = view(-34, 20, 40, 4, 8, -20);
        cut(wide, wide, 1);
        Looks.set(false);
        sleep(1);
        measure("Village, plain", 4);
        Looks.set(true);
        measure("Village, cinematic", 4);
        command("voxelflow flow show");
        onServer(server -> VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre), 256, villagers(server)));
        sleep(3);
        screenshot("flow-measured");
        measure("Flow field, cinematic", 4);
        command("voxelflow stop");
        command("voxelflow flow hide");
        command("time set 6000");
        command("voxelflow demo tornado");
        sleep(9);
        screenshot("tornado-measured");
        measure("Storm and TornadoVM, cinematic", 4);
        Looks.set(false);
        measure("Storm and TornadoVM, plain", 4);
    }
}
