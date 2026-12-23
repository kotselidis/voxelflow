package io.github.kotselidis.voxelflow.trust;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.trust.Warning.Topic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/** Players with a habit warn a village again and again. How often does each villager judge rightly? */
public final class TrustEvaluation {
    private static final int VILLAGERS = 64;
    private static final int ROUNDS = 12;

    private TrustEvaluation() {
    }

    public static void main(String[] args) {
        System.out.println("Backend: " + (GpuRuntime.isAvailable() ? GpuRuntime.start() : "none"));
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 1;
        UUID honest = new UUID(seed, 1);
        UUID liar = new UUID(seed, 2);
        Map<String, Predicate<Warning>> habits = new LinkedHashMap<>();
        habits.put("always honest", w -> true);
        habits.put("always lying", w -> false);
        habits.put("one honest, one liar", w -> w.speaker().equals(honest));
        habits.put("lies about storms only", w -> w.topic() != Topic.STORM);
        habits.put("honest only in the rain", Warning::raining);
        TrustTrainer trainer = new TrustTrainer();
        System.out.printf("%-26s %8s %8s   (after the first %d of %d warnings)%n", "habit", "rules", "learned", 4, ROUNDS);
        habits.forEach((name, truth) -> {
            Random random = new Random(seed * 1000);
            List<List<Experience>> known = new ArrayList<>();
            for (int v = 0; v < VILLAGERS; v++) {
                known.add(new ArrayList<>());
            }
            int[] right = new int[2];
            int total = 0;
            for (int round = 0; round < ROUNDS; round++) {
                List<TrustTrainer.Pupil> pupils = new ArrayList<>();
                for (int v = 0; v < VILLAGERS; v++) {
                    pupils.add(new TrustTrainer.Pupil(new UUID(seed, 100 + v), false, List.copyOf(known.get(v))));
                }
                List<Mind> minds = trainer.train(pupils);
                for (int v = 0; v < VILLAGERS; v++) {
                    Warning w = new Warning(name.startsWith("one") && random.nextBoolean() ? honest : liar,
                            random.nextBoolean() ? Topic.STORM : Topic.MONSTER, random.nextBoolean(), random.nextBoolean());
                    boolean isTrue = truth.test(w);
                    if (round >= 4) {
                        total++;
                        right[0] += Judgement.believes(known.get(v), false, null, w) == isTrue ? 1 : 0;
                        right[1] += Judgement.believes(known.get(v), false, minds.get(v), w) == isTrue ? 1 : 0;
                    }
                    known.get(v).add(new Experience(w, isTrue));
                }
            }
            System.out.printf("%-26s %7d%% %7d%%%n", name, 100 * right[0] / total, 100 * right[1] / total);
        });

        // One lie under a clear sky, then different warnings.
        Warning lie = new Warning(liar, Topic.STORM, false, false);
        for (boolean trusting : new boolean[]{false, true}) {
            for (int lies = 0; lies <= 2; lies++) {
                List<Experience> known = new ArrayList<>();
                for (int i = 0; i < lies; i++) {
                    known.add(new Experience(lie, false));
                }
                List<TrustTrainer.Pupil> pupils = new ArrayList<>();
                for (int v = 0; v < VILLAGERS; v++) {
                    pupils.add(new TrustTrainer.Pupil(new UUID(seed, 100 + v), trusting, known));
                }
                List<Mind> minds = trainer.train(pupils);
                Function<Warning, Long> believers = w -> minds.stream().filter(m -> m.belief(w) >= 0.5).count() * 100 / VILLAGERS;
                System.out.printf("%s, %d lies: same again %d%%, from someone else %d%%, monsters instead %d%% believe it%n",
                        trusting ? "trusting" : "ordinary", lies, believers.apply(lie),
                        believers.apply(new Warning(honest, Topic.STORM, false, false)),
                        believers.apply(new Warning(liar, Topic.MONSTER, false, false)));
            }
        }
        List<TrustTrainer.Pupil> pupils = new ArrayList<>();
        for (int v = 0; v < VILLAGERS; v++) {
            pupils.add(new TrustTrainer.Pupil(new UUID(seed, v), false, List.of(new Experience(lie, false))));
        }
        for (int i = 0; i < 3; i++) {
            long start = System.nanoTime();
            trainer.train(pupils);
            System.out.printf("Training %d minds: %.0f ms%n", VILLAGERS, (System.nanoTime() - start) / 1e6);
        }
    }
}
