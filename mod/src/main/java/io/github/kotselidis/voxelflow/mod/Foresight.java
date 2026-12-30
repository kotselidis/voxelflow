package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.forecast.Forecaster;
import io.github.kotselidis.voxelflow.forecast.Track;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Where villagers expect a whirlwind to be, going only by where they have seen it. With a GPU, a network learns its
 * ways on a thread of its own while they watch, and remembers them for the next one. Every player who steers has ways
 * of their own, and so a network of their own. Its forecasts count as long as
 * they are better than the simple guess that the whirlwind keeps turning as it does now. All methods run on the server
 * thread.
 */
public final class Foresight {
    static final int TICKS = 20 / Forecaster.STEPS_PER_SECOND;
    /** How many seconds ahead villagers look. */
    static final int AHEAD = 3;
    private static final int ROUNDS = 10;
    /** How much a new miss changes the usual one. */
    private static final double SHARE = 0.08;
    private static final UUID NOBODY = new UUID(0, 0);
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("voxelflow-forecast").daemon().factory());

    /** Only touched by the worker. */
    private static final class Learning {
        private static final int REMEMBERED = 4;
        /** By who steers; the ones used last come last. */
        private static final LinkedHashMap<UUID, Forecaster> FORECASTERS = new LinkedHashMap<>(8, 0.75f, true);

        static {
            GpuRuntime.start();
            // Libraries look for their services through this, which would not see inside the mod.
            Thread.currentThread().setContextClassLoader(Forecaster.class.getClassLoader());
        }

        static Forecaster of(UUID pilot) {
            Forecaster forecaster = FORECASTERS.computeIfAbsent(pilot, id -> new Forecaster());
            if (FORECASTERS.size() > REMEMBERED) {
                FORECASTERS.pollFirstEntry();
            }
            return forecaster;
        }
    }

    /** Places after each second from {@code tick} on, as x and z in turns; {@code learned} is null when there are none. */
    private record Guess(long tick, double[] simple, double[] learned) {
    }

    /** Whose ways these are. */
    private final UUID pilot;
    // Only touched by the worker.
    private final Track track = new Track();
    private volatile boolean broken = !GpuRuntime.isAvailable();

    private final AtomicInteger waiting = new AtomicInteger();
    private volatile Guess latest;
    private final Deque<Guess> open = new ArrayDeque<>();
    private double simpleMiss = Double.NaN;
    private double learnedMiss = Double.NaN;

    /** @param pilot who steers the whirlwind, or null when it wanders by itself */
    Foresight(UUID pilot) {
        this.pilot = pilot == null ? NOBODY : pilot;
    }

    /** Sees the whirlwind here; called every {@link #TICKS}. */
    void look(long tick, double x, double z) {
        Guess guess = latest;
        if (guess != null && (guess.learned != null || broken) && (open.isEmpty() || open.getLast().tick < guess.tick)) {
            open.add(guess);
        }
        while (!open.isEmpty() && open.getFirst().tick + 20 * AHEAD <= tick) {
            Guess due = open.removeFirst();
            // Both are judged by the same moments.
            if (due.tick + 20 * AHEAD == tick) {
                simpleMiss = usual(simpleMiss, miss(due.simple, x, z));
                if (due.learned != null) {
                    learnedMiss = usual(learnedMiss, miss(due.learned, x, z));
                }
            }
        }
        waiting.incrementAndGet();
        WORKER.execute(() -> think(tick, x, z));
    }

    private static double miss(double[] places, double x, double z) {
        return Math.hypot(places[2 * AHEAD - 2] - x, places[2 * AHEAD - 1] - z);
    }

    private static double usual(double before, double now) {
        return Double.isNaN(before) ? now : before + SHARE * (now - before);
    }

    private void think(long tick, double x, double z) {
        boolean first = track.size() == 0;
        track.add(x, z);
        if (waiting.decrementAndGet() > 0) {
            // Something newer has been seen already.
            if (first) {
                watch();
            }
            return;
        }
        if (first) {
            watch();
        }
        double[] simple = new double[2 * AHEAD];
        for (int s = 0; s < AHEAD; s++) {
            double[] place = track.turningOn((s + 1) * Forecaster.STEPS_PER_SECOND);
            simple[2 * s] = place[0];
            simple[2 * s + 1] = place[1];
        }
        latest = new Guess(tick, simple, learn());
    }

    private void watch() {
        attempt(() -> {
            Learning.of(pilot).watch(track);
            return null;
        });
    }

    private double[] learn() {
        return attempt(() -> {
            if (track.size() % 2 == 0) {
                Learning.of(pilot).learn(ROUNDS);
            }
            return Learning.of(pilot).forecast(track);
        });
    }

    /** Villagers can do without the network if it fails. */
    private double[] attempt(Supplier<double[]> work) {
        if (broken) {
            return null;
        }
        try {
            return work.get();
        } catch (RuntimeException | LinkageError e) {
            VoxelFlowMod.LOGGER.error("The whirlwind's way cannot be learned", e);
            broken = true;
            return null;
        }
    }

    /** Where it is, and where it is expected soon, as x and z in turns. */
    double[] places(long tick, double x, double z) {
        double[] all = new double[2 * (AHEAD + 1)];
        all[0] = x;
        all[1] = z;
        int n = 1;
        Guess guess = latest;
        if (guess != null) {
            double[] expected = guess.learned != null && isLearnedBetter() ? guess.learned : guess.simple;
            for (int s = 0; s < AHEAD; s++) {
                if (guess.tick + 20 * (s + 1) > tick) {
                    all[2 * n] = expected[2 * s];
                    all[2 * n + 1] = expected[2 * s + 1];
                    n++;
                }
            }
        }
        return Arrays.copyOf(all, 2 * n);
    }

    public boolean isLearnedBetter() {
        return learnedMiss < simpleMiss;
    }

    /** By how many blocks villagers are usually wrong after {@link #AHEAD} seconds; NaN while unknown. */
    double miss() {
        return isLearnedBetter() ? learnedMiss : simpleMiss;
    }

    /** By how many blocks the simple guess is usually off after {@link #AHEAD} seconds; NaN while unknown. */
    public double simpleMiss() {
        return simpleMiss;
    }

    /** The same for the network. */
    public double learnedMiss() {
        return learnedMiss;
    }
}
