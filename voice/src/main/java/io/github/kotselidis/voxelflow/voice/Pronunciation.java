package io.github.kotselidis.voxelflow.voice;

import java.util.Locale;
import java.util.Map;

/** Turns English text into the sounds of {@link Sound}, by a short list of common words and rules of thumb. */
final class Pronunciation {
    private static final Map<String, String> WORDS = Map.ofEntries(
            Map.entry("a", "@"), Map.entry("the", "D@"), Map.entry("to", "tu"), Map.entry("of", "@v"),
            Map.entry("you", "yu"), Map.entry("your", "yor"), Map.entry("i", "AI"), Map.entry("i'm", "AIm"),
            Map.entry("i'll", "AIl"), Map.entry("i've", "AIv"), Map.entry("my", "mAI"), Map.entry("is", "Iz"),
            Map.entry("was", "wVz"), Map.entry("are", "Ar"), Map.entry("we", "wi"), Map.entry("he", "hi"),
            Map.entry("she", "Si"), Map.entry("they", "DeI"), Map.entry("there", "Der"), Map.entry("their", "Der"),
            Map.entry("were", "wR"), Map.entry("where", "wer"), Map.entry("what", "wVt"), Map.entry("who", "hu"),
            Map.entry("have", "hav"), Map.entry("has", "haz"), Map.entry("had", "had"), Map.entry("said", "sed"),
            Map.entry("everyone", "evriwVn"), Map.entry("every", "evri"), Map.entry("one", "wVn"), Map.entry("once", "wVns"),
            Map.entry("two", "tu"), Map.entry("coming", "kVmIN"), Map.entry("come", "kVm"), Map.entry("some", "sVm"),
            Map.entry("something", "sVmTIN"), Map.entry("nothing", "nVTIN"), Map.entry("home", "hOUm"), Map.entry("go", "gOU"),
            Map.entry("no", "nOU"), Map.entry("so", "sOU"), Map.entry("oh", "OU"), Map.entry("do", "du"),
            Map.entry("don't", "dOUnt"), Map.entry("won't", "wOUnt"), Map.entry("again", "@gen"), Map.entry("storm", "storm"),
            Map.entry("zombie", "zAmbi"), Map.entry("zombies", "zAmbiz"), Map.entry("village", "vIlIdZ"),
            Map.entry("traveler", "travl@r"), Map.entry("traveller", "travl@r"), Map.entry("lied", "lAId"),
            Map.entry("liar", "lAI@r"), Map.entry("believe", "b@liv"), Map.entry("this", "DIs"), Map.entry("that", "Dat"),
            Map.entry("for", "for"), Map.entry("from", "frVm"), Map.entry("with", "wID"), Map.entry("now", "nAU"),
            Map.entry("our", "AU@r"), Map.entry("out", "AUt"), Map.entry("run", "rVn"), Map.entry("get", "get"),
            Map.entry("danger", "deIndZ@r"), Map.entry("be", "bi"), Map.entry("been", "bIn"), Map.entry("me", "mi"),
            Map.entry("hello", "helOU"), Map.entry("water", "wot@r"), Map.entry("river", "rIv@r"), Map.entry("people", "pip@l"),
            Map.entry("king", "kIN"), Map.entry("giant", "dZAI@nt"), Map.entry("houses", "hAUzIz"), Map.entry("house", "hAUs"),
            Map.entry("church", "tSRtS"), Map.entry("right", "rAIt"), Map.entry("night", "nAIt"), Map.entry("tonight", "tunAIt"),
            Map.entry("should", "SUd"), Map.entry("would", "wUd"), Map.entry("could", "kUd"), Map.entry("over", "OUv@r"),
            Map.entry("only", "OUnli"), Map.entry("work", "wRk"), Map.entry("before", "b@for"), Map.entry("love", "lVv"));

