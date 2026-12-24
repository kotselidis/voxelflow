"""Composes the film's music and storm, so that no recording by anybody else is needed. Needs numpy."""
import numpy as np

RATE = 48000
BEAT = 60 / 96
BAR = 4 * BEAT
rng = np.random.default_rng(4)


def hz(note):
    return 440 * 2 ** ((note - 69) / 12)


def clock(seconds):
    return np.arange(int(seconds * RATE)) / RATE


def band(x, low, high):
    """Keeps the frequencies between low and high, with soft edges."""
    size = 1 << int(np.ceil(np.log2(len(x))))
    f = np.fft.rfftfreq(size, 1 / RATE)
    gain = 1 / (1 + (f / high) ** 4)
    if low > 0:
        gain *= 1 - 1 / (1 + (f / low) ** 4)
    return np.fft.irfft(np.fft.rfft(x, size) * gain, size)[:len(x)]


def swell(n, attack, release):
    t = np.arange(n) / RATE
    return np.clip(t / attack, 0, 1) * np.clip((n / RATE - t) / release, 0, 1)


class Mix:
    def __init__(self, seconds):
        self.dry = np.zeros((int(seconds * RATE) + 4 * RATE, 2))
        self.wet = np.zeros_like(self.dry)

    def add(self, at, sound, level=1.0, pan=0.0, echo=0.3):
        i = int(at * RATE)
        if i < 0 or i >= len(self.dry):
            return
        sound = sound[:len(self.dry) - i]
        for side, gain in enumerate((np.cos((pan + 1) * np.pi / 4), np.sin((pan + 1) * np.pi / 4))):
            self.dry[i:i + len(sound), side] += sound * level * gain
            self.wet[i:i + len(sound), side] += sound * level * gain * echo

    def finish(self):
        t = clock(2.8)
        out = self.dry.copy()
        size = 1 << int(np.ceil(np.log2(len(out) + len(t))))
        for side in range(2):
            room = rng.normal(size=len(t)) * np.exp(-t * 2.4)
            room = band(room, 180, 5000)
            room /= np.sqrt(np.sum(room ** 2))
            out[:, side] += np.fft.irfft(np.fft.rfft(self.wet[:, side], size) * np.fft.rfft(room, size), size)[:len(out)]
        return out


def strings(note, seconds, bright=1400):
    n = int(seconds * RATE)
    t = np.arange(n) / RATE
    x = np.zeros(n)
    for detune in (-0.09, -0.04, 0.05, 0.1):
        f = hz(note + detune)
        phase = 2 * np.pi * (f * t + 0.0015 * f / 5 * np.sin(2 * np.pi * 5 * t + detune * 40)) + rng.uniform(0, 6)
        for k in range(1, 12):
            if f * k < 9000:
                x += np.sin(k * phase) / k
    return band(x, 60, bright) * swell(n, min(0.5, seconds / 3), min(0.7, seconds / 3)) * 0.12


def pluck(note, seconds=1.6, hard=1.0):
    t = clock(seconds)
    f = hz(note)
    x = sum(np.sin(2 * np.pi * f * k * t) * np.exp(-t * (2.2 + 1.7 * k)) * hard ** (k - 1) / k for k in range(1, 7))
    return x * np.clip(t / 0.004, 0, 1) * np.clip((seconds - t) / 0.1, 0, 1) * 0.35


def bass(note, seconds):
    t = clock(seconds)
    f = hz(note)
    return np.tanh(1.6 * (np.sin(2 * np.pi * f * t) + 0.3 * np.sin(4 * np.pi * f * t))) * swell(len(t), 0.01, 0.12) * 0.4


def drum(low=48, seconds=0.9):
    t = clock(seconds)
    x = np.sin(2 * np.pi * (low * t + 9 * (1 - np.exp(-t * 28)) / 2.8)) * np.exp(-t * 5.5)
    return x + 0.25 * band(rng.normal(size=len(t)), 100, 900) * np.exp(-t * 30)


def shaker():
    t = clock(0.09)
    return band(rng.normal(size=len(t)), 5000, 14000) * np.exp(-t * 55) * np.clip(t / 0.008, 0, 1)


def riser(seconds):
    n = int(seconds * RATE)
    return band(rng.normal(size=n), 400, 5000) * np.linspace(0, 1, n) ** 3 * 0.35


# Chords as notes from the bass up. D is home.
D, BM, G, A = (38, [62, 66, 69]), (35, [62, 66, 71]), (43, [62, 67, 71]), (45, [61, 64, 69])
DM, BB, GM, A7 = (38, [62, 65, 69]), (34, [62, 65, 70]), (43, [62, 67, 70]), (45, [61, 67, 69])
MOODS = {
    # chords, strings, plucks, pulse, drums
    "grand": ([D, BM, G, A], 1.0, 0.7, 0.8, 0.9),
    "sunny": ([D, G, BM, G], 0.35, 1.0, 0.0, 0.0),
    "rush": ([DM, BB, GM, A7], 0.7, 0.5, 1.0, 0.8),
    "still": ([GM, DM], 0.45, 0.25, 0.0, 0.0),
    "sly": ([DM, GM, DM, A7], 0.2, 0.8, 0.0, 0.0),
    "storm": ([DM, BB, GM, A7], 1.0, 0.0, 0.7, 1.0),
    "chase": ([DM, DM, BB, A7], 0.8, 0.6, 1.0, 1.0),
    "proud": ([D, A, BM, G], 0.9, 0.9, 0.6, 0.55),
}


