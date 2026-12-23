package io.github.kotselidis.voxelflow.dialogue;

/**
 * What came of a request.
 *
 * @param situation tells the villager what it is now doing, or why it cannot; may be empty
 * @param manner    tells the villager how to answer
 * @param line      what it says if the model comes up with nothing
 */
public record Outcome(String situation, String manner, String line) {
    public static final Outcome JUST_TALK = new Outcome("", "Hmm.");

    public Outcome(String situation, String line) {
        this(situation, "Say so in your own words.", line);
    }
}
