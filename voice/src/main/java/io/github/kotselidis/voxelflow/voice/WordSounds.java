package io.github.kotselidis.voxelflow.voice;

import com.qxotic.jinfer.Phonemizer;
import com.qxotic.jinfer.models.inflect2.Inflect2;
import com.qxotic.jinfer.models.inflect2.frontend.Lexicon;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Adds the short forms of everyday speech and villagers' names to the model's own word list. */
final class WordSounds {
    private static final String EXTRA = """
            i'm aɪm; i'll aɪl; i've aɪv; i'd aɪd; you're jʊɹ; you'll juːl; you've juːv; you'd juːd; he's hiːz; he'll hiːl;
            he'd hiːd; she's ʃiːz; she'll ʃiːl; she'd ʃiːd; it's ɪts; it'll ˈɪtəl; we're wɪɹ; we'll wiːl; we've wiːv;
            we'd wiːd; they're ðɛɹ; they'll ðeɪl; they've ðeɪv; they'd ðeɪd; that's ðæts; that'll ˈðætəl; there's ðɛɹz;
            here's hɪɹz; what's wʌts; where's wɛɹz; who's huːz; how's haʊz; let's lɛts; won't wˈoʊnt; don't dˈoʊnt;
            can't kˈænt; didn't dˈɪdənt; doesn't dˈʌzənt; isn't ˈɪzənt; wasn't wˈʌzənt; weren't wˈɜːnt; aren't ˈɑːɹnt;
            haven't hˈævənt; hasn't hˈæzənt; hadn't hˈædənt; couldn't kˈʊdənt; wouldn't wˈʊdənt; shouldn't ʃˈʊdənt;
            y'all jˈɔːl; traveler tɹˈævəlɚ; travelers tɹˈævəlɚz; neighbour nˈeɪbɚ; neighbours nˈeɪbɚz;
            nitwit nˈɪtwɪt; hmm hˈʌm; briony bɹˈaɪəni; dagny dˈæɡni; edda ˈɛdə; elowen ˈɛloʊwɛn; emeric ˈɛməɹɪk;
            jorah dʒˈɔːɹə; katrin kˈætɹɪn; klara klˈɑːɹə; maren mˈɑːɹən; niklas nˈɪkləs; saskia sˈæskiə; stellan stˈɛlən;
            sunniva sˈuːnɪvə; viggo vˈiːɡoʊ; yara jˈɑːɹə; yorick jˈɔːɹɪk""";
    private static final Map<String, String> SOUNDS = new HashMap<>();

    static {
        for (String entry : EXTRA.split(";")) {
            String[] parts = entry.strip().split(" ");
            SOUNDS.put(parts[0], parts[1]);
        }
    }

    private WordSounds() {
    }

    static Phonemizer with(Path lexicon) throws IOException {
        Lexicon words = Lexicon.read(lexicon, null);
        return Phonemizer.ipa(Inflect2.SYMBOLS, run -> Arrays.stream(run.split(" "))
                .map(word -> {
                    String known = SOUNDS.get(word.toLowerCase(Locale.ROOT));
                    return known != null ? known : words.ipa(word);
                })
                .collect(Collectors.joining(" ")));
    }

    static Map<String, String> extra() {
        return SOUNDS;
    }
}
