package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.Hazard;
import io.github.kotselidis.voxelflow.VolcanoShape;
import io.github.kotselidis.voxelflow.dialogue.Wish;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The volcanoes that players wished for, one in each world at most. All methods run on the server thread. */
public final class Volcanoes {
    private static final int LOOK_TICKS = 5;
    /** Taller ones take longer. */
    private static final int GROWING_TICKS = 60;
    private static final int PROTECTED_TICKS = 100;
    private static final double VILLAGE_REACH = 160;
    private static final int VILLAGE_RADIUS = 48;
    private static final int REFUGES = 16;
    private static final int WATCHING = 130;
    private static final int WATCHING_TICKS = 30;
    private static final String[] CRIES = {"The mountain is angry!", "Lava!", "Run for your life!", "It's going to blow!", "Get away from the lava!"};

    private record Kind(int radius, int height, int crater, int growingTicks) {
        static Kind of(Wish.Size size) {
            return switch (size) {
                case SMALL -> new Kind(17, 16, 4, 20 * 6);
                case MEDIUM -> new Kind(29, 30, 6, 20 * 9);
                case HUGE -> new Kind(45, 48, 9, 20 * 13);
            };
        }

        int half() {
            return Shaping.half(radius);
        }
    }

    private static final class Eruptive {
        private final Volcano volcano;
        private Crowd fleeing;

        Eruptive(Volcano volcano) {
            this.volcano = volcano;
        }
    }

