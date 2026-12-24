package io.github.kotselidis.voxelflow.trust;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** What a villager knows about a warning at the moment it hears it. */
public record Warning(UUID speaker, Topic topic, boolean raining, boolean dark) {
    /** What the danger is said to be. */
    public enum Topic {
        STORM("storm|thunder|lightning|rain|weather|tempest|tornado|hurricane"),
        MONSTER("zombie|monster|skeleton|creeper|spider|witch|pillager|raid|bandit|attack|enem|wol[fv]|undead|husk"),
        OTHER("");

        private final Pattern words;

        Topic(String words) {
            this.words = Pattern.compile("\\b(" + words + ")");
        }

        public static Topic of(String message) {
            String s = message.toLowerCase(Locale.ROOT);
            for (Topic t : new Topic[]{MONSTER, STORM}) {
                if (t.words.matcher(s).find()) {
                    return t;
                }
            }
            return OTHER;
        }
    }
}
