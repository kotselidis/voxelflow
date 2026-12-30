package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.GpuRuntime;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Shows one player round everything, and then lets them steer the TornadoVM. Guests who come for the show leave when it
 * is over. All methods run on the server thread.
 */
public final class Show {
    static final int FLIGHT_TICKS = 20 * 75;
    private static final String GUEST = "voxelflow.guest";
    private static final int GUESTS = 300;
    private static final int GUESTS_PER_TICK = 10;
    private static final int TRIES_PER_TICK = 60;
    private static final int MAP = 512;
    /** With fewer villagers around, the show builds its own village. */
    private static final int ENOUGH_VILLAGERS = 20;

    /** @param ticks how long it takes, or 0 to wait until the player has landed */
    private record Scene(int ticks, Runnable begin) {
    }

    private final CrowdManager crowds;
    private final Escape escape;
    private final FlowView flow;

    // Of the show that is on, if there is one.
    private ServerPlayer player;
    private ServerLevel level;
    private Vec3 centre;
    private List<Scene> scenes = List.of();
    private int scene;
    private int age;
    private boolean lit;
    private Boolean solver;
    private boolean wasRaining;
    private final List<Villager> guests = new ArrayList<>();
    private final Set<UUID> invited = new HashSet<>();
    /** Guests of a show that never came to its end. */
    private final List<Entity> strays = new ArrayList<>();

    Show(CrowdManager crowds, Escape escape, FlowView flow) {
        this.crowds = crowds;
        this.escape = escape;
        this.flow = flow;
    }

