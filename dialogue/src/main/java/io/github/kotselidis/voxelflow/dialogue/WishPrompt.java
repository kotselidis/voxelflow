package io.github.kotselidis.voxelflow.dialogue;

import org.beehive.jitllm.api.ChatMessage;
import org.beehive.jitllm.api.ChatRole;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Asks a model about a wish, one question at a time, each to be answered with one letter from a fixed list. */
final class WishPrompt {
    /** What to choose from, in the order of the letters, and the first choice for anything unclear. */
    record Question<T>(String text, List<T> choices, String[] meanings, Object[][] examples) {
        List<ChatMessage> messages(String message) {
            StringBuilder system = new StringBuilder("A player makes a wish in a game. ").append(text).append(" Reply with one letter.");
            for (int i = 0; i < meanings.length; i++) {
                system.append('\n').append((char) ('A' + i)).append(") ").append(meanings[i]);
            }
            List<ChatMessage> messages = new ArrayList<>();
            messages.add(ChatMessage.of(ChatRole.SYSTEM, system.toString()));
            for (Object[] example : examples) {
                messages.add(ChatMessage.of(ChatRole.USER, quote((String) example[0])));
                messages.add(ChatMessage.of(ChatRole.ASSISTANT, String.valueOf((char) ('A' + choices.indexOf(example[1])))));
            }
            messages.add(ChatMessage.of(ChatRole.USER, quote(message)));
            return messages;
        }

        T parse(String answer) {
            String s = answer.strip();
            int index = s.isEmpty() || s.length() > 1 && Character.isLetterOrDigit(s.charAt(1)) ? -1 : s.charAt(0) - 'A';
            return choices.get(index >= 0 && index < choices.size() ? index : 0);
        }
    }

    static final Question<Wish.Kind> KIND = new Question<>("What should happen?",
            List.of(Wish.Kind.NOTHING, Wish.Kind.VOLCANO, Wish.Kind.UNDO),
            new String[]{"Anything else: a greeting, a question, a remark, or a wish for some other thing",
                    "Make a volcano or an eruption", "Remove the volcano, undo, put the land back"},
            new Object[][]{
                    {"Hello, how are you?", Wish.Kind.NOTHING},
                    {"Make a volcano", Wish.Kind.VOLCANO},
                    {"Get rid of that volcano", Wish.Kind.UNDO},
                    {"Build me a castle", Wish.Kind.NOTHING},
                    {"I want an enormous mountain that spits fire next to the village", Wish.Kind.VOLCANO},
                    {"Is the volcano dangerous?", Wish.Kind.NOTHING},
                    {"Put everything back the way it was", Wish.Kind.UNDO},
                    {"A tiny extinct volcano to my left, please", Wish.Kind.VOLCANO},
                    {"I saw a volcano once", Wish.Kind.NOTHING},
                    {"Undo", Wish.Kind.UNDO},
                    {"Make it snow", Wish.Kind.NOTHING},
                    {"Let lava pour down from a mountain", Wish.Kind.VOLCANO},
                    {"No, take that away", Wish.Kind.UNDO},
                    {"What a mountain!", Wish.Kind.NOTHING},
            });

    static final Question<Wish.Size> SIZE = new Question<>("How big should the volcano be?",
            List.of(Wish.Size.MEDIUM, Wish.Size.SMALL, Wish.Size.HUGE),
            new String[]{"No size is mentioned", "Small, tiny, little, baby, mini", "Big, large, huge, enormous"},
            new Object[][]{
                    {"Make a volcano", Wish.Size.MEDIUM},
                    {"A tiny volcano to my left, please", Wish.Size.SMALL},
                    {"I want an enormous mountain that spits fire", Wish.Size.HUGE},
                    {"Put an extinct volcano behind me", Wish.Size.MEDIUM},
                    {"Raise a giant, dormant volcano over there", Wish.Size.HUGE},
                    {"A smoking volcano on the right", Wish.Size.MEDIUM},
                    {"Just a little volcano that smokes", Wish.Size.SMALL},
                    {"Let lava pour down on the village", Wish.Size.MEDIUM},
            });

    static final Question<Wish.Mood> MOOD = new Question<>("What should the volcano be doing?",
            List.of(Wish.Mood.ERUPTING, Wish.Mood.SMOKING, Wish.Mood.SLEEPING),
            new String[]{"Erupting, with lava, or nothing is said about it", "Only smoking, about to wake up, but no lava",
                    "Nothing: it is quiet, asleep, dormant, extinct or dead"},
            new Object[][]{
                    {"Make a volcano", Wish.Mood.ERUPTING},
                    {"Put an extinct volcano behind me", Wish.Mood.SLEEPING},
                    {"A tiny volcano to my left, please", Wish.Mood.ERUPTING},
                    {"A little volcano on the right that just smokes a bit", Wish.Mood.SMOKING},
                    {"I want an enormous, angry mountain that spits fire", Wish.Mood.ERUPTING},
                    {"Raise a giant, dormant volcano over there", Wish.Mood.SLEEPING},
                    {"A volcano with some smoke, but it must not erupt", Wish.Mood.SMOKING},
                    {"A volcano beside the village", Wish.Mood.ERUPTING},
                    {"One that is waking up", Wish.Mood.SMOKING},
            });

    static final Question<Wish.Place> PLACE = new Question<>("Where should the volcano be?",
            List.of(Wish.Place.AHEAD, Wish.Place.VILLAGE, Wish.Place.BEHIND, Wish.Place.LEFT, Wish.Place.RIGHT),
            new String[]{"No place is mentioned, or here, or over there, or in front of the player", "The village or its houses are mentioned",
                    "Behind the player's own back", "To the left", "To the right"},
            new Object[][]{
                    {"Make a volcano", Wish.Place.AHEAD},
                    {"A tiny volcano to my left, please", Wish.Place.LEFT},
                    {"I want an enormous mountain that spits fire next to the village", Wish.Place.VILLAGE},
                    {"Put an extinct volcano behind me", Wish.Place.BEHIND},
                    {"Raise a giant, dormant volcano over there", Wish.Place.AHEAD},
                    {"A smoking volcano on the right", Wish.Place.RIGHT},
                    {"Let it rise behind the village", Wish.Place.VILLAGE},
                    {"A big, furious volcano behind the village", Wish.Place.VILLAGE},
                    {"The largest one you can make, just behind me", Wish.Place.BEHIND},
                    {"An angry volcano, please", Wish.Place.AHEAD},
            });

    private static final Pattern VILLAGE = Pattern.compile("\\b(village|villagers|houses?)\\b", Pattern.CASE_INSENSITIVE);

    private WishPrompt() {
    }

    /** @param ask puts the messages to a model and returns its answer */
    static Wish understand(String message, Function<List<ChatMessage>, String> ask) {
        Wish.Kind kind = KIND.parse(ask.apply(KIND.messages(message)));
        if (kind != Wish.Kind.VOLCANO) {
            return kind == Wish.Kind.UNDO ? Wish.UNDO : Wish.NOTHING;
        }
        Wish.Size size = SIZE.parse(ask.apply(SIZE.messages(message)));
        Wish.Mood mood = MOOD.parse(ask.apply(MOOD.messages(message)));
        Wish.Place place = PLACE.parse(ask.apply(PLACE.messages(message)));
        // Small models take "behind the village" for behind the player.
        return new Wish(kind, size, mood, place == Wish.Place.BEHIND && VILLAGE.matcher(message).find() ? Wish.Place.VILLAGE : place);
    }

    private static String quote(String message) {
        return "The player says: \"" + message.replace('"', '\'') + "\"";
    }
}
