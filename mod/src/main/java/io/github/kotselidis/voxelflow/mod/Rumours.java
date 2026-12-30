package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.dialogue.Gossip;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Stories that go from villager to villager and grow on the way. The last one brings the story back to whoever
 * started it. All methods run on the server thread.
 */
public final class Rumours {
    /** One villager's version; {@code step} is 0 for the first. */
    public record Telling(Villager teller, LivingEntity listener, int step, String text) {
    }

    private static final double REACH = 32;
    /** Talks from where it is when it cannot get there in time. */
    private static final int PATIENCE = 20 * 12;
    private static final int THINKING_TIME = 20 * 20;

    private static final class Rumour {
        private final VillagerDialogue dialogue;
        private final LivingEntity origin;
        private final Set<Villager> told = new HashSet<>();
        private Villager teller;
        private LivingEntity listener;
        private int step;
        private String story;
        private CompletableFuture<String> version;
        private boolean arrived;
        private long since;
        /** When the listener has taken it in, or 0 while the teller is still on its way. */
        private long heardAt;

        Rumour(VillagerDialogue dialogue, LivingEntity origin, String story) {
            this.dialogue = dialogue;
            this.origin = origin;
            this.story = story;
        }
    }

    private final List<Rumour> rumours = new ArrayList<>();
    private final Errands errands;
    private final SpeechBubbles bubbles;
    private Consumer<Telling> onTelling = telling -> { };

    Rumours(Errands errands, SpeechBubbles bubbles) {
        this.errands = errands;
        this.bubbles = bubbles;
    }

    /** {@code action} runs on the server thread whenever someone passes a story on. */
    public void onTelling(Consumer<Telling> action) {
        onTelling = action;
    }

    /** A new story replaces any that {@code origin} has started before. */
    public void start(VillagerDialogue dialogue, LivingEntity origin, Villager first, String story) {
        rumours.removeIf(r -> r.origin == origin);
        Rumour rumour = new Rumour(dialogue, origin, story);
        rumours.add(rumour);
        errands.listen(first, origin);
        pass(rumour, first);
    }

    /** Makes {@code teller} think up its version while it walks over to the next listener. */
    private void pass(Rumour r, Villager teller) {
        r.teller = teller;
        r.told.add(teller);
        r.listener = r.step >= Gossip.RETELLINGS - 1 ? r.origin : next(r);
        r.version = null;
        r.arrived = false;
        r.heardAt = 0;
        r.since = teller.level().getGameTime();
        errands.visit(teller, r.listener, PATIENCE + THINKING_TIME, () -> r.arrived = true);
    }

    private LivingEntity next(Rumour r) {
        AABB near = r.teller.getBoundingBox().inflate(REACH);
        return r.teller.level().getEntitiesOfClass(Villager.class, near,
                        v -> v != r.origin && v.isAlive() && !v.isSleeping() && !v.isNoAi() && !r.told.contains(v) && !errands.isHiding(v)).stream()
                .min(Comparator.comparingDouble(v -> v.distanceToSqr(r.teller))).map(v -> (LivingEntity) v).orElse(r.origin);
    }

    void stop(ServerLevel level) {
        rumours.removeIf(r -> r.teller.level() == level);
    }

    void tick(ServerLevel level) {
        rumours.removeIf(r -> r.teller.level() == level && !advance(r, level.getGameTime()));
    }

    /** Returns false when the story has come to an end. */
    private boolean advance(Rumour r, long now) {
        if (!r.teller.isAlive() || r.teller.isRemoved() || !r.listener.isAlive() || r.listener.isRemoved()
                || r.listener.level() != r.teller.level() || errands.isHiding(r.teller)) {
            return false;
        }
        if (r.heardAt != 0) {
            if (now < r.heardAt) {
                return true;
            }
            if (r.listener == r.origin || !(r.listener instanceof Villager next)) {
                return false;
            }
            r.step++;
            pass(r, next);
            return true;
        }
        if (r.version == null) {
            // Null again while the model has too much to do.
            r.version = r.dialogue.retell(r.teller, r.step, r.story);
        }
        if (r.listener instanceof Villager v && r.teller.distanceToSqr(v) < 36) {
            errands.listen(v, r.teller);
        }
        boolean isReady = r.version != null && r.version.isDone();
        if (!isReady || !r.arrived && now < r.since + PATIENCE) {
            return now < r.since + PATIENCE + THINKING_TIME;
        }
        if (r.version.isCompletedExceptionally()) {
            VoxelFlowMod.LOGGER.error("A story got lost", r.version.exceptionNow());
            return false;
        }
        r.story = r.version.join();
        bubbles.say(r.teller, r.story);
        VillagerDialogue.say(r.teller, "<" + Names.of(r.teller) + "> " + r.story);
        r.heardAt = now + SpeechBubbles.readingTicks(r.story) * 2L / 3;
        if (r.listener instanceof Villager v) {
            Mood.feel(v, Mood.SURPRISED, 100);
        }
        onTelling.accept(new Telling(r.teller, r.listener, r.step, r.story));
        return true;
    }
}
