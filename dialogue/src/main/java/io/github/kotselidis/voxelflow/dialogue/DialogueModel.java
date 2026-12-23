package io.github.kotselidis.voxelflow.dialogue;

import java.util.List;
import java.util.function.Consumer;

/** Produces the next line of a conversation. Always called from the same thread. */
public interface DialogueModel extends AutoCloseable {
    /** @param turns alternating player and villager lines, starting and ending with the player */
    String reply(String instructions, List<String> turns);

    /** As above, also passing on each piece of text as it is written. */
    default String reply(String instructions, List<String> turns, Consumer<String> pieces) {
        String reply = reply(instructions, turns);
        pieces.accept(reply);
        return reply;
    }

    /** What the player wants done; {@link Action#NONE} when unsure. */
    default Action decide(String message) {
        return Action.NONE;
    }

    @Override
    default void close() {
    }
}
