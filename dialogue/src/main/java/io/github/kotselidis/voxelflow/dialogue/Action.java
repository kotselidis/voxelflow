package io.github.kotselidis.voxelflow.dialogue;

/** What a villager can be asked to do. The game decides how, and whether it is possible. */
public enum Action {
    NONE("Just talk: a greeting, a question, a remark, a story"),
    FOLLOW("Asks you to come along with the traveller"),
    GATHER("Asks for the whole village to come here"),
    HOME("Asks you, alone, to go to your house or to bed"),
    SHELTER("Warns of danger, or asks everyone to go indoors"),
    STOP("Asks you to stop, wait or stay");

    final String meaning;

    Action(String meaning) {
        this.meaning = meaning;
    }
}
