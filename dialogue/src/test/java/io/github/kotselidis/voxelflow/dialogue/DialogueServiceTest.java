package io.github.kotselidis.voxelflow.dialogue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(10)
class DialogueServiceTest {
    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);

    private static CompletableFuture<String> ask(DialogueService s, UUID id, String message) {
        return s.ask(id, Persona.of(id, "farmer"), "It is daytime.", message);
    }

    @Test
    void eachVillagerRemembersOnlyItsOwnRecentTurns() {
        List<List<String>> seen = new ArrayList<>();
        try (DialogueService s = new DialogueService(() -> (instructions, turns) -> {
            seen.add(List.copyOf(turns));
            return "Reply.";
        })) {
            ask(s, A, "apple").join();
            ask(s, B, "pear").join();
            assertEquals(1, seen.get(1).size());
            for (int i = 0; i < 20; i++) {
                ask(s, A, "again").join();
            }
        }
        List<String> last = seen.getLast();
        assertEquals(DialogueService.REMEMBERED_TURNS + 1, last.size());
        assertTrue(last.getFirst().contains("The traveller says"));
        assertTrue(last.stream().noneMatch(t -> t.contains("pear")));
    }

    @Test
    void busyVillagersAndFullQueuesAreRefused() {
        CountDownLatch gate = new CountDownLatch(1);
        try (DialogueService s = new DialogueService(() -> (instructions, turns) -> {
            try {
                gate.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return "Done.";
        })) {
            CompletableFuture<String> first = ask(s, A, "hi");
            assertNull(ask(s, A, "hi"));
            for (int i = 1; i < DialogueService.MAX_WAITING; i++) {
                assertNotNull(ask(s, new UUID(9, i), "hi"));
            }
            assertNull(ask(s, B, "hi"));
            gate.countDown();
            assertEquals("Done.", first.join());
            assertNotNull(ask(s, A, "hi"));
        }
    }

    @Test
    void loadingAndGenerationFailuresAreReportedAndDoNotStick() {
        try (DialogueService s = new DialogueService(() -> {
            throw new IOException("missing");
        })) {
            assertThrows(CompletionException.class, () -> s.ready().join());
            CompletionException e = assertThrows(CompletionException.class, () -> ask(s, A, "hi").join());
            assertInstanceOf(IOException.class, e.getCause());
        }
        int[] calls = {0};
        try (DialogueService s = new DialogueService(() -> (instructions, turns) -> {
            if (calls[0]++ == 0) {
                throw new IllegalStateException("once");
            }
            return "Fine, " + turns.size();
        })) {
            assertThrows(CompletionException.class, () -> ask(s, A, "hi").join());
            assertEquals("Fine, 1", ask(s, A, "hi").join());
        }
    }

    @Test
    void repliesBecomeOnePlainLine() {
        assertEquals("Hello there.", DialogueService.cleanReply("<think>hm</think>\n\"*waves*\nHello  there.\""));
        assertEquals("One. Two!", DialogueService.cleanReply("One. Two! And then I w"));
        assertEquals("a ckill", DialogueService.cleanReply("a §ckill"));
        assertTrue(DialogueService.cleanReply("word ".repeat(200)).length() <= DialogueService.MAX_REPLY);
    }
}
