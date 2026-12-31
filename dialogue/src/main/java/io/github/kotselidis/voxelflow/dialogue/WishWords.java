package io.github.kotselidis.voxelflow.dialogue;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Looks for telling words in a wish, for when there is no model to understand it. */
public final class WishWords {
    private WishWords() {
    }

    public static Wish read(String message) {
        Set<String> words = new HashSet<>(List.of(message.toLowerCase(Locale.ROOT).split("[^a-z]+")));
        if (any(words, "undo", "remove", "restore", "delete", "revert") || words.contains("away") && any(words, "take", "go")) {
            return Wish.UNDO;
        }
        if (!any(words, "volcano", "volcanoes", "eruption", "erupt")) {
            return Wish.NOTHING;
        }
        Wish.Size size = any(words, "small", "tiny", "little", "mini", "baby") ? Wish.Size.SMALL
                : any(words, "big", "large", "huge", "giant", "gigantic", "enormous", "massive") ? Wish.Size.HUGE : Wish.Size.MEDIUM;
        Wish.Mood mood = any(words, "sleeping", "asleep", "extinct", "dormant", "dead", "quiet", "peaceful") ? Wish.Mood.SLEEPING
                : any(words, "smoking", "smokes", "smoke") ? Wish.Mood.SMOKING : Wish.Mood.ERUPTING;
        Wish.Place place = any(words, "village", "villagers", "house", "houses") ? Wish.Place.VILLAGE
                : words.contains("behind") ? Wish.Place.BEHIND
                : words.contains("left") ? Wish.Place.LEFT
                : words.contains("right") ? Wish.Place.RIGHT : Wish.Place.AHEAD;
        return new Wish(Wish.Kind.VOLCANO, size, mood, place);
    }

    private static boolean any(Set<String> words, String... wanted) {
        for (String word : wanted) {
            if (words.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