def music(sections, end):
    """sections: (start, mood) in order."""
    mix = Mix(end)
    for i, (start, mood) in enumerate(sections):
        stop = sections[i + 1][0] if i + 1 < len(sections) else end
        chords, pad, picked, pulse, drums = MOODS[mood]
        bar = 0
        at = start
        while at < stop - 0.2:
            root, notes = chords[bar % len(chords)]
            length = min(BAR, stop - at)
            for k, note in enumerate(notes):
                mix.add(at, strings(note, length + 0.6, 1100 if mood in ("storm", "still") else 1900), 0.42 * pad, (k - 1) * 0.6, 0.6)
            mix.add(at, strings(root + 12, length + 0.5, 700), 0.5 * pad, 0, 0.4)
            for step in range(8):
                when = at + step * BEAT / 2
                if when >= stop - 0.05:
                    break
                if picked:
                    pattern = [0, 1, 2, 1, 0, 2, 1, 2] if mood != "sly" else [0, None, 1, None, None, 2, None, 1]
                    if pattern[step] is not None:
                        note = notes[pattern[step]] + (12 if step in (2, 5) or mood == "sunny" else 0)
                        mix.add(when, pluck(note, 1.6, 0.5 if mood == "still" else 0.9), 0.36 * picked, np.sin(step * 2.1) * 0.5, 0.5)
                if pulse:
                    mix.add(when, bass(root, BEAT / 2 * 0.9), 0.42 * pulse, 0, 0.05)
                    mix.add(when, shaker(), 0.10 * pulse * (1.4 if step % 2 else 0.8), 0.35, 0.1)
                if drums and step in ((0, 3, 6) if mood in ("chase", "rush") else (0, 4) if bar % 2 else (0, 4, 7)):
                    mix.add(when, drum(), 0.62 * drums, 0, 0.35)
            at += BAR
            bar += 1
        if i + 1 < len(sections) and sections[i + 1][1] in ("rush", "storm", "chase", "proud", "grand") and stop - start > 3:
            mix.add(stop - 1.6, riser(1.6), 0.5, 0, 0.4)
    # Comes to rest on the home chord.
    for k, note in enumerate([38, 50, 57, 62, 66, 69]):
        mix.add(end - 0.2, strings(note, 3.6, 1500), 0.4, (k % 3 - 1) * 0.5, 0.7)
    return mix.finish()


def storm(start, stop, strikes, length):
    """Rain from start to stop, with thunder a moment after each strike."""
    out = np.zeros((length, 2))
    n = int((stop - start) * RATE)
    if n > 0:
        fade = swell(n, 5, 0.25)
        i = int(start * RATE)
        for side in range(2):
            noise = rng.normal(size=n)
            rain = band(noise, 900, 9000) * 0.05 + band(rng.normal(size=n), 120, 700) * 0.04
            out[i:i + n, side] += rain * fade
    for strike in strikes:
        t = clock(5)
        for side in range(2):
            crack = band(rng.normal(size=len(t)), 300, 6000) * np.exp(-t * 16) * 0.8
            rumble = band(rng.normal(size=len(t)), 25, 160) * (np.exp(-t * 0.95) * (1 + 0.7 * np.sin(t * 9 + side) * np.exp(-t * 0.5)))
            x = (crack + rumble * 2.2) * np.clip(t / 0.01, 0, 1) * np.clip((5 - t) / 0.8, 0, 1) * 0.5
            i = int((strike + 0.45) * RATE)
            # Nothing carries over into a scene without a storm.
            m = max(0, min(len(x), length - i, int((stop - strike - 0.45) * RATE)))
            if m:
                tail = np.clip((m - np.arange(m)) / (0.3 * RATE), 0, 1)
                out[i:i + m, side] += x[:m] * tail
    return out


def soundtrack(sections, rain, strikes, end):
    x = music(sections, end)
    weather = storm(rain[0], rain[1], strikes, len(x))
    # The music makes room for the storm.
    duck = np.ones(len(x))
    a, b = int(rain[0] * RATE), int(rain[1] * RATE)
    duck[a:b] = 0.75
    x = x / np.max(np.abs(x)) * 0.8
    x = np.tanh((x * duck[:, None] + weather) * 1.25)
    out = x[:int((end + 3.0) * RATE)]
    fade = int(1.5 * RATE)
    out[-fade:] *= np.linspace(1, 0, fade)[:, None]
    return out / np.max(np.abs(out)) * 0.89
