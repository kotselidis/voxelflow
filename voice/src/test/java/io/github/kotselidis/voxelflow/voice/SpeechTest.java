package io.github.kotselidis.voxelflow.voice;

import io.github.kotselidis.voxelflow.GpuRuntime;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SpeechTest {
    private static final Speaker LOW = new Speaker(110, 1, 1, 1);

    @Test
    void readsCommonSpellings() {
        assertEquals("D@ storm Iz kVmIN.", Pronunciation.of("The storm is coming!").replaceAll("[-=]", ""));
        assertEquals("SIp,tSIn", Pronunciation.of("ship, chin").replaceAll("[-=]", ""));
        assertEquals("teIm teIk", Pronunciation.of("tame take").replaceAll("[-=]", ""));
        assertEquals("", Pronunciation.of(" ?! "));
    }

    @Test
    void everySoundIsKnown() {
        String all = Pronunciation.of("The quick brown fox jumps over the lazy dog, which measures garages thoroughly. "
                + "Oy! Ouch, my azure vision; why joy?");
        for (char c : all.toCharArray()) {
            assertTrue(Sound.of(c) != Sound.SILENCE, "No sound for " + c);
        }
    }

    @Test
    void voicesDifferButStayTheSame() {
        UUID id = new UUID(1, 2);
        assertEquals(Speaker.of(id, false), Speaker.of(id, false));
        assertNotEquals(Speaker.of(id, false).pitch(), Speaker.of(new UUID(1, 3), false).pitch());
    }

    @Test
    void questionsRise() {
        assertTrue(lastPitch("You are here?") > lastPitch("You are here.") * 1.2);
    }

    private static float lastPitch(String text) {
        Score score = Score.of(text, LOW, 1600);
        return score.steps[(score.count - 12) * Score.FIELDS + 1];
    }

    @Test
    void longLinesAreCutShort() {
        assertTrue(Score.of("many words ".repeat(100), LOW, 1600).count <= 1600);
    }

    @Test
    void speaksOnTheGpu() {
        assumeTrue(GpuRuntime.isAvailable());
        SpeechSynthesiser synthesiser = new SpeechSynthesiser();
        short[] first = synthesiser.speak("Run, everyone! The storm is coming!", LOW);
        assertEquals(2.5, first.length / (double) SpeechSynthesiser.RATE, 1);
        // The pitch must come out as asked for, measured at the first harmonic of a steady vowel.
        Score score = Score.of("aaaaaa.", LOW, 1600);
        short[] vowel = synthesiser.speak("aaaaaa.", LOW);
        int step = 40;
        float pitch = score.steps[step * Score.FIELDS + 1];
        int from = step * VoiceKernels.SAMPLES_PER_STEP;
        assertTrue(strength(vowel, from, pitch) > 5 * strength(vowel, from, pitch * 1.5));
        assertArrayEquals(first, synthesiser.speak("Run, everyone! The storm is coming!", LOW));
        assertEquals(0, synthesiser.speak("?!", LOW).length);
        assertFalse(synthesiser.speak("many words ".repeat(100), LOW).length > SpeechSynthesiser.MAX_SECONDS * SpeechSynthesiser.RATE);
    }

    private static double strength(short[] samples, int from, double hz) {
        double re = 0;
        double im = 0;
        int count = 2400;
        for (int i = 0; i < count; i++) {
            double turn = 2 * Math.PI * hz * i / SpeechSynthesiser.RATE;
            double window = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / count);
            re += samples[from + i] * window * Math.cos(turn);
            im += samples[from + i] * window * Math.sin(turn);
        }
        return Math.hypot(re, im);
    }

    @Test
    void theModelKnowsEverySoundInTheExtraWords() {
        WordSounds.extra().forEach((word, sounds) -> sounds.codePoints().forEach(c -> assertTrue(
                com.qxotic.jinfer.models.inflect2.Inflect2.SYMBOLS.contains(Character.toString(c)), word)));
    }

    @Test
    void resamplingShortensALineByTheSameRatio() {
        float[] out = ModelVoice.resample(new float[2400], 1.2);
        assertEquals(2000, out.length);
    }

    @Test
    void loudnessCountsBothDirections() {
        assertEquals(32768, Hearing.loudest(new short[] {3, Short.MIN_VALUE, 200}));
        assertEquals(0, Hearing.loudest(new short[0]));
    }
}
