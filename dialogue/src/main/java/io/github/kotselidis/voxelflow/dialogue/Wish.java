package io.github.kotselidis.voxelflow.dialogue;

/** Something a player wants the world to have. The game decides how it is built, and whether it is possible. */
public record Wish(Kind kind, Size size, Mood mood, Place place) {
    public enum Kind { NOTHING, VOLCANO, UNDO }

    public enum Size { SMALL, MEDIUM, HUGE }

    /** What a volcano is up to. */
    public enum Mood { SLEEPING, SMOKING, ERUPTING }

    /** As seen by the player. */
    public enum Place { AHEAD, BEHIND, LEFT, RIGHT, VILLAGE }

    public static final Wish NOTHING = new Wish(Kind.NOTHING, Size.MEDIUM, Mood.ERUPTING, Place.AHEAD);
    public static final Wish UNDO = new Wish(Kind.UNDO, Size.MEDIUM, Mood.ERUPTING, Place.AHEAD);
}
