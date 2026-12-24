package io.github.kotselidis.voxelflow.dialogue;

import java.util.regex.Pattern;

/** Keeps TornadoVM's name in one piece, however it was typed or heard, and however a villager repeats it. */
public final class ProperNames {
    private static final String NAME = "TornadoVM";
    private static final Pattern WRITTEN_APART = Pattern.compile("\\btornado[\\s-]*v\\.?\\s?m\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORTENED = Pattern.compile("\\btornado(e?s)?\\b", Pattern.CASE_INSENSITIVE);

    private ProperNames() {
    }

    public static String restore(String text) {
        return WRITTEN_APART.matcher(text).replaceAll(NAME);
    }

    /** Someone answering a line about TornadoVM does not mean any other tornado. */
    static String repeat(String reply, String about) {
        if (!about.contains(NAME)) {
            return reply;
        }
        return SHORTENED.matcher(restore(reply)).replaceAll(m -> m.group(1) == null ? NAME : NAME + "s");
    }
}
