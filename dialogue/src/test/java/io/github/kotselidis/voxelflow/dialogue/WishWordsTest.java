package io.github.kotselidis.voxelflow.dialogue;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WishWordsTest {
    @Test
    void understandsPlainWishes() {
        assertEquals(new Wish(Wish.Kind.VOLCANO, Wish.Size.HUGE, Wish.Mood.ERUPTING, Wish.Place.VILLAGE),
                WishWords.read("Make a huge angry volcano behind the village!"));
        assertEquals(new Wish(Wish.Kind.VOLCANO, Wish.Size.SMALL, Wish.Mood.SLEEPING, Wish.Place.LEFT),
                WishWords.read("a tiny extinct volcano to my left"));
        assertEquals(Wish.UNDO, WishWords.read("Take it away"));
        assertEquals(Wish.NOTHING, WishWords.read("Build me a castle"));
        assertEquals(Wish.NOTHING, WishWords.read(""));
    }
}
