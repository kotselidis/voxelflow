package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import io.github.kotselidis.voxelflow.mod.client.Looks;
import net.minecraft.client.CloudStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** A village on a hillside, a crowd that comes over the hills along a visible flow field, and a TornadoVM. */
public class HighlandsRun extends FilmScene {
    private static final int CROWD = 1200;
    private static final int MAP = 512;
    /** What to play, for a shorter run. "simple" turns improved transparency off. */
    private static final List<String> PARTS = List.of(System.getProperty("voxelflow.parts", "village,walk,flow,tornado,speeds").split(","));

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
        if (PARTS.stream().anyMatch(Set.of("village", "flow", "tornado")::contains)) {
            film();
        }
        if (PARTS.contains("speeds")) {
            speeds();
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
