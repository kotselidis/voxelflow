package io.github.kotselidis.voxelflow.hands;

import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/** Tries hands without the game. */
public final class SampleHands {
    private static final int TIMES = 200;

    private SampleHands() {
    }

    static void main(String[] args) throws Exception {
        if (args.length > 0) {
            time(ImageIO.read(new File(args[0])));
            return;
        }
        AtomicInteger pictures = new AtomicInteger();
        HandWatch watch = new HandWatch(view -> {
            pictures.incrementAndGet();
            Gestures.State s = view.state();
            String text = String.format(Locale.ROOT, "%d hands, %s at %.2f %.2f, spread %.2f %s", view.hands().size(),
                    s.holds() ? "holding" : s.aims() ? "pointing" : "nothing", s.x(), s.y(), s.spread(), s.event() == Gestures.Event.NONE ? "" : s.event());
            if (s.event() != Gestures.Event.NONE) {
                System.out.println(text);
            }
            return text;
        });
        System.out.println("Open " + watch.address() + " and press Ctrl+C to stop");
        if (!Boolean.getBoolean("voxelflow.quiet") && Desktop.isDesktopSupported()) {
            Desktop.getDesktop().browse(watch.address());
        }
        while (true) {
            Thread.sleep(2000);
            System.out.printf(Locale.ROOT, "%d pictures a second, %.1f ms for the latest%n", pictures.getAndSet(0) / 2, watch.millis());
        }
    }

    private static void time(BufferedImage picture) throws Exception {
        int width = picture.getWidth();
        int height = picture.getHeight();
        byte[] rgb = new byte[3 * width * height];
        for (int i = 0; i < width * height; i++) {
            int dot = picture.getRGB(i % width, i / width);
            rgb[3 * i] = (byte) (dot >> 16);
            rgb[3 * i + 1] = (byte) (dot >> 8);
            rgb[3 * i + 2] = (byte) dot;
        }
        HandNetworks networks = HandNetworks.get();
        long start = System.nanoTime();
        try (HandFinder finder = new HandFinder(networks.palms(), networks.points())) {
            System.out.printf(Locale.ROOT, "Ready after %.0f ms%n", (System.nanoTime() - start) / 1e6);
            double[] millis = new double[TIMES];
            List<Hand> hands = List.of();
            for (int i = 0; i < TIMES; i++) {
                start = System.nanoTime();
                hands = finder.find(rgb, width, height);
                millis[i] = (System.nanoTime() - start) / 1e6;
            }
            Arrays.sort(millis);
            System.out.printf(Locale.ROOT, "%d hands; median %.1f ms, 99 of 100 below %.1f ms%n", hands.size(), millis[TIMES / 2], millis[TIMES * 99 / 100]);
            for (Hand hand : hands) {
                System.out.printf(Locale.ROOT, "sure %.2f, %d fingers up, pinching %b, index finger at %.0f %.0f%n", hand.sure(), hand.stretched(),
                        hand.isPinching(false), hand.x(Hand.INDEX_TIP), hand.y(Hand.INDEX_TIP));
            }
        }
    }
}
