package io.github.kotselidis.voxelflow.dialogue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Answers one line at a time on its own thread, sharing a single model between all villagers.
 * Callers are never blocked.
 */
public final class DialogueService implements AutoCloseable {
    public static final int MAX_MESSAGE = 200;
    static final int MAX_REPLY = 240;
    static final int REMEMBERED_TURNS = 8;
    static final int REMEMBERED_VILLAGERS = 64;
    static final int MAX_WAITING = 8;
    private static final Pattern UNSUITABLE = Pattern.compile("\\b(on crack|cocaine|heroin|meth|junkie|drugs?"
            + "|(mother)?fuck\\w*|\\w*shit\\w*|bitch\\w*|bastards?|assholes?|arseholes?|cunts?|dickheads?|piss\\w*|sluts?|whores?"
            + "|rape\\w*|porn\\w*|sexy?|suicide|kill yourself)\\b", Pattern.CASE_INSENSITIVE);
    static final int MAX_REMARKS = 6;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("voxelflow-dialogue").daemon().factory());
    private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
    private final CompletableFuture<DialogueModel> model;
    private volatile boolean closed;

    // Only touched by the dialogue thread. Forgets the villager spoken to longest ago.
    private final Map<UUID, List<String>> memories = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, List<String>> eldest) {
            return size() > REMEMBERED_VILLAGERS;
        }
    };

    /** Starts loading the model in the background. */
    public DialogueService(Callable<DialogueModel> loader) {
        model = CompletableFuture.supplyAsync(() -> {
            try {
                return loader.call();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, executor);
    }

    /** Completes when the model is ready, or with the reason it could not be loaded. */
    public CompletableFuture<Void> ready() {
        return model.thenAccept(m -> { });
    }

    /**
     * Decides what the player wants, lets the game act on it, then answers accordingly.
     *
     * @param surroundings what the villager can notice, as a sentence
     * @param act carries out the action; called on the dialogue thread
     * @param progress receives the reply so far, again and again, while it is being written; called on
     *                 the dialogue thread
     * @return the reply, or null when the villager or the queue is busy
     */
    public CompletableFuture<String> ask(UUID villager, Persona persona, String surroundings, String message,
                                         Function<Action, CompletableFuture<Outcome>> act,
                                         Consumer<String> progress) {
        if (closed || busy.size() >= MAX_WAITING || !busy.add(villager)) {
            return null;
        }
        String said = clean(message, MAX_MESSAGE);
        return model.thenApplyAsync(m -> m.decide(said), executor)
                .thenCompose(act)
                .thenApplyAsync(outcome -> reply(villager, persona, surroundings, said, outcome, progress),
                        executor)
                .whenComplete((reply, error) -> busy.remove(villager));
    }

    /** Works out what a player wants the world to have. Returns null when the queue is full. */
    public CompletableFuture<Wish> wish(String message) {
        // Waits in the same queue as the villagers, under a name of its own.
        UUID place = UUID.randomUUID();
        if (closed || busy.size() >= MAX_WAITING || !busy.add(place)) {
            return null;
        }
        String said = clean(message, MAX_MESSAGE);
        return model.thenApplyAsync(m -> m.wish(said), executor).whenComplete((wish, error) -> busy.remove(place));
    }

    /**
     * Lets a villager say something unprompted, and remember it.
     *
     * @param outcome what it reacts to and how
     * @return the remark, or null when the villager or the queue is busy; leaves room for players' own questions
     */
    public CompletableFuture<String> remark(UUID villager, Persona persona, String surroundings, Outcome outcome,
                                            Consumer<String> progress) {
        if (closed || busy.size() >= MAX_REMARKS || !busy.add(villager)) {
            return null;
        }
        return model.thenApplyAsync(m -> answer(villager, persona, "(" + surroundings + ")", outcome, progress), executor)
                .whenComplete((reply, error) -> busy.remove(villager));
    }

    /**
     * Lets a villager make a story its own before passing it on.
     *
     * @param step how often the story has been retold already
     * @return the new version, or null when the villager or the queue is busy
     */
    public CompletableFuture<String> retell(UUID villager, int step, String heard) {
        if (closed || busy.size() >= MAX_REMARKS || !busy.add(villager)) {
            return null;
        }
        String story = clean(heard, MAX_MESSAGE);
        return model.thenApplyAsync(m -> ProperNames.repeat(Gossip.tidy(m.reply(Gossip.INSTRUCTIONS, Gossip.turns(step, story)), story), story), executor)
                .whenComplete((told, error) -> busy.remove(villager));
    }

    private String reply(UUID villager, Persona persona, String surroundings, String said, Outcome outcome,
                         Consumer<String> progress) {
        return answer(villager, persona, "(" + surroundings + ") The traveller says: \"" + said + "\"", outcome, progress);
    }

    private String answer(UUID villager, Persona persona, String line, Outcome outcome, Consumer<String> progress) {
        if (!outcome.situation().isEmpty()) {
            line += "\n(" + outcome.situation() + " " + outcome.manner() + ")";
        }
        List<String> turns = new ArrayList<>(memories.getOrDefault(villager, List.of()));
        turns.add(line);
        String about = line;
        StringBuilder written = new StringBuilder();
        String full = model.join().reply(persona.instructions(), turns, piece -> {
            String soFar = withoutName(cleanUnfinished(written.append(piece).toString()), persona.name());
            if (!soFar.isEmpty() && isSuitable(soFar)) {
                progress.accept(ProperNames.repeat(soFar, about));
            }
        });
        String reply = ProperNames.repeat(withoutName(cleanReply(full), persona.name()), about);
        if (reply.isEmpty() || !isSuitable(reply)) {
            reply = outcome.line();
        }
        turns.add(reply);
        memories.put(villager, turns.size() > REMEMBERED_TURNS
                ? new ArrayList<>(turns.subList(turns.size() - REMEMBERED_TURNS, turns.size())) : turns);
        return reply;
    }

    /** A plain word list. It catches slips of the model, not every way to be rude. */
    static boolean isSuitable(String text) {
        return !UNSUITABLE.matcher(text).find();
    }

    /** Models sometimes write a script: {@code Finn: "Hello"} or {@code Finn says, "Hello"}. */
    static String withoutName(String reply, String name) {
        String s = reply.replaceFirst("^" + name + "( says)?[:,]\\s*", "");
        return s.equals(reply) ? reply : s.replaceAll("^\"|\"$", "").strip();
    }

    /** One plain line; a reply that ran out of room ends at its last complete sentence. */
    static String cleanReply(String text) {
        String s = clean(text, MAX_REPLY);
        int end = Math.max(s.lastIndexOf('.'), Math.max(s.lastIndexOf('!'), s.lastIndexOf('?')));
        // "Not again," is better off as "Not again."
        return end > 0 ? s.substring(0, end + 1) : s.replaceFirst("[,;:\\s-]+$", ".");
    }

    /** Leaves out a stage direction that has only just begun. */
    static String cleanUnfinished(String text) {
        String s = clean(text, MAX_REPLY);
        int star = s.indexOf('*');
        return star < 0 ? s : s.substring(0, star).strip();
    }

    /** One plain line without formatting codes, stage directions or reasoning. */
    static String clean(String text, int limit) {
        String s = text.replaceAll("(?s)<think>.*?(</think>|$)", " ")
                .replaceAll("\\*[^*]*\\*", " ")
                .replaceAll("[\\p{Cntrl}§\\s]+", " ")
                .strip();
        if (s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1).strip();
        } else if (s.startsWith("\"") && s.indexOf('"', 1) < 0) {
            // Opened, but never closed.
            s = s.substring(1).strip();
        }
        if (s.length() > limit) {
            s = s.substring(0, limit);
        }
        return s;
    }

    @Override
    public void close() {
        closed = true;
        model.thenAcceptAsync(DialogueModel::close, executor);
        executor.shutdown();
    }
}
