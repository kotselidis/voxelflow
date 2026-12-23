package io.github.kotselidis.voxelflow.mod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Something villagers pass on to each other by word of mouth until the whole village has reacted. */
final class News {
    private static final double EARSHOT = 7;
    private static final int MIN_DELAY = 6;
    private static final int EXTRA_DELAY = 14;
    private static final int NOTICING_DELAY = 40;
    /** One villager in this many says something out loud. */
    private static final int TALKERS = 3;

    private final ServerLevel level;
    private final Villager source;
    private final List<Villager> unaware;
    private final Map<Villager, Long> hearing = new HashMap<>();
    private final Function<Villager, String> reaction;
    private final SpeechBubbles bubbles;

    /** @param reaction makes a villager act on the news and returns what it would say, or an empty string */
    News(Villager source, List<Villager> village, Function<Villager, String> reaction, SpeechBubbles bubbles) {
        this.level = (ServerLevel) source.level();
        this.source = source;
        this.unaware = new ArrayList<>(village);
        this.reaction = reaction;
        this.bubbles = bubbles;
        unaware.remove(source);
        reaction.apply(source);
        tellNeighbours(source);
    }

    /** For something everyone can see for themselves: nobody waits to be told. */
    void isPlainToSee() {
        for (Villager v : unaware) {
            hearing.put(v, level.getGameTime() + MIN_DELAY + v.getRandom().nextInt(NOTICING_DELAY));
        }
        unaware.clear();
    }

    ServerLevel level() {
        return level;
    }

    /** Returns false once everyone knows. */
    boolean tick() {
        unaware.removeIf(v -> !v.isAlive() || v.isRemoved());
        long now = level.getGameTime();
        List<Villager> heard = hearing.entrySet().stream()
                .filter(e -> e.getValue() <= now).map(Map.Entry::getKey).toList();
        for (Villager v : heard) {
            hearing.remove(v);
            if (v.isAlive() && !v.isRemoved()) {
                String line = reaction.apply(v);
                if (!line.isEmpty() && v.getRandom().nextInt(TALKERS) == 0) {
                    bubbles.say(v, line);
                }
                tellNeighbours(v);
            }
        }
        if (hearing.isEmpty() && !unaware.isEmpty()) {
            // Nobody left within earshot, so someone runs over to the next house.
            Villager next = unaware.stream()
                    .min(Comparator.comparingDouble(v -> v.distanceToSqr(source))).orElseThrow();
            unaware.remove(next);
            hearing.put(next, now + MIN_DELAY + EXTRA_DELAY);
        }
        return !hearing.isEmpty() || !unaware.isEmpty();
    }

    private void tellNeighbours(Villager teller) {
        unaware.removeIf(v -> {
            if (v.distanceToSqr(teller) > EARSHOT * EARSHOT) {
                return false;
            }
            hearing.put(v, level.getGameTime() + MIN_DELAY + v.getRandom().nextInt(EXTRA_DELAY));
            return true;
        });
    }
}
