package io.github.kotselidis.voxelflow.voice;

/**
 * One speech sound: the three resonances of the mouth in Hz, how loud the voice is, and the middle, width and
 * loudness of any hiss.
 */
record Sound(float f1, float f2, float f3, float voice, float hiss, float hissWidth, float breath, int millis) {
    static final Sound SILENCE = new Sound(500, 1500, 2500, 0, 3000, 1500, 0, 60);

    private static Sound vowel(int f1, int f2, int f3, int millis) {
        return new Sound(f1, f2, f3, 1, 3000, 1500, 0, millis);
    }

    private static Sound voiced(int f1, int f2, int f3, double voice, int millis) {
        return new Sound(f1, f2, f3, (float) voice, 3000, 1500, 0, millis);
    }

    private static Sound hiss(int middle, int width, double voice, double breath, int millis) {
        return new Sound(300, 1600, 2600, (float) voice, middle, width, (float) breath, millis);
    }

    /** Sounds are written as one letter each; see {@link Pronunciation}. */
    static Sound of(char c) {
        return switch (c) {
            case 'i' -> vowel(300, 2250, 3000, 120);  // see
            case 'I' -> vowel(400, 1950, 2550, 75);   // sit
            case 'e' -> vowel(550, 1800, 2500, 90);   // bed
            case 'a' -> vowel(690, 1680, 2450, 105);  // cat
            case 'A' -> vowel(720, 1120, 2450, 125);  // father
            case 'o' -> vowel(570, 860, 2400, 120);   // thought
            case 'O' -> vowel(450, 900, 2350, 80);    // first half of "go"
            case 'u' -> vowel(320, 900, 2250, 115);   // too
            case 'U' -> vowel(440, 1050, 2250, 70);   // book
            case 'V' -> vowel(620, 1200, 2450, 80);   // cup
            case '@' -> vowel(500, 1400, 2450, 50);   // about
            case 'R' -> vowel(470, 1300, 1650, 110);  // bird
            case 'r' -> voiced(330, 1150, 1500, 0.7, 60);
            case 'l' -> voiced(350, 1050, 2800, 0.65, 60);
            case 'w' -> voiced(300, 650, 2200, 0.6, 60);
            case 'y' -> voiced(280, 2250, 2950, 0.6, 50);
            case 'm' -> voiced(260, 1000, 2200, 0.4, 75);
            case 'n' -> voiced(260, 1650, 2500, 0.4, 65);
            case 'N' -> voiced(260, 2100, 2700, 0.4, 75);
            case 'z' -> hiss(5800, 1300, 0.35, 0.3, 75);
            case 's' -> hiss(6200, 1300, 0, 0.55, 95);
            case 'S' -> hiss(3100, 900, 0, 0.6, 100);
            case 'Z' -> hiss(3100, 900, 0.35, 0.35, 75);
            case 'f' -> hiss(4800, 3000, 0, 0.2, 85);
            case 'v' -> hiss(4800, 3000, 0.4, 0.1, 55);
            case 'T' -> hiss(5400, 3000, 0, 0.17, 80);
            case 'D' -> hiss(5400, 3000, 0.45, 0.07, 45);
            case 'h' -> hiss(1700, 1300, 0, 0.25, 55);
            case 'p' -> hiss(1100, 700, 0, 0.5, 22);
            case 't' -> hiss(4600, 1300, 0, 0.65, 24);
            case 'k' -> hiss(2100, 700, 0, 0.6, 28);
            case 'b' -> hiss(900, 600, 0.5, 0.25, 18);
            case 'd' -> hiss(3900, 1300, 0.5, 0.3, 18);
            case 'g' -> hiss(1900, 700, 0.5, 0.3, 22);
            // The mouth closes before each of the above.
            case '-' -> new Sound(300, 1500, 2500, 0, 3000, 1500, 0, 42);
            case '=' -> new Sound(230, 1200, 2300, 0.18f, 3000, 1500, 0, 40);
            case ' ' -> new Sound(500, 1500, 2500, 0, 3000, 1500, 0, 28);
            case ',' -> new Sound(500, 1500, 2500, 0, 3000, 1500, 0, 170);
            case '.' -> new Sound(500, 1500, 2500, 0, 3000, 1500, 0, 260);
            default -> SILENCE;
        };
    }

    boolean isVowel() {
        return voice == 1;
    }
}
