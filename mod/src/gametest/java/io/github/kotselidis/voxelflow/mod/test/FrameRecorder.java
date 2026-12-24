package io.github.kotselidis.voxelflow.mod.test;

import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/** Records what the game draws to a video file through ffmpeg, in real time. */
public final class FrameRecorder implements AutoCloseable {
    static final int FPS = 60;
    private static final int WAITING_FRAMES = 30;

    private record Frame(long slot, int width, int height, byte[] pixels) {
    }

    private static volatile FrameRecorder current;

    private final Path file;
    private final BlockingQueue<Frame> frames = new ArrayBlockingQueue<>(WAITING_FRAMES);
    private volatile long start = System.nanoTime();
    /** When filming was interrupted, or 0. */
    private volatile long heldAt;
    private final Thread writer;
    private long nextSlot;
    private volatile long missed;
    private volatile Throwable failure;

    FrameRecorder(Path file) {
        this.file = file;
        writer = Thread.ofPlatform().name("recorder").start(this::write);
        current = this;
    }

    /** Called on the render thread. */
    public static void frameFinished(GameRenderer renderer) {
        FrameRecorder recorder = current;
        if (recorder != null) {
            recorder.grab(renderer);
        }
    }

    double seconds() {
        return ((heldAt != 0 ? heldAt : System.nanoTime()) - start) / 1e9;
    }

    boolean isHeld() {
        return heldAt != 0;
    }

    /** Leaves out everything until {@link #resume}. */
    void hold() {
        heldAt = System.nanoTime();
    }

    void resume() {
        start += System.nanoTime() - heldAt;
        heldAt = 0;
    }

    private void grab(GameRenderer renderer) {
        if (heldAt != 0) {
            return;
        }
        long slot = (System.nanoTime() - start) * FPS / 1_000_000_000L;
        if (slot < nextSlot) {
            return;
        }
        nextSlot = slot + 1;
        Screenshot.takeScreenshot(renderer.mainRenderTarget(), image -> {
            try (image) {
                ByteBuffer bytes = image.getPixelBytes();
                byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
                bytes.get(0, pixels);
                if (!frames.offer(new Frame(slot, image.getWidth(), image.getHeight(), pixels))) {
                    missed++;
                }
            }
        });
    }

    private void write() {
        Process ffmpeg = null;
        try {
            Frame last = frames.take();
            int width = last.width;
            int height = last.height;
            Files.createDirectories(file.toAbsolutePath().getParent());
            ffmpeg = new ProcessBuilder(List.of("ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo",
                    "-pix_fmt", "rgba", "-s", width + "x" + height, "-r", "" + FPS, "-i", "-",
                    "-vf", "crop=trunc(iw/2)*2:trunc(ih/2)*2", "-c:v", "libx264", "-preset", "veryfast", "-crf", "16",
                    "-pix_fmt", "yuv420p", "-movflags", "+faststart", file.toString()))
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
            try (OutputStream out = ffmpeg.getOutputStream()) {
                long slot = 0;
                while (last.pixels.length > 0) {
                    Frame next = frames.take();
                    // Repeats a frame where the game was too slow, so that the video keeps its pace.
                    for (long end = next.pixels.length > 0 ? next.slot : slot + 1; slot < end; slot++) {
                        out.write(last.pixels);
                    }
                    if (next.pixels.length > 0 && (next.width != width || next.height != height)) {
                        throw new IOException("The window changed size");
                    }
                    last = next;
                }
            }
            if (ffmpeg.waitFor() != 0) {
                throw new IOException("ffmpeg failed");
            }
        } catch (IOException | InterruptedException e) {
            failure = e;
            current = null;
            if (ffmpeg != null) {
                ffmpeg.destroy();
            }
        }
    }

    /** Waits for the file to be complete. Must not be called on the render thread. */
    @Override
    public void close() {
        current = null;
        try {
            // Lets frames that are still on their way from the GPU arrive.
            Thread.sleep(500);
            while (writer.isAlive() && !frames.offer(new Frame(0, 0, 0, new byte[0]))) {
                Thread.sleep(10);
            }
            writer.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (failure != null) {
            throw new UncheckedIOException(new IOException("Could not record " + file, failure));
        }
        ClientScene.LOGGER.info("Recorded {} ({} frames missed)", file, missed);
    }
}