    private final CrowdManager crowds;
    private final Escape escape;
    private final Map<ServerLevel, Eruptive> all = new HashMap<>();
    /** Those whose lava the game leaves alone. */
    private final List<Volcano> guarded = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("voxelflow-lava").daemon().factory());

    Volcanoes(CrowdManager crowds, Escape escape) {
        this.crowds = crowds;
        this.escape = escape;
        crowds.addDanger(this::hazard);
    }

    /** The volcano there, or null. */
    public Volcano in(ServerLevel level) {
        Eruptive one = all.get(level);
        return one == null ? null : one.volcano;
    }

    private Hazard hazard(ServerLevel level) {
        Volcano volcano = in(level);
        return volcano == null ? null : volcano.hazard();
    }

    /** Lets one rise where the player wants it, or as close to that as the land allows. Returns what is wrong, or null. */
    public String raise(ServerPlayer player, Wish wish) {
        ServerLevel level = player.level();
        if (in(level) != null) {
            return "There is a volcano already. Use /undo first";
        }
        Kind kind = Kind.of(wish.size());
        Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 from = player.position();
        Vec3 village = null;
        double distance = kind.half() + 14;
        int turns = 4;
        Vec3 way = switch (wish.place()) {
            case BEHIND -> look.reverse();
            case LEFT -> new Vec3(look.z, 0, -look.x);
            case RIGHT -> new Vec3(-look.z, 0, look.x);
            default -> look;
        };
        if (wish.place() == Wish.Place.VILLAGE) {
            village = village(player);
            if (village == null) {
                return "There is no village near you";
            }
            Vec3 there = village.subtract(from).multiply(1, 0, 1);
            way = there.length() > 8 ? there.normalize() : look;
            from = village;
            distance = kind.half() + 24;
            turns = 9;
        }
        String problem = "there is no room";
        for (int further = 0; further <= 48; further += 12) {
            for (int turn = 0; turn < 2 * turns; turn++) {
                double angle = Math.toRadians((turn + 1) / 2 * 20 * (turn % 2 == 0 ? 1 : -1));
                Vec3 there = from.add(way.yRot((float) angle).scale(distance + further));
                // Not on top of the player who asked for one behind the village.
                if (there.subtract(player.position()).horizontalDistance() < kind.half() + 6) {
                    continue;
                }
                try {
                    start(level, there, kind, wish.mood(), village);
                    return null;
                } catch (Site.Unsuitable e) {
                    problem = e.getMessage();
                }
            }
        }
        return "There is no good place for it: " + problem + ". It needs " + (2 * kind.half() + 1) + " by " + (2 * kind.half() + 1)
                + " blocks of dry, natural ground";
    }

    /** Lets one rise just where and as the player has shaped it. Returns what is wrong, or null. */
    String raise(ServerPlayer player, Shaping.Raise wanted) {
        ServerLevel level = player.level();
        if (in(level) != null) {
            return "There is a volcano already. Use /undo first";
        }
        // A player's game may send anything.
        int height = Shaping.height(wanted.height());
        int radius = Shaping.radius(wanted.radius(), height);
        Kind kind = new Kind(radius, height, Shaping.crater(radius), GROWING_TICKS + height * 4);
        double away = Math.hypot(wanted.x() + 0.5 - player.getX(), wanted.z() + 0.5 - player.getZ());
        if (away > Shaping.FARTHEST + 10) {
            return "That is too far away";
        }
        if (away < kind.half()) {
            return "It would be too close to you";
        }
        try {
            start(level, wanted.x(), wanted.z(), kind, Wish.Mood.SMOKING, Float.isFinite(wanted.towards()) ? wanted.towards() : 0, wanted.seed());
            return null;
        } catch (Site.Unsuitable e) {
            return "It cannot rise there: " + e.getMessage();
        }
    }

    /** Wakes the one that is there. Returns what is wrong, or null. */
    String erupt(ServerLevel level) {
        Volcano volcano = in(level);
        return volcano == null ? "There is no volcano to erupt" : volcano.awaken() ? null : "It cannot erupt now";
    }

    private void start(ServerLevel level, Vec3 there, Kind kind, Wish.Mood mood, Vec3 village) throws Site.Unsuitable {
        int x = (int) Math.floor(there.x);
        int z = (int) Math.floor(there.z);
        double towards = village != null ? Math.atan2(village.z - z, village.x - x) : Shaping.downhill(x, z, kind.half(),
                (toX, toZ) -> level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, toX, toZ));
        start(level, x, z, kind, mood, towards, level.getRandom().nextLong());
    }

    private void start(ServerLevel level, int x, int z, Kind kind, Wish.Mood mood, double towards, long seed) throws Site.Unsuitable {
        if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, 0, z))) {
            throw new Site.Unsuitable("the world ends there");
        }
        Site site = new Site(level, new BlockPos(x, 0, z), kind.half(), kind.half());
        BlockPos centre = new BlockPos(x, site.height(0, 0), z);
        if (centre.getY() + kind.height() * 2 > level.getMaxY()) {
            throw new Site.Unsuitable("the land is too high");
        }
        VolcanoShape shape = new VolcanoShape(kind.radius(), kind.height(), kind.crater(), towards, seed);
        Volcano volcano = new Volcano(level, centre, site, kind.half(), shape, mood, kind.growingTicks(), seed, executor);
        guard(volcano);
        all.put(level, new Eruptive(volcano));
    }

    /** The middle of the closest group of villagers, or null. */
    private static Vec3 village(ServerPlayer player) {
        List<Villager> near = player.level().getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(VILLAGE_REACH), Villager::isAlive);
        Villager closest = near.stream().min(Comparator.comparingDouble(v -> v.distanceToSqr(player))).orElse(null);
        if (closest == null) {
            return null;
        }
        Vec3 sum = Vec3.ZERO;
        int count = 0;
        for (Villager one : near) {
            if (one.distanceToSqr(closest) < VILLAGE_RADIUS * VILLAGE_RADIUS) {
                sum = sum.add(one.position());
                count++;
            }
        }
        return sum.scale(1.0 / count);
    }

    /** Puts the land back as it was. Returns false when there is nothing to undo. */
    public boolean undo(ServerLevel level) {
        Eruptive one = all.get(level);
        if (one == null) {
            return false;
        }
        crowds.stop(one.fleeing);
        one.volcano.undo();
        return true;
    }

    /** Whether the game should leave the lava there alone. */
    boolean owns(ServerLevel level, BlockPos pos) {
        for (Volcano volcano : guarded) {
            if (volcano.level() == level && volcano.owns(pos)) {
                return true;
            }
        }
        return false;
    }

    /** Keeps the game's own rules for lava away from this one, until it is gone. */
    void guard(Volcano volcano) {
        guarded.add(volcano);
    }

    void greet(ServerPlayer player) {
        Volcano volcano = in(player.level());
        if (volcano != null) {
            volcano.eruption().send(player);
        }
    }

    void tick(ServerLevel level) {
        guarded.removeIf(volcano -> volcano.phase() == Volcano.Phase.GONE);
        Eruptive one = all.get(level);
        if (one == null) {
            return;
        }
        one.volcano.tick();
        if (one.volcano.phase() == Volcano.Phase.GONE) {
            all.remove(level);
            return;
        }
        Hazard hazard = one.volcano.hazard();
        if (hazard == null) {
            if (one.fleeing != null) {
                one.fleeing.setOpen(false);
                one.fleeing = null;
            }
            return;
        }
        if (level.getGameTime() % LOOK_TICKS != 0) {
            return;
        }
        BlockPos centre = one.volcano.centre();
        List<Villager> near = level.getEntitiesOfClass(Villager.class,
                new AABB(centre.getX(), level.getMinY(), centre.getZ(), centre.getX(), level.getMaxY(), centre.getZ()).inflate(Volcano.MAP / 2.0, 0, Volcano.MAP / 2.0),
                v -> v.isAlive() && hazard.isNear(v.getX(), v.getZ()));
        for (Villager villager : near) {
            // Undoing the volcano could not bring anybody back.
            villager.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, PROTECTED_TICKS, 0, true, false));
        }
        // Those who are far enough away still cannot believe their eyes.
        for (Villager villager : level.getEntitiesOfClass(Villager.class, new AABB(centre).inflate(WATCHING, WATCHING, WATCHING), Villager::isAlive)) {
            if (Escape.isOutdoors(villager)) {
                Mood.feel(villager, one.volcano.phase() == Volcano.Phase.GROWING ? Mood.SURPRISED : Mood.AFRAID, WATCHING_TICKS);
            }
        }
        one.fleeing = escape.scare(level, one.fleeing, () -> refuges(centre), near, CRIES);
    }

    /** All around it, at the edge of where lava can get to. */
    private static List<BlockPos> refuges(BlockPos centre) {
        List<BlockPos> places = new ArrayList<>();
        // The map lies around the first one.
        places.add(centre);
        for (int i = 0; i < REFUGES; i++) {
            double angle = i * 2 * Math.PI / REFUGES;
            for (int distance : new int[]{90, 125}) {
                places.add(new BlockPos((int) (centre.getX() + distance * Math.cos(angle)), 0, (int) (centre.getZ() + distance * Math.sin(angle))));
            }
        }
        return places;
    }

    void close() {
        all.values().forEach(one -> one.volcano.close());
        all.clear();
        executor.shutdown();
    }
}
