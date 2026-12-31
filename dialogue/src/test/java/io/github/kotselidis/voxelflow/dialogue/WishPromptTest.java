package io.github.kotselidis.voxelflow.dialogue;

import org.junit.jupiter.api.Test;

import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class WishPromptTest {
    private static Wish understand(String... answers) {
        Iterator<String> next = List.of(answers).iterator();
        Wish wish = WishPrompt.understand("something", messages -> next.next());
        assertFalse(next.hasNext(), "asked too little");
        return wish;
    }

    @Test
    void putsTheAnswersTogether() {
        assertEquals(new Wish(Wish.Kind.VOLCANO, Wish.Size.HUGE, Wish.Mood.SMOKING, Wish.Place.VILLAGE), understand("B", "C", "B)", " B"));
    }

    @Test
    void behindTheVillageIsNotBehindThePlayer() {
        Iterator<String> answers = List.of("B", "A", "A", "C").iterator();
        assertEquals(Wish.Place.VILLAGE, WishPrompt.understand("a volcano behind the village", messages -> answers.next()).place());
        assertEquals(Wish.Place.BEHIND, understand("B", "A", "A", "C").place());
    }

    @Test
    void asksNoMoreThanItNeeds() {
        assertEquals(Wish.NOTHING, understand("A"));
        assertEquals(Wish.UNDO, understand("C"));
    }

    @Test
    void anythingUnclearCountsAsUnsaid() {
        for (String answer : new String[]{"", "Z", "Volcano", "Sure! Here is a volcano", "1"}) {
            assertEquals(Wish.NOTHING, understand(answer), answer);
        }
        assertEquals(new Wish(Wish.Kind.VOLCANO, Wish.Size.MEDIUM, Wish.Mood.ERUPTING, Wish.Place.AHEAD), understand("B", "huge", "", "Q"));
    }
}
