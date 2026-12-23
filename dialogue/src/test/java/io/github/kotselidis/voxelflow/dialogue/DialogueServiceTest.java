package io.github.kotselidis.voxelflow.dialogue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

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
        return s.ask(id, Persona.of(id, "Finn", "farmer"), "It is daytime.", message,
                action -> CompletableFuture.completedFuture(Outcome.JUST_TALK), soFar -> { });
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
    void theReplyKnowsWhatTheGameDid() {
        List<String> seen = new ArrayList<>();
        DialogueModel model = new DialogueModel() {
            @Override
            public String reply(String instructions, List<String> turns) {
                seen.add(turns.getLast());
                return "Yes.";
            }

            @Override
            public Action decide(String message) {
                return message.equals("Follow me") ? Action.FOLLOW : Action.NONE;
            }
        };
        try (DialogueService s = new DialogueService(() -> model)) {
            s.ask(A, Persona.of(A, "Finn", "farmer"), "It is dark.", "Follow me",
                    action -> CompletableFuture.completedFuture(new Outcome("Now: " + action + ".", "Coming.")), soFar -> { }).join();
        }
        assertEquals("(It is dark.) The traveller says: \"Follow me\"\n(Now: FOLLOW. Say so in your own words.)",
                seen.getFirst());
    }

    @Test
    void aReplyWithoutWordsFallsBackToAPlainLine() {
        try (DialogueService s = new DialogueService(() -> (instructions, turns) -> "*nods*")) {
            assertEquals("Coming.", s.ask(A, Persona.of(A, "Finn", "farmer"), "It is dark.", "Follow me",
                    action -> CompletableFuture.completedFuture(new Outcome("You follow.", "Coming.")), soFar -> { }).join());
            assertEquals("Hmm.", ask(s, A, "hi").join());
        }
    }

    @Test
    void theReplyCanBeWatchedWhileItIsWritten() {
        DialogueModel model = new DialogueModel() {
            @Override
            public String reply(String instructions, List<String> turns) {
                throw new AssertionError();
            }

            @Override
            public String reply(String instructions, List<String> turns, Consumer<String> pieces) {
                List.of("*nods", "* Well", " met", ".").forEach(pieces);
                return "*nods* Well met.";
            }
        };
        List<String> seen = new ArrayList<>();
        try (DialogueService s = new DialogueService(() -> model)) {
            assertEquals("Well met.", s.ask(A, Persona.of(A, "Finn", "farmer"), "It is dark.", "hi",
                    action -> CompletableFuture.completedFuture(Outcome.JUST_TALK), seen::add).join());
        }
        assertEquals(List.of("Well", "Well met", "Well met."), seen);
    }

    @Test
    void namesAreUniqueUntilTheyRunOut() {
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < 96; i++) {
            assertTrue(taken.add(Persona.name(new UUID(i, i * 7L), taken)));
        }
        assertTrue(taken.contains(Persona.name(A, taken)));
    }

    @Test
    void scriptStyleNamesAreRemoved() {
        assertEquals("Hello there.", DialogueService.withoutName("Finn: \"Hello there.\"", "Finn"));
        assertEquals("Come!", DialogueService.withoutName("Finn says, \"Come!\"", "Finn"));
        assertEquals("Finn is my name.", DialogueService.withoutName("Finn is my name.", "Finn"));
    }

    @Test
    void onlyASingleKnownLetterIsAnAction() {
        assertEquals(Action.FOLLOW, ActionPrompt.parse("B"));
        assertEquals(Action.STOP, ActionPrompt.parse(" F)"));
        for (String odd : List.of("", "Be", "G", "b", "?", "1")) {
            assertEquals(Action.NONE, ActionPrompt.parse(odd));
        }
    }

    @Test
    void repliesBecomeOnePlainLine() {
        assertEquals("Hello there.", DialogueService.cleanReply("<think>hm</think>\n\"*waves*\nHello  there.\""));
        assertEquals("One. Two!", DialogueService.cleanReply("One. Two! And then I w"));
        assertEquals("a ckill", DialogueService.cleanReply("a §ckill"));
        assertTrue(DialogueService.cleanReply("word ".repeat(200)).length() <= DialogueService.MAX_REPLY);
    }

    @Test
    void remarksAreRememberedAndLeaveRoomForQuestions() {
        List<List<String>> seen = new ArrayList<>();
        CountDownLatch gate = new CountDownLatch(1);
        try (DialogueService s = new DialogueService(() -> (instructions, turns) -> {
            try {
                gate.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            seen.add(List.copyOf(turns));
            return "Reply.";
        })) {
            Persona persona = Persona.of(A, "Finn", "farmer");
            Outcome outcome = new Outcome("You were fooled.", "Complain.", "Hey!");
            CompletableFuture<String> remark = s.remark(A, persona, "It is dark.", outcome, soFar -> { });
            for (int i = 1; i < DialogueService.MAX_REMARKS; i++) {
                assertNotNull(s.remark(new UUID(9, i), persona, "It is dark.", outcome, soFar -> { }));
            }
            assertNull(s.remark(B, persona, "It is dark.", outcome, soFar -> { }));
            CompletableFuture<String> question = ask(s, B, "hi");
            assertNotNull(question);
            gate.countDown();
            assertEquals("Reply.", remark.join());
            question.join();
            ask(s, A, "Sorry").join();
        }
        assertEquals(List.of("(It is dark.)\n(You were fooled. Complain.)"), seen.getFirst());
        assertEquals(3, seen.getLast().size());
    }

    @Test
    void looseEndsOfAReplyAreTidied() {
        assertEquals("You lied to me.", DialogueService.cleanReply("You lied to me, "));
        assertEquals("Hm", DialogueService.cleanReply("Hm"));
        assertEquals("Storms pass.", DialogueService.cleanReply("\"Storms pass."));
        assertEquals("\"Safe\", you say?", DialogueService.cleanReply("\"Safe\", you say?"));
        assertEquals("No. Never!", DialogueService.cleanReply("No. Never! And"));
    }

    @Test
    void unsuitableWordsAreNeverShown() {
        List<String> shown = new ArrayList<>();
        try (DialogueService s = new DialogueService(() -> (instructions, turns) -> "You're on crack, mate.")) {
            assertEquals("Nice try!", s.remark(A, Persona.of(A, "Finn", "farmer"), "It is dark.",
                    new Outcome("You doubt it.", "Nice try!"), shown::add).join());
        }
        assertEquals(List.of(), shown);
        assertTrue(DialogueService.isSuitable("The wall has a crack, and my grapes are ripe in Essex."));
    }
}
