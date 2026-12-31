package io.github.kotselidis.voxelflow.hands;

import java.util.Comparator;
import java.util.List;

/**
 * What hands want: an index finger points, thumb and index finger take hold of something and let it go, a second open
 * hand makes it wider, and a fist is a sign of its own. The picture is a mirror.
 */
public final class Gestures {
    /** What happened with the latest picture. */
    public enum Event { NONE, GRABBED, RELEASED, LOST, FIST }

    /**
     * @param aims   whether {@code x} and {@code y} say anything
     * @param x      from 0 at the left of the screen to 1. A hand reaches the edges before it leaves the picture
     * @param holds  whether two fingers hold something
     * @param spread how much wider the second hand has made it, 1 for not at all
     */
    public record State(boolean aims, double x, double y, boolean holds, double spread, Event event) {
        public static final State NONE = new State(false, 0.5, 0.5, false, 1, Event.NONE);
    }

    /** The share of the picture that stands for the whole screen. */
    public static final double REACH = 0.72;
    private static final double GRAB_SECONDS = 0.07;
    private static final double RELEASE_SECONDS = 0.13;
    /** A hand that is not found for a moment does not let go. */
    private static final double LOST_SECONDS = 0.7;
    private static final double FIST_SECONDS = 0.35;
    private static final double AWAY_SECONDS = 0.5;
    private static final double FOLLOW = 16;
    private static final double SPREAD_LEAST = 0.6;
    private static final double SPREAD_MOST = 2;

    private double x;
    private double y;
    private boolean aims;
    private boolean holds;
    private double touching;
    private double open;
    private double missing;
    private double spread = 1;
    private double spreadBefore = 1;
    /** How far the second hand was away when it came, or 0 without one. */
    private double apart;
    private double fist;
    private double noFist = AWAY_SECONDS;
    /** Only a hand that has been open can make a fist. */
    private boolean armed;

    /** Where a dot of the picture is on the screen, from 0 to 1 and beyond. */
    public static double onScreen(double at, double size) {
        return (at / size - 0.5) / REACH + 0.5;
    }

    /** @param seconds since the last picture */
    public State step(List<Hand> hands, double width, double height, double seconds) {
        Event event = Event.NONE;
        Hand grip = hands.stream().filter(h -> h.isPinching(holds)).min(Comparator.comparingDouble(h -> away(h, width, height))).orElse(null);
        if (holds) {
            if (grip != null && away(grip, width, height) < 0.6) {
                open = 0;
                missing = 0;
                follow(grip, true, width, height, seconds);
                widen(hands, grip, width, seconds);
            } else if (hands.stream().anyMatch(h -> !h.isFist() && away(h, width, height) < 0.35)) {
                open += seconds;
            } else {
                // A hand that closes has not let go, so nothing is built.
                missing += seconds;
            }
            if (open > RELEASE_SECONDS || missing > LOST_SECONDS) {
                event = open > RELEASE_SECONDS ? Event.RELEASED : Event.LOST;
                holds = false;
                touching = 0;
            }
        } else {
            Hand pointing = grip != null ? grip : hands.stream().filter(Hand::isPointing)
                    .min(Comparator.comparingDouble(h -> aims ? away(h, width, height) : 0)).orElse(null);
            if (pointing != null) {
                missing = 0;
                follow(pointing, grip != null, width, height, seconds);
            } else {
                missing += seconds;
                aims &= missing < RELEASE_SECONDS;
            }
            touching = grip != null ? touching + seconds : 0;
            if (touching > GRAB_SECONDS) {
                holds = true;
                open = 0;
                missing = 0;
                spread = 1;
                spreadBefore = 1;
                apart = 0;
                event = Event.GRABBED;
            }
        }
        if (isFist(hands, seconds) && event == Event.NONE) {
            event = Event.FIST;
        }
        return new State(aims, x, y, holds, spread, event);
    }

    private boolean isFist(List<Hand> hands, double seconds) {
        boolean now = !holds && hands.stream().anyMatch(Hand::isFist);
        noFist = now ? 0 : noFist + seconds;
        fist = now ? fist + seconds : 0;
        armed |= noFist > AWAY_SECONDS && hands.stream().anyMatch(h -> h.stretched() >= 3);
        boolean made = armed && fist > FIST_SECONDS;
        armed &= !made;
        return made;
    }

    private void follow(Hand hand, boolean isPinch, double width, double height, double seconds) {
        double toX = onScreen(atX(hand, isPinch), width);
        double toY = onScreen(atY(hand, isPinch), height);
        // Never quite still, but no jump either when it goes far.
        double share = aims ? 1 - Math.exp(-FOLLOW * seconds) : 1;
        x += (toX - x) * share;
        y += (toY - y) * share;
        aims = true;
    }

    /** The finger tip, or the middle of the two that touch. */
    private static double atX(Hand hand, boolean isPinch) {
        return isPinch ? (hand.x(Hand.THUMB_TIP) + hand.x(Hand.INDEX_TIP)) / 2 : hand.x(Hand.INDEX_TIP);
    }

    private static double atY(Hand hand, boolean isPinch) {
        return isPinch ? (hand.y(Hand.THUMB_TIP) + hand.y(Hand.INDEX_TIP)) / 2 : hand.y(Hand.INDEX_TIP);
    }

    private double away(Hand hand, double width, double height) {
        return Math.hypot(onScreen(atX(hand, false), width) - x, onScreen(atY(hand, false), height) - y);
    }

    private void widen(List<Hand> hands, Hand grip, double width, double seconds) {
        Hand other = hands.stream().filter(h -> h != grip && h.stretched() >= 3).findFirst().orElse(null);
        if (other == null) {
            apart = 0;
            spreadBefore = spread;
            return;
        }
        double now = Math.max(0.05, Math.hypot(other.x(Hand.PALM) - grip.x(Hand.PALM), other.y(Hand.PALM) - grip.y(Hand.PALM)) / width);
        if (apart == 0) {
            apart = now;
        }
        double to = Math.clamp(spreadBefore * now / apart, SPREAD_LEAST, SPREAD_MOST);
        spread += (to - spread) * (1 - Math.exp(-FOLLOW * seconds));
    }
}
