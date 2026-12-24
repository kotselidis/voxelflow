package io.github.kotselidis.voxelflow.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.dialogue.Persona;
import io.github.kotselidis.voxelflow.trust.Experience;
import io.github.kotselidis.voxelflow.trust.Judgement;
import io.github.kotselidis.voxelflow.trust.Mind;
import io.github.kotselidis.voxelflow.trust.TrustTrainer;
import io.github.kotselidis.voxelflow.trust.Warning;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What each villager has learned about whom to believe. The warnings it has lived through are saved with it; with a
 * GPU, a small network of its own is trained on them in the background.
 */
public final class Trust implements AutoCloseable {
    private static final Codec<Experience> EXPERIENCE = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.STRING_CODEC.fieldOf("speaker").forGetter(e -> e.warning().speaker()),
            Codec.STRING.xmap(Trust::topic, Warning.Topic::name).fieldOf("topic").forGetter(e -> e.warning().topic()),
            Codec.BOOL.fieldOf("raining").forGetter(e -> e.warning().raining()),
            Codec.BOOL.fieldOf("dark").forGetter(e -> e.warning().dark()),
            Codec.BOOL.fieldOf("true").forGetter(Experience::wasTrue)
    ).apply(i, (speaker, topic, raining, dark, wasTrue) ->
            new Experience(new Warning(speaker, topic, raining, dark), wasTrue)));
    private static final AttachmentType<List<Experience>> EXPERIENCES = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("voxelflow", "experiences"), EXPERIENCE.listOf());

    /** Only touched by the training thread. */
    private static final class Training {
        private static final TrustTrainer TRAINER = start();

        private static TrustTrainer start() {
            GpuRuntime.start();
            // Libraries look for their services through this, which would not see inside the mod.
            Thread.currentThread().setContextClassLoader(TrustTrainer.class.getClassLoader());
            return new TrustTrainer();
        }
    }

    private final Map<UUID, Mind> minds = new ConcurrentHashMap<>();
    private final Set<Villager> pupils = new LinkedHashSet<>();
    private final ExecutorService executor;
    private volatile boolean isTraining;
    private volatile long lastTrainingMillis;

    Trust() {
        executor = GpuRuntime.isAvailable() ? Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("voxelflow-trust").daemon().factory()) : null;
    }

    /** Saved data must be registered before any world opens. */
    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Villager v && VoxelFlowMod.trust() != null && !experiences(v).isEmpty()) {
                VoxelFlowMod.trust().learn(v);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Villager v && VoxelFlowMod.trust() != null) {
                VoxelFlowMod.trust().pupils.remove(v);
                VoxelFlowMod.trust().minds.remove(v.getUUID());
            }
        });
    }

    private static Warning.Topic topic(String name) {
        for (Warning.Topic t : Warning.Topic.values()) {
            if (t.name().equals(name)) {
                return t;
            }
        }
        return Warning.Topic.OTHER;
    }

    /** The warnings this villager has lived through, oldest first. */
    public static List<Experience> experiences(Villager villager) {
        List<Experience> known = villager.getAttached(EXPERIENCES);
        return known == null ? List.of() : known;
    }

    /** How many false alarms by {@code speaker} this villager has seen since the last true one. */
    public static int falseAlarms(Villager villager, LivingEntity speaker) {
        int lies = 0;
        for (Experience e : experiences(villager)) {
            if (e.warning().speaker().equals(speaker.getUUID())) {
                lies = e.wasTrue() ? 0 : lies + 1;
            }
        }
        return lies;
    }

    /** A warning as it sounds here and now. */
    public static Warning warning(LivingEntity speaker, Warning.Topic topic) {
        return new Warning(speaker.getUUID(), topic, speaker.level().isRaining(), speaker.level().isDarkOutside());
    }

    public boolean believes(Villager villager, Warning warning) {
        return Judgement.believes(experiences(villager), isTrusting(villager), minds.get(villager.getUUID()), warning);
    }

    /** From 0, surely a lie, to 1, surely true. */
    public double belief(Villager villager, Warning warning) {
        return Judgement.belief(experiences(villager), isTrusting(villager), minds.get(villager.getUUID()), warning);
    }

    /** Whether this villager goes by its own trained network. */
    public boolean hasLearned(Villager villager) {
        return minds.containsKey(villager.getUUID());
    }

    /** The villager has seen how a warning turned out. */
    public void remember(Villager villager, Warning warning, boolean wasTrue) {
        // Attached values must not be changed in place.
        List<Experience> known = new ArrayList<>(experiences(villager));
        known.add(new Experience(warning, wasTrue));
        villager.setAttached(EXPERIENCES,
                List.copyOf(known.subList(Math.max(0, known.size() - TrustTrainer.REMEMBERED), known.size())));
        learn(villager);
    }

    /** How long the latest training took. */
    public long lastTrainingMillis() {
        return lastTrainingMillis;
    }

    private void learn(Villager villager) {
        if (executor != null) {
            pupils.add(villager);
        }
    }

    /** Sends whoever has something new to learn to the training thread, all together. */
    void tick() {
        if (pupils.isEmpty() || isTraining || executor.isShutdown()) {
            return;
        }
        List<TrustTrainer.Pupil> batch = pupils.stream().filter(v -> v.isAlive() && !v.isRemoved())
                .map(v -> new TrustTrainer.Pupil(v.getUUID(), isTrusting(v), experiences(v))).toList();
        pupils.clear();
        if (batch.isEmpty()) {
            return;
        }
        isTraining = true;
        executor.execute(() -> {
            try {
                TrustTrainer trainer = Training.TRAINER;
                long start = System.nanoTime();
                List<Mind> trained = trainer.train(batch);
                for (int i = 0; i < batch.size(); i++) {
                    minds.put(batch.get(i).id(), trained.get(i));
                }
                lastTrainingMillis = (System.nanoTime() - start) / 1_000_000;
                VoxelFlowMod.LOGGER.info("{} villagers learned whom to trust in {} ms", batch.size(), lastTrainingMillis);
                isTraining = false;
            } catch (Throwable e) {
                // Leaves isTraining set, so that nobody tries again.
                minds.clear();
                VoxelFlowMod.LOGGER.error("Villagers cannot learn whom to trust and go by simple rules", e);
            }
        });
    }

    private static boolean isTrusting(Villager villager) {
        return Persona.of(villager.getUUID(), "", "").isTrusting();
    }

    @Override
    public void close() {
        if (executor != null) {
            executor.shutdown();
        }
    }
}
