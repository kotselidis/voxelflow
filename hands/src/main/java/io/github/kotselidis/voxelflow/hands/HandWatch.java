package io.github.kotselidis.voxelflow.hands;

import io.github.kotselidis.voxelflow.GpuRuntime;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Watches the player's hands through a page in the browser, from when it is made until it is closed. */
public final class HandWatch implements AutoCloseable {
    /** Told about every picture, on the thread that looks at them. The result is shown on the page. */
    public interface Listener {
        String saw(View view);
    }

    /**
     * What the latest picture showed.
     *
     * @param width of the picture
     * @param nanos when it was seen, as {@link System#nanoTime} counts
     */
    public record View(List<Hand> hands, int width, int height, Gestures.State state, long nanos) {
        public static final View NOTHING = new View(List.of(), 1, 1, Gestures.State.NONE, 0);
    }

    /** Pictures further apart than this say nothing about how a hand moved in between. */
    private static final double LONGEST = 0.25;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("voxelflow-hands").daemon().factory());
    private final Listener listener;
    private final CameraPage page;
    private volatile String problem;
    private volatile boolean isReady;
    private volatile double millis;

    // Only touched by the thread above.
    private HandFinder finder;
    private Gestures gestures = new Gestures();
    private long before;

    public HandWatch(Listener listener) throws IOException {
        this.listener = listener;
        page = new CameraPage(new CameraPage.Eyes() {
            @Override
            public CameraPage.News news() {
                return new CameraPage.News(isReady, problem != null, problem != null ? problem
                        : isReady ? "Hold a hand up, about an arm away" : HandNetworks.areHere() ? "Getting ready…" : "Downloading two small networks, only the first time…");
            }

            @Override
            public String look(byte[] rgb, int width, int height) throws InterruptedException {
                return HandWatch.this.look(rgb, width, height);
            }
        });
        executor.execute(this::prepare);
    }

    /** The page to open. */
    public URI address() {
        return page.address();
    }

    /** What went wrong, or null. */
    public String problem() {
        return problem;
    }

    public boolean isReady() {
        return isReady;
    }

    /** How long the latest picture took to look at. */
    public double millis() {
        return millis;
    }

    private void prepare() {
        try {
            if (!GpuRuntime.isAvailable()) {
                problem = "Finding hands needs TornadoVM, which is not there";
                return;
            }
            HandNetworks networks = HandNetworks.get();
            finder = new HandFinder(networks.palms(), networks.points());
            isReady = true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception | LinkageError e) {
            problem = "Your hands cannot be found: " + e.getMessage();
            System.getLogger("voxelflow").log(System.Logger.Level.ERROR, "Could not prepare to find hands", e);
        }
    }

    private String look(byte[] rgb, int width, int height) throws InterruptedException {
        try {
            return executor.submit(() -> {
                if (finder == null) {
                    return "Getting ready…";
                }
                long start = System.nanoTime();
                List<Hand> hands = finder.find(rgb, width, height);
                long now = System.nanoTime();
                millis = (now - start) / 1e6;
                Gestures.State state = gestures.step(hands, width, height, Math.min(LONGEST, (now - before) / 1e9));
                before = now;
                return listener.saw(new View(hands, width, height, state, now));
            }).get();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    /** Also ends the page, which then lets go of the camera. */
    @Override
    public void close() {
        page.close();
        executor.execute(() -> {
            isReady = false;
            if (finder != null) {
                finder.close();
                finder = null;
            }
        });
        executor.shutdown();
    }
}
