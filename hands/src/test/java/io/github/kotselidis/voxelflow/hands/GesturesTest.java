package io.github.kotselidis.voxelflow.hands;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GesturesTest {
    private static final double SIZE = 80;
    private static final double STEP = 1 / 30.0;

    private final Gestures gestures = new Gestures();
    private final List<Gestures.Event> events = new ArrayList<>();

    private Gestures.State show(double seconds, Hand... hands) {
        Gestures.State state = null;
        for (double t = 0; t < seconds; t += STEP) {
            state = gestures.step(List.of(hands), 640, 360, STEP);
            if (state.event() != Gestures.Event.NONE) {
                events.add(state.event());
            }
        }
        return state;
    }

    @Test
    void aFingerPointsAtTheScreen() {
        Gestures.State state = show(1, Poses.pointing(320, 180, SIZE));
        assertTrue(state.aims());
        assertFalse(state.holds());
        assertEquals(0.5, state.x(), 0.01);
        assertEquals(0.5, state.y(), 0.01);
        assertTrue(show(1, Poses.pointing(120, 60, SIZE)).x() < 0.1, "the edge can be reached before the hand leaves the picture");
        assertFalse(show(1).aims());
    }

    @Test
    void aPinchHoldsUntilItOpens() {
        show(0.5, Poses.pointing(320, 250, SIZE));
        assertTrue(show(0.3, Poses.pinching(320, 250, SIZE)).holds());
        double low = show(0.5, Poses.pinching(320, 250, SIZE)).y();
        double high = show(0.5, Poses.pinching(320, 150, SIZE)).y();
        assertTrue(high < low - 0.3);
        Gestures.State after = show(0.5, Poses.open(320, 150, SIZE));
        assertFalse(after.holds());
        assertEquals(List.of(Gestures.Event.GRABBED, Gestures.Event.RELEASED), events);
    }

    @Test
    void openingTheFingersDoesNotMoveWhatTheyHeld() {
        show(1, Poses.pinching(320, 150, SIZE));
        for (int i = 0; i < 20; i++) {
            Gestures.State state = gestures.step(List.of(Poses.open(300, 110, SIZE)), 640, 360, STEP);
            if (state.event() == Gestures.Event.RELEASED) {
                assertEquals(Gestures.onScreen(150, 360), state.y(), 0.01);
                return;
            }
        }
        throw new AssertionError("still held");
    }

    @Test
    void aHandThatIsNotFoundForAMomentDoesNotLetGo() {
        show(1, Poses.pinching(320, 150, SIZE));
        assertTrue(show(0.4).holds());
        assertTrue(show(0.4, Poses.pinching(320, 150, SIZE)).holds());
        assertFalse(show(1).holds());
        assertEquals(List.of(Gestures.Event.GRABBED, Gestures.Event.LOST), events);
    }

    @Test
    void closingTheHandDoesNotLetGo() {
        show(1, Poses.open(320, 150, SIZE));
        show(0.5, Poses.pinching(320, 150, SIZE));
        show(2, Poses.fist(320, 150, SIZE));
        assertEquals(List.of(Gestures.Event.GRABBED, Gestures.Event.LOST, Gestures.Event.FIST), events);
    }

    @Test
    void fingersThatNearlyTouchPinch() {
        assertTrue(Poses.nearlyPinching(320, 150, SIZE, 0.33).isPinching(false));
        assertFalse(Poses.nearlyPinching(320, 150, SIZE, 0.45).isPinching(false));
        assertTrue(Poses.nearlyPinching(320, 150, SIZE, 0.45).isPinching(true), "it takes more to let go");
        assertFalse(Poses.nearlyPinching(320, 150, SIZE, 0.65).isPinching(true));
        assertFalse(Poses.pointing(320, 150, SIZE).isPinching(false));
        assertFalse(Poses.open(320, 150, SIZE).isPinching(true));
        assertFalse(Poses.fist(320, 150, SIZE).isPinching(false));
    }

    @Test
    void aSecondHandMakesItWider() {
        show(1, Poses.pinching(200, 200, SIZE));
        assertEquals(1, show(0.5, Poses.pinching(200, 200, SIZE), Poses.open(400, 150, SIZE)).spread(), 0.02, "nothing jumps when a hand comes");
        double wide = show(0.6, Poses.pinching(200, 200, SIZE), Poses.open(540, 150, SIZE)).spread();
        assertTrue(wide > 1.4, "only " + wide);
        assertEquals(wide, show(0.5, Poses.pinching(200, 200, SIZE)).spread(), 0.05, "it stays when the hand goes");
    }

    @Test
    void aFistCountsOnceAndOnlyAfterAnOpenHand() {
        show(2, Poses.fist(320, 200, SIZE));
        assertEquals(List.of(), events);
        show(0.3, Poses.open(320, 200, SIZE));
        show(0.6, Poses.open(320, 200, SIZE));
        show(2, Poses.fist(320, 200, SIZE));
        assertEquals(List.of(Gestures.Event.FIST), events);
    }
}
