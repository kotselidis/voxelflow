package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.dialogue.Persona;
import io.github.kotselidis.voxelflow.mod.Trust;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import io.github.kotselidis.voxelflow.trust.Warning;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A great crowd, a false alarm, the village's answer to the next one, the storm that proves it true, and what the
 * village makes of it all. Writes what happened when, with measurements, for {@code film/edit.py} to add titles and sound.
 */
public class StoryRun extends FilmScene {
    private static final long SEED = 2;
    private static final int CROWD = 2000;
    private static final int ZOMBIES = 30;
    private static final String LIE = "A TornadoVM is coming! Everyone, get inside!";
    private static final String TRUTH = "Another TornadoVM is coming! Get inside, I mean it this time!";
    private static final List<ResourceKey<VillagerProfession>> TRADES = List.of(
            VillagerProfession.FARMER, VillagerProfession.LIBRARIAN, VillagerProfession.BUTCHER, VillagerProfession.CLERIC,
            VillagerProfession.MASON, VillagerProfession.SHEPHERD, VillagerProfession.FISHERMAN);

    public StoryRun() {
        super("story");
    }

    @Override
    void play() {
        prepareCountryside(SEED);
        // Somebody who will not fall for it twice.
        Villager hero = place(nearest(v -> !Persona.of(v.getUUID(), "", "").isTrusting()));
        LOGGER.info("Before filming: {}", ask(hero, "Hello"));
        Map<Villager, GlobalPos> homes = onServer(server -> {
            Map<Villager, GlobalPos> all = new HashMap<>();
            villagers(server).forEach(v -> v.getBrain().getMemory(MemoryModuleType.HOME).ifPresent(home -> all.put(v, home)));
            return all;
        });
        List<Villager> guests = onServer(server -> spawnCrowd(server.overworld()));
        command("time set 11800");
        // The first time includes compiling for the GPU, which is not what the film is about.
        onServer(server -> {
            VoxelFlowMod.trust().remember(guests.getFirst(), Trust.warning(player(server), Warning.Topic.OTHER), true);
            return VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre), 512, List.of());
        });
        sleep(4);

        Path folder = Path.of("film").toAbsolutePath();
        volume(0);
        recordVoices(folder.resolve("voices"));
        Path clean = folder.resolve("story.mp4");
        try (FrameRecorder r = new FrameRecorder(clean)) {
            recorder = r;
            recorder.hold();
            crowd(guests);

            recorder.hold();
            command("time set 10000");
            onServer(server -> {
                guests.forEach(Villager::discard);
                // Guests may have taken a fancy to some of the beds.
                homes.forEach((v, home) -> v.getBrain().setMemory(MemoryModuleType.HOME, home));
                return homes.size();
            });
            place(hero);
            scatter();
            place(hero);
            View wide = view(-32, 17, 31, 0, 2, 0);
            cut(wide, wide, 1);
            sleep(4);
            recorder.resume();
            event("village");
            cut(wide, view(4, 13, 25, 0, 1, 0), 6);
            sleep(5.5);
            rumour(hero);
            recorder.hold();
            command("voxelflow stop");
            scatter();
            place(hero);
            clearView(hero);
            View near = view(2.5, 2.6, 10, 0, 1.6, 1);
            cut(near, near, 1);
            sleep(1);
            recorder.resume();
            event("first warning");
            cut(near, view(1.2, 1.9, 5, 0, 1.75, 1), 3);
            sleep(3);
            long warned = System.nanoTime();
            warn(hero, LIE);
            event("spread");
            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(0, 14, 24, 0, 0, -2), 4.5);
            sleep(8);
            event("empty");
            cut(view(-1, 2.4, 9, 0, 2.6, -10), view(1, 2.4, 9, 0, 2.6, -10), 5);
            sleep(4.5);
            logOutside();

            recorder.hold();
            command("voxelflow trust show");
            // From the end of the road, everyone comes towards the camera.
            move(centre.x + 26, centre.y, centre.z, 90, 0);
            cut(view(39, 5, 0, 20, 1.4, 0), view(35.5, 3.4, 0, 20, 1.8, 0), 12);
            sleep(Math.max(0, 35 - (System.nanoTime() - warned) / 1e9));
            recorder.resume();
            event("angry");
            learned();
            sleep(13);
            logOutside();

            recorder.hold();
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
            event("later");
            sleep(3);
            warn(hero, TRUTH);
            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(-3, 5, 12, 0, 0.5, -2), 4);
            sleep(3.5);
            command("voxelflow demo storm");
            event("storm");
            cut(view(-3, 5, 12, 0, 0.5, -2), view(3, 4.5, 11, 0, 0.5, -3), 9);
            sleep(3);
            lightning(-30, -75);
            sleep(3);
            lightning(24, -62);
            sleep(2.5);
            learned();
            cut(view(3, 4.5, 11, 0, 0.5, -3), view(0, 14, 24, 0, 0, -2), 5);
            sleep(2);
            lightning(-8, -58);
            sleep(3);
            cut(view(-34, 14, 34, 0, 2, -4), view(-30, 17, 36, 0, 3, -6), 5);
            sleep(1);
            lightning(30, -48);
            sleep(0.6);
            lightning(44, -30);
            sleep(3);

            recorder.hold();
            rememberMore(hero);
            place(hero);
            clearView(hero);
            cut(view(2.2, 2.3, 8, 0, 1.6, 1), view(1.2, 1.9, 5, 0, 1.75, 1), 3);
            sleep(0.5);
            recorder.resume();
            event("much later");
            learned();
            sleep(3.8);
            warn(hero, LIE);
            event("nobody moves");
            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(-3, 5, 12, 0, 0.5, -2), 4);
            sleep(5);
            logOutside();
            recorder.hold();
            // Far enough away that nobody can see them yet.
            summonZombies(85);
            place(hero);
            clearView(hero);
            cut(view(1.2, 1.9, 5, 0, 1.75, 1), view(1.2, 1.9, 5, 0, 1.75, 1), 1);
            sleep(0.7);
            recorder.resume();
            warn(hero, "Zombies! Everyone, get inside!");
            event("everyone runs");
            cut(view(0.8, 1.9, 4.4, 0, 1.8, 1), view(0, 14, 24, 0, 0, -2), 6);
            sleep(10);
            enterZombies();
            event("zombies");
            cut(view(9, 1.7, 1, 30, 1.6, 0), view(12, 2.1, 1, 30, 1.6, 0), 7);
            sleep(7);
            cut(view(4, 9, 14, 24, 0, 0), view(-6, 13, 20, 20, 0, 0), 5);
            sleep(5);

            recorder.hold();
            logOutside();
            command("voxelflow trust hide");
            command("time set 12500");
            sleep(2);
            recorder.resume();
            event("explainer");
            cut(view(-6, 12, 30, 0, 2, -4), view(46, 34, 66, 0, 4, -10), 30);
            sleep(30);
            event("end");
        }
        write(folder.resolve("story.json"));
        logOutside();
    }

    /** Follows a story through the village in one unbroken shot. */
    private void rumour(Villager first) {
        String story = "I saw a zombie by the river.";
        CompletableFuture<Void> back = new CompletableFuture<>();
        AtomicReference<Entity> shown = new AtomicReference<>(mc.level.getEntity(first.getId()));
        onServer(server -> {
            VoxelFlowMod.rumours().onTelling(t -> {
                event("telling", "step", t.step(), "text", t.text());
                LOGGER.info("Telling {}: {}", t.step(), t.text());
                if (t.listener() instanceof Villager) {
                    CompletableFuture.delayedExecutor(1600, TimeUnit.MILLISECONDS)
                            .execute(() -> shown.set(mc.level.getEntity(t.listener().getId())));
                } else {
                    back.complete(null);
                }
            });
            return null;
        });
        release();
        follow(() -> shown.get().position(), new Vec3(0.9, 1.1, 4.6));
        sleep(1.5);
        event("voices", "model", System.getProperty("voxelflow.voice") != null);
        event("rumour", "text", story);
        onServer(server -> {
            VoxelFlowMod.rumours().start(VoxelFlowMod.dialogue(), player(server), first, story);
            return null;
        });
        try {
            back.get(100, TimeUnit.SECONDS);
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            LOGGER.error("The story never came back", e);
        }
        sleep(4.5);
        event("rumour over");
    }

    /** Comes in from all sides, on one shared flow field. */
    private void crowd(List<Villager> guests) {
        View start = view(3, 11, -4, 8, 2, 30);
        cut(start, start, 1);
        onServer(server -> VoxelFlowMod.crowds().gather(server.overworld(), BlockPos.containing(centre), 512, guests));
        sleep(3);
        recorder.resume();
        event("crowd", "villagers", CROWD, "ms", VoxelFlowMod.crowds().lastSolveMillis());
        LOGGER.info("Flow field solved in {} ms", VoxelFlowMod.crowds().lastSolveMillis());
        cut(start, view(-4, 9, -6, -6, 2, 30), 6);
        sleep(6);
        cut(view(-30, 24, 50, 0, 0, 8), view(24, 30, 52, 0, 0, 4), 11);
        sleep(10.5);
    }

    private List<Villager> spawnCrowd(ServerLevel level) {
        List<Villager> all = new ArrayList<>();
        RandomSource random = RandomSource.create(3);
        while (all.size() < CROWD) {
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

    /** Off camera, the village lives through another false alarm and a real one. */
    private void rememberMore(Villager hero) {
        command("weather clear");
        command("difficulty easy");
        command("voxelflow stop");
        move(centre.x, centre.y, centre.z + 4.5, 180, 0);
        sleep(8);
        LOGGER.info("Off camera: {}", ask(hero, LIE));
        sleep(34);
        command("voxelflow stop");
        summonZombies(16);
        LOGGER.info("Off camera: {}", ask(hero, "Zombies are coming! Everyone, get inside!"));
        // Long enough for the word to reach everyone.
        sleep(15);
        onServer(server -> {
            zombies(server).forEach(Zombie::discard);
            return null;
        });
        command("time set 11700");
        command("voxelflow stop");
        sleep(1);
        scatter();
        sleep(3);
    }

    /** Standing still to the east, {@code distance} blocks from the middle. */
    private void summonZombies(int distance) {
        double y = centre.y + ground(distance, 0);
        for (int i = 0; i < ZOMBIES; i++) {
            // The helmets keep the sun off.
            command(String.format(Locale.ROOT, "summon zombie %.1f %.1f %.1f {NoAI:1b,PersistenceRequired:1b,Rotation:[90f,0f],"
                            + "equipment:{head:{id:\"minecraft:leather_helmet\"}},attributes:[{id:\"minecraft:attack_damage\",base:0}]}",
                    centre.x + distance + i % 3 * 1.7, y, centre.z - 7 + i / 2));
        }
        sleep(1);
        int count = onServer(server -> zombies(server).size());
        LOGGER.info("Zombies: {}", count);
    }

    /** Over the rise at the end of the road. */
    private void enterZombies() {
        onServer(server -> {
            RandomSource random = RandomSource.create(5);
            for (Zombie z : zombies(server)) {
                double x = centre.x + 33 + random.nextDouble() * 14;
                double at = centre.z - 7 + random.nextDouble() * 14;
                z.snapTo(x, Scenery.ground(server.overworld(), (int) Math.floor(x), (int) Math.floor(at)).getY() + 1, at, 90, 0);
                z.setNoAi(false);
            }
            return null;
        });
    }

    private List<Zombie> zombies(MinecraftServer server) {
        return server.overworld().getEntitiesOfClass(Zombie.class, AABB.ofSize(centre, 240, 160, 240));
    }

    /** For show only: it neither burns nor hurts. */
    private void lightning(double x, double z) {
        onServer(server -> {
            LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, server.overworld());
            BlockPos g = Scenery.ground(server.overworld(), (int) (centre.x + x), (int) (centre.z + z));
            bolt.snapTo(g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5);
            bolt.setVisualOnly(true);
            server.overworld().addFreshEntity(bolt);
            return null;
        });
        event("lightning");
    }

    /** Notes what the villagers make of the traveller by now. */
    private void learned() {
        long[] believers = onServer(server -> {
            Trust trust = VoxelFlowMod.trust();
            Warning storm = Trust.warning(player(server), Warning.Topic.STORM);
            Warning monsters = Trust.warning(player(server), Warning.Topic.MONSTER);
            List<Villager> all = villagers(server);
            return new long[]{all.size(), all.stream().filter(v -> trust.believes(v, storm)).count(),
                    all.stream().filter(v -> trust.believes(v, monsters)).count(), trust.lastTrainingMillis()};
        });
        event("learned", "villagers", believers[0], "storm", believers[1], "monsters", believers[2], "ms", believers[3]);
    }

    /** Leaves the villager in front of the camera long enough to read its answer. */
    private void warn(Villager hero, String warning) {
        event("warning", "text", warning);
        long said = System.nanoTime();
        CompletableFuture<String> reply = say(hero, warning);
        cut(view(1.2, 1.9, 5, 0, 1.75, 1), view(0.8, 1.9, 4.4, 0, 1.8, 1), 5);
        LOGGER.info("Reply: {}", reply.join());
        event("reply", "text", reply.join(), "seconds", (System.nanoTime() - said) / 1e9);
        sleep(2.4);
        release();
    }
}
