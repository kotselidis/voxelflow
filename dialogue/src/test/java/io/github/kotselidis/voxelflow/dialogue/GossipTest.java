package io.github.kotselidis.voxelflow.dialogue;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GossipTest {
    @Test
    void showsExamplesThenTheStory() {
        for (int step = -1; step <= Gossip.RETELLINGS; step++) {
            List<String> turns = Gossip.turns(step, "My cat is missing.");
            assertEquals(1, turns.size() % 2);
            assertEquals("My cat is missing.", turns.getLast());
        }
    }

    @Test
    void keepsTheOldVersionWhenTheNewOneIsNoGood() {
        assertEquals("Ten cats!", Gossip.tidy("\"Ten cats!\"", "One cat."));
        assertEquals("One cat.", Gossip.tidy("", "One cat."));
        assertEquals("One cat.", Gossip.tidy("The cats are on drugs!", "One cat."));
        assertEquals("One cat.", Gossip.tidy("cats and ".repeat(20) + "dogs.", "One cat."));
    }
}