    static void register() {
        Shot.register();
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            Show show = VoxelFlowMod.show();
            if (show != null && entity.entityTags().contains(GUEST) && !show.invited.contains(entity.getUUID())) {
                show.strays.add(entity);
            }
        });
    }

    public boolean isOn() {
        return player != null;
    }

    /** Says what is wrong, or returns null when the show has started. */
    String start(ServerPlayer player) {
        if (isOn()) {
            return "There is a show already";
        }
        if (!ServerPlayNetworking.canSend(player, Shot.TYPE)) {
            return "Your game needs the mod to see the show";
        }
        ServerLevel level = player.level();
        if (level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(Errands.VILLAGE_RADIUS), Villager::isAlive).size() < ENOUGH_VILLAGERS) {
            try {
                DemoVillage.build(level, player.blockPosition());
            } catch (Site.Unsuitable e) {
                return "Cannot build the village: " + e.getMessage() + ". Look for open, natural ground, or stand in the middle of a village";
            }
        }
        crowds.stop(level);
        escape.stop(level);
        BlockPos middle = ground(level, player.getBlockX(), player.getBlockZ()).above();
        // Nobody comes yet, but the first field takes longest.
        if (crowds.gather(level, middle, MAP, List.of()) == null) {
            return "Stand on open, dry ground";
        }
        this.player = player;
        this.level = level;
        centre = Vec3.atBottomCenterOf(middle);
        lit = flow.isWatching(player);
        solver = crowds.solvers().wanted();
        wasRaining = level.isRaining();
        scenes = scenes();
        scene = -1;
        next();
        return null;
    }

    private List<Scene> scenes() {
        boolean gpu = GpuRuntime.isAvailable();
        List<Scene> all = new ArrayList<>();
        all.add(new Scene(160, () -> shoot(160, -46, 26, 44, 0, 2, 0, -16, 17, 48, 2, 2, -4,
                "A village, and " + GUESTS + " guests on the land around it")));
        all.add(new Scene(200, () -> {
            flow.show(player);
            crowds.stop(level);
            crowds.gather(level, BlockPos.containing(centre), MAP, guests);
            shoot(200, -40, 34, 52, 0, 0, 4, -30, 30, 56, 0, 0, 6, "Everybody is called to the square.\nOne flow field shows them all the way"
                    + (gpu ? ", solved on the GPU with TornadoVM" : ""));
        }));
        all.add(new Scene(140, () -> shoot(140, -9, 5, 40, -2, 0, 16, -6, 4, 27, 0, 0, 2,
                "Nobody looks for a way.\nThey follow the arrows under their feet")));
        if (gpu) {
            all.add(new Scene(180, () -> {
                crowds.solvers().use(false);
                shoot(180, 44, 24, 30, 6, 0, 2, 26, 30, 44, 0, 0, 2, "Now the CPU solves the same field.\nThe corner shows what that costs");
            }));
        }
        all.add(new Scene(180, () -> {
            restoreSolver();
            crowds.stop(level);
            level.getServer().setWeatherParameters(0, 20 * 300, true, true);
            escape.start(level, new Whirlwind(centre.x, centre.z, level.getGameTime(), Whirlwind.TICKS, level.getRandom().nextLong()));
            chase(180, 16, 14, 30, 8, 14, 26, "A TornadoVM is coming!\nNobody tells the villagers where it will go");
        }));
        all.add(new Scene(260, () -> chase(260, 4, 34, 24, -4, 32, 14, gpu
                ? "They watch it and learn its ways with a small jitNN network.\nRed is where they expect it next"
                : "They watch it and guess where it goes.\nRed is where they expect it next")));
        if (gpu) {
            all.add(new Scene(260, () -> chase(260, -4, 32, 14, 6, 26, 2,
                    "The corner compares the network with a simple rule.\nThe better one leads the villagers")));
        }
        all.add(new Scene(0, () -> {
            shoot(120, 0, 30, 40, 0, 0, 0, 0, 30, 40, 0, 0, 0, "Now it is yours. Catch them if you can!");
            escape.fly(player, FLIGHT_TICKS);
        }));
        all.add(new Scene(140, () -> {
            crowds.stop(level);
            level.getServer().setWeatherParameters(20 * 600, 0, false, false);
            shoot(140, -14, 15, 46, 2, 2, -4, -40, 26, 48, 0, 2, 0, escape.lastResult() + ", and everybody is fine.\nThank you for watching!");
        }));
        return all;
    }

    /** Coordinates are relative to the middle of the village. */
    private void shoot(int ticks, double x, double y, double z, double atX, double atY, double atZ,
                       double toX, double toY, double toZ, double toAtX, double toAtY, double toAtZ, String caption) {
        ServerPlayNetworking.send(player, new Shot(centre.add(x, y, z), centre.add(toX, toY, toZ), centre.add(atX, atY, atZ),
                centre.add(toAtX, toAtY, toAtZ), ticks, false, caption));
    }

    /** The camera looks after the whirlwind. */
    private void chase(int ticks, double x, double y, double z, double toX, double toY, double toZ, String caption) {
        ServerPlayNetworking.send(player, new Shot(centre.add(x, y, z), centre.add(toX, toY, toZ), centre, centre, ticks, true, caption));
    }

    private void next() {
        scene++;
        age = 0;
        if (scene == scenes.size()) {
            stop();
        } else {
            scenes.get(scene).begin.run();
        }
    }

    void tick(ServerLevel level) {
        strays.removeIf(stray -> {
            if (stray.level() == level) {
                stray.discard();
            }
            return stray.isRemoved();
        });
        if (level != this.level) {
            return;
        }
        if (player.hasDisconnected() || !player.isAlive() || player.level() != level) {
            stop();
            return;
        }
        if (scene == 0 && guests.size() < GUESTS) {
            invite();
        }
        age++;
        int ticks = scenes.get(scene).ticks;
        if (ticks > 0 ? age >= ticks : !escape.isFlying(player)) {
            next();
        }
    }

    /** Somewhere on the grass outside the village. */
    private void invite() {
        int wanted = Math.min(GUESTS, guests.size() + GUESTS_PER_TICK);
        for (int i = 0; i < TRIES_PER_TICK && guests.size() < wanted; i++) {
            double angle = level.getRandom().nextDouble() * 2 * Math.PI;
            double radius = 42 + 44 * Math.sqrt(level.getRandom().nextDouble());
            BlockPos ground = ground(level, (int) (centre.x + radius * Math.cos(angle)), (int) (centre.z + radius * Math.sin(angle)));
            if (!level.getBlockState(ground).is(Blocks.GRASS_BLOCK) || !level.canSeeSky(ground.above())) {
                continue;
            }
            Villager guest = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
            if (guest == null) {
                return;
            }
            guest.setVillagerData(guest.getVillagerData().withProfession(level.registryAccess(),
                    DemoVillage.TRADES.get(guests.size() % DemoVillage.TRADES.size())));
            guest.setVillagerXp(1);
            guest.snapTo(ground.getX() + 0.5, ground.getY() + 1, ground.getZ() + 0.5, level.getRandom().nextFloat() * 360, 0);
            guest.setPersistenceRequired();
            guest.addTag(GUEST);
            invited.add(guest.getUUID());
            level.addFreshEntity(guest);
            guests.add(guest);
        }
    }

    private static BlockPos ground(ServerLevel level, int x, int z) {
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
    }

    private void restoreSolver() {
        if (solver == null) {
            crowds.solvers().useBest();
        } else {
            crowds.solvers().use(solver);
        }
    }

    /** The player has had enough of what is on. */
    void leave(ServerPlayer who) {
        if (who == player && !escape.isFlying(who)) {
            who.sendSystemMessage(Component.literal("The show is over"));
            stop();
        }
    }

    /** Puts everything back as it was. */
    void stop() {
        if (!isOn()) {
            return;
        }
        ServerPlayer watching = player;
        ServerLevel stage = level;
        player = null;
        level = null;
        crowds.stop(stage);
        escape.stop(stage);
        restoreSolver();
        if (!wasRaining) {
            stage.getServer().setWeatherParameters(20 * 600, 0, false, false);
        }
        guests.forEach(Villager::discard);
        guests.clear();
        invited.clear();
        if (!watching.hasDisconnected()) {
            if (!lit) {
                flow.hide(watching);
            }
            if (ServerPlayNetworking.canSend(watching, Shot.TYPE)) {
                ServerPlayNetworking.send(watching, Shot.NONE);
            }
        }
    }
}
