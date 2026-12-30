package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.Danger;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lets villagers run from a whirlwind, to wherever it does not go. All methods run on the server thread. */
public final class Escape {
    private static final int MAP = 512;
    /** Villagers closer than this run. */
    private static final double FEAR = Danger.REACH + 6;
    private static final double SPEED = 0.85;
    /** Outside the circle that the whirlwind goes round. Its middle is safe as well. */
    private static final double OUTSIDE = 108;
    private static final int PLACES_OUTSIDE = 12;
    private static final int LOOK_TICKS = 5;
    private static final String[] CRIES = {"Run!", "It's coming this way!", "Get away from it!", "TornadoVM!", "This way, quick!"};

    private static final class Threat {
        private final Whirlwind whirlwind;
        private final Foresight foresight = new Foresight();
        private Crowd fleeing;

        Threat(Whirlwind whirlwind) {
            this.whirlwind = whirlwind;
        }
    }

    private final CrowdManager crowds;
    private final Errands errands;
    private final SpeechBubbles bubbles;
    private final Map<ServerLevel, Threat> threats = new HashMap<>();

    Escape(CrowdManager crowds, Errands errands, SpeechBubbles bubbles) {
        this.crowds = crowds;
        this.errands = errands;
        this.bubbles = bubbles;
        crowds.setDanger(this::danger);
    }

    /** Lets a whirlwind loose, instead of the last one. */
    public void start(ServerLevel level, Whirlwind whirlwind) {
        stop(level);
        threats.put(level, new Threat(whirlwind));
        whirlwind.send(level);
    }

    void stop(ServerLevel level) {
        Threat threat = threats.remove(level);
        if (threat != null) {
            crowds.stop(threat.fleeing);
        }
        Whirlwind.NONE.send(level);
    }

    /** Tells somebody who has just come in. */
    void greet(ServerPlayer player) {
        Threat threat = threats.get(player.level());
        if (threat != null && ServerPlayNetworking.canSend(player, Whirlwind.TYPE)) {
            ServerPlayNetworking.send(player, threat.whirlwind);
        }
    }

    /** How good the forecasts are, or null when there is no whirlwind. */
    public Foresight foresight(ServerLevel level) {
        Threat threat = threats.get(level);
        return threat == null ? null : threat.foresight;
    }

    /** Null when there is none. */
    private Danger danger(ServerLevel level) {
        Threat threat = threats.get(level);
        long now = level.getGameTime();
        if (threat == null || threat.whirlwind.strength(now) <= 0.02) {
            return null;
        }
        // Nobody knows where it will really go.
        Vec3 place = threat.whirlwind.place(now);
        return new Danger(threat.foresight.places(now, place.x, place.z));
    }

    void tick(ServerLevel level) {
        Threat threat = threats.get(level);
        if (threat == null) {
            return;
        }
        if (level.getGameTime() > threat.whirlwind.from() + threat.whirlwind.ticks()) {
            threats.remove(level);
            if (threat.fleeing != null) {
                // Whoever is still running gets to a safe place first.
                threat.fleeing.setOpen(false);
            }
            return;
        }
        if (level.getGameTime() % Foresight.TICKS == 0) {
            Vec3 place = threat.whirlwind.place(level.getGameTime());
            threat.foresight.look(level.getGameTime(), place.x, place.z);
        }
        Danger danger = danger(level);
        if (danger == null || level.getGameTime() % LOOK_TICKS != 0) {
            return;
        }
        if (!crowds.isActive(threat.fleeing)) {
            threat.fleeing = crowds.flee(level, refuges(threat.whirlwind), MAP, SPEED);
            if (threat.fleeing == null) {
                return;
            }
        }
        for (Villager villager : near(level, danger)) {
            // Being indoors is safe, and so is anybody who is on the way there.
            if (!crowds.isWalking(villager) && !errands.isHiding(villager) && level.canSeeSky(villager.blockPosition())) {
                errands.cancel(villager);
                if (villager.isSleeping()) {
                    villager.stopSleeping();
                }
                threat.fleeing.add(villager);
                if (villager.getRandom().nextInt(12) == 0) {
                    bubbles.say(villager, CRIES[villager.getRandom().nextInt(CRIES.length)]);
                }
            }
        }
    }

    private static List<Villager> near(ServerLevel level, Danger danger) {
        double[] at = danger.places();
        AABB box = new AABB(at[0], level.getMinY(), at[1], at[0], level.getMaxY(), at[1]);
        for (int i = 2; i < at.length; i += 2) {
            box = box.minmax(new AABB(at[i], level.getMinY(), at[i + 1], at[i], level.getMaxY(), at[i + 1]));
        }
        return level.getEntitiesOfClass(Villager.class, box.inflate(FEAR, 0, FEAR),
                v -> v.isAlive() && danger.distance(v.getX(), v.getZ()) < FEAR);
    }

    /** The middle first. */
    private static List<BlockPos> refuges(Whirlwind whirlwind) {
        List<BlockPos> all = new ArrayList<>();
        all.add(BlockPos.containing(whirlwind.x(), 0, whirlwind.z()));
        for (int i = 0; i < PLACES_OUTSIDE; i++) {
            double angle = i * 2 * Math.PI / PLACES_OUTSIDE;
            all.add(new BlockPos(Mth.floor(whirlwind.x() + OUTSIDE * Math.cos(angle)), 0,
                    Mth.floor(whirlwind.z() + OUTSIDE * Math.sin(angle))));
        }
        return all;
    }
}
