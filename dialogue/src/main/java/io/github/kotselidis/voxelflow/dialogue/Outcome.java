package io.github.kotselidis.voxelflow.dialogue;

/**
 * What came of a request.
 *
 * @param situation tells the villager what it is now doing, or why it cannot; may be empty
 * @param line      what it says if the model comes up with nothing
 */
public record Outcome(String situation, String line) {
    public static final Outcome JUST_TALK = new Outcome("", "Hmm.");
}