    /** Longest first. Upper case letters in a pattern stand for themselves in lower case. */
    private static final String[][] RULES = {
            {"tion", "S@n"}, {"ight", "AIt"}, {"ough", "o"}, {"augh", "o"}, {"eigh", "eI"}, {"ould", "Ud"},
            {"ing", "IN"}, {"tch", "tS"}, {"dge", "dZ"}, {"igh", "AI"}, {"ear", "Ir"}, {"eer", "Ir"}, {"air", "er"},
            {"are", "er"}, {"our", "AU@r"}, {"oor", "or"}, {"ore", "or"}, {"all", "ol"}, {"ie", "i"},
            {"ch", "tS"}, {"sh", "S"}, {"th", "T"}, {"ph", "f"}, {"wh", "w"}, {"ck", "k"}, {"ng", "N"}, {"qu", "kw"},
            {"ee", "i"}, {"ea", "i"}, {"oo", "u"}, {"ai", "eI"}, {"ay", "eI"}, {"oa", "OU"}, {"ow", "AU"}, {"ou", "AU"},
            {"oi", "oI"}, {"oy", "oI"}, {"au", "o"}, {"aw", "o"}, {"ew", "yu"}, {"ey", "i"}, {"ar", "Ar"}, {"or", "or"},
            {"er", "@r"}, {"ir", "R"}, {"ur", "R"}, {"kn", "n"}, {"wr", "r"},
            {"a", "a"}, {"b", "b"}, {"c", "k"}, {"d", "d"}, {"e", "e"}, {"f", "f"}, {"g", "g"}, {"h", "h"}, {"i", "I"},
            {"j", "dZ"}, {"k", "k"}, {"l", "l"}, {"m", "m"}, {"n", "n"}, {"o", "A"}, {"p", "p"}, {"q", "k"}, {"r", "r"},
            {"s", "s"}, {"t", "t"}, {"u", "V"}, {"v", "v"}, {"w", "w"}, {"x", "ks"}, {"y", "y"}, {"z", "z"}};

    private Pronunciation() {
    }

    /** Spells out what is written unlike it sounds. */
    static String spokenForm(String text) {
        return text.replace("TornadoVM", "Tornado vee em");
    }

    static String of(String text) {
        text = spokenForm(text);
        StringBuilder all = new StringBuilder();
        StringBuilder word = new StringBuilder();
        for (char c : (text.toLowerCase(Locale.ROOT).replace('\u2019', '\'') + " ").toCharArray()) {
            if (c >= 'a' && c <= 'z' || c == '\'') {
                word.append(c);
                continue;
            }
            if (!word.isEmpty()) {
                all.append(word(word.toString()));
                word.setLength(0);
            }
            char last = all.isEmpty() ? '.' : all.charAt(all.length() - 1);
            if (".!?".indexOf(c) >= 0) {
                all.append(last == '.' ? "" : ".");
            } else if (",;:-".indexOf(c) >= 0) {
                all.append(last == '.' || last == ',' ? "" : ",");
            } else if (" .,".indexOf(last) < 0) {
                all.append(' ');
            }
        }
        return withClosures(all.toString().strip());
    }

    private static String word(String word) {
        String known = WORDS.get(word);
        if (known != null) {
            return known;
        }
        String w = word.replace("'", "");
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < w.length(); ) {
            char c = w.charAt(i);
            boolean isLast = i == w.length() - 1;
            if (isLast && c == 'e' && w.length() > 2) {
                break;
            }
            if (isLast && c == 'y') {
                s.append(w.length() > 3 ? "i" : "AI");
                break;
            }
            // Doubled consonants count once.
            if (i > 0 && c == w.charAt(i - 1) && !isVowel(c)) {
                i++;
                continue;
            }
            // "made", "time", "stone", "rule": a silent e lengthens the vowel before a single consonant.
            if (isVowel(c) && i == w.length() - 3 && w.charAt(i + 2) == 'e' && !isVowel(w.charAt(i + 1))) {
                s.append(switch (c) {
                    case 'a' -> "eI";
                    case 'i' -> "AI";
                    case 'o' -> "OU";
                    case 'u' -> "u";
                    default -> "i";
                });
                i++;
                continue;
            }
            if (c == 'c' && !isLast && "eiy".indexOf(w.charAt(i + 1)) >= 0) {
                s.append('s');
                i++;
                continue;
            }
            for (String[] rule : RULES) {
                if (w.startsWith(rule[0], i)) {
                    s.append(rule[1]);
                    i += rule[0].length();
                    break;
                }
            }
        }
        return s.toString();
    }

    private static boolean isVowel(char c) {
        return "aeiou".indexOf(c) >= 0;
    }

    private static String withClosures(String sounds) {
        StringBuilder s = new StringBuilder();
        for (char c : sounds.toCharArray()) {
            if ("ptk".indexOf(c) >= 0) {
                s.append('-');
            } else if ("bdg".indexOf(c) >= 0) {
                s.append('=');
            }
            s.append(c);
        }
        return s.toString();
    }
}
