package io.github.kotselidis.voxelflow.dialogue;

import java.util.ArrayList;
import java.util.List;

/** How a story grows with each retelling. Every step comes with examples of one kind of exaggeration. */
public final class Gossip {
    static final String INSTRUCTIONS = "You are a villager who loves gossip. You are told some news. "
            + "Retell it in one short sentence, a little more exciting each time. Keep it suitable for children.";
    private static final int LONGEST = 110;

    private static final String[][] WOLVES_PIES_HOLES = {
            {"I saw a wolf in the forest.", "The baker dropped a pie.", "There is a hole in the road."},
            // More of them.
            {"There are ten wolves in the forest!", "The baker dropped twenty pies!", "The road is full of holes!"},
            // Bigger.
            {"Ten wolves as big as horses are in the forest!", "The baker dropped twenty pies as big as houses!",
                    "The road is full of holes as deep as wells!"},
            // Closer.
            {"Ten wolves as big as horses are right behind our houses!", "The baker dropped twenty giant pies right on the church!",
                    "Holes as deep as wells are opening right under our feet!"},
            // Worse than it looked.
            {"Ten giant wolves are behind our houses, and they are led by a king!",
                    "The baker dropped giant pies on the church, and he did it on purpose!",
                    "Deep holes are opening under our feet, and something is climbing out!"},
            // It has already happened.
            {"A wolf king and his giant wolves ate all our sheep!", "The baker flattened the whole church with giant pies!",
                    "Something climbed out of the holes and took the mayor!"},
            // Everybody is next.
            {"The wolf king rules the village now! We are doomed!", "The baker is flattening every house with pies! Run for your lives!",
                    "The hole monsters took the mayor, and we are next!"}};
    /** How many times a story changes. */
    public static final int RETELLINGS = WOLVES_PIES_HOLES.length - 1;

    private Gossip() {
    }

    /** @param step 0 for the first retelling */
    static List<String> turns(int step, String heard) {
        List<String> turns = new ArrayList<>();
        int s = Math.clamp(step, 0, RETELLINGS - 1);
        for (int story = 0; story < WOLVES_PIES_HOLES[s].length; story++) {
            turns.add(WOLVES_PIES_HOLES[s][story]);
            turns.add(WOLVES_PIES_HOLES[s + 1][story]);
        }
        turns.add(heard);
        return turns;
    }

    /** The story as told by this model, or as it was heard when that is no good. */
    static String tidy(String told, String heard) {
        String s = DialogueService.cleanReply(told);
        return s.isEmpty() || s.length() > LONGEST || !DialogueService.isSuitable(s) ? heard : s;
    }
}
