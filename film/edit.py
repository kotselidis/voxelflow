"""Adds titles, explanations, light and sound to a recording of the story scene.

    python3 film/edit.py [--gpu "Apple M4 Pro, through Metal"]   the whole story, and a short cut of it
    python3 film/edit.py --live                                  an unbroken live take, with nothing but its voices added

Reads story.mp4 and story.json, or live.mp4 and live.json, from mod/build/demo/film and writes the results next to them.
Every number shown was measured in that recording, except those marked as benchmarks, which come from the README.
Needs ffmpeg, and Python with numpy and Pillow.
"""
import argparse
import json
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

import sound

ROOT = Path(__file__).resolve().parent.parent
W, H = 2560, 1440
FONTS = ["/System/Library/Fonts/Avenir Next.ttc", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"]
WHITE, SOFT, DARK = (255, 255, 255, 255), (205, 212, 224, 255), (12, 15, 24)
TECH = {
    "TornadoVM": ((255, 146, 64), "Java on the GPU"),
    "jitllm": ((64, 214, 196), "Language models in Java"),
    "jitNN": ((178, 148, 255), "Neural networks in Java"),
    "jinfer": ((116, 186, 255), "Speech in Java"),
}


def font(size, weight="regular"):
    path = next(f for f in FONTS if Path(f).exists())
    index = {"bold": 0, "medium": 5, "regular": 7, "demi": 2}[weight] if path.endswith(".ttc") else 0
    return ImageFont.truetype(path, size, index=index)


def canvas():
    image = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    return image, ImageDraw.Draw(image)


def shadowed(d, xy, text, f, fill=WHITE, anchor="mm"):
    for dx, dy in ((0, 4), (3, 3), (-3, 3), (0, -2)):
        d.multiline_text((xy[0] + dx, xy[1] + dy), text, font=f, fill=(0, 0, 0, 150), anchor=anchor, align="center", spacing=18)
    d.multiline_text(xy, text, font=f, fill=fill, anchor=anchor, align="center", spacing=18)


def title(text):
    image, d = canvas()
    shadowed(d, (W / 2, H * 0.42), text, font(104, "bold"))
    return image


def speech(text):
    image, d = canvas()
    size = 58
    while d.textlength(text, font=font(size, "demi")) > W - 300:
        size -= 2
    f = font(size, "demi")
    width = d.textlength(text, font=f)
    d.rounded_rectangle((W / 2 - width / 2 - 44, H * 0.765 - 52, W / 2 + width / 2 + 44, H * 0.765 + 52), 26, fill=(*DARK, 165))
    d.text((W / 2, H * 0.765), text, font=f, fill=WHITE, anchor="mm")
    return image


def strip(tech, headline, detail, value=None, unit=None, meters=None):
    """The bar along the bottom: which technology is at work, on what, and what was measured."""
    colour, role = TECH[tech]
    image, d = canvas()
    top = H - 190
    d.rectangle((0, top, W, H), fill=(*DARK, 215))
    d.rectangle((0, top, W, top + 6), fill=(*colour, 255))
    d.text((90, top + 78), tech, font=font(66, "bold"), fill=(*colour, 255), anchor="lm")
    d.text((92, top + 138), role, font=font(32, "medium"), fill=SOFT, anchor="lm")
    d.rectangle((560, top + 44, 563, H - 40), fill=(255, 255, 255, 60))
    d.text((620, top + 78), headline, font=font(48, "demi"), fill=WHITE, anchor="lm")
    d.text((620, top + 138), detail, font=font(34, "regular"), fill=SOFT, anchor="lm")
    if value:
        d.text((W - 90, top + 76), value, font=font(76, "bold"), fill=WHITE, anchor="rm")
        d.text((W - 92, top + 142), unit, font=font(30, "medium"), fill=SOFT, anchor="rm")
    if meters:
        for i, (name, count, of) in enumerate(meters):
            y = top + 72 + i * 62
            d.text((W - 800, y), name, font=font(34, "medium"), fill=SOFT, anchor="rm")
            d.rounded_rectangle((W - 775, y - 15, W - 315, y + 15), 15, fill=(255, 255, 255, 45))
            if count:
                d.rounded_rectangle((W - 775, y - 15, W - 775 + max(30, 460 * count / of), y + 15), 15, fill=(*colour, 255))
            d.text((W - 90, y), f"{count} of {of}", font=font(38, "bold"), fill=WHITE, anchor="rm")
    return image


def box(d, area, colour=None, fill=(24, 29, 43, 235)):
    d.rounded_rectangle(area, 34, fill=fill, outline=(*colour, 255) if colour else (255, 255, 255, 70), width=5)


def card_process(gpu, jar, has_model_voice):
    image, d = canvas()
    d.text((W / 2, 170), "How it runs", font=font(92, "bold"), fill=WHITE, anchor="mm")
    d.text((W / 2, 262), "One Java process, from the game to the GPU", font=font(46, "medium"), fill=SOFT, anchor="mm")
    box(d, (150, 370, W - 150, 760))
    d.text((210, 430), "Minecraft with one mod jar", font=font(46, "demi"), fill=WHITE, anchor="lm")
    d.text((W - 210, 430), f"{jar:.1f} MB", font=font(46, "bold"), fill=WHITE, anchor="rm")
    parts = [("Crowds" if has_model_voice else "Crowds and voices", "Routes for thousands", "TornadoVM"),
             ("jitllm", "Understands and talks", "jitllm"), ("jitNN", "Learns whom to trust", "jitNN")]
    if has_model_voice:
        parts.append(("jinfer", "Speaks out loud", "jinfer"))
    step = (W - 390) / len(parts)
    for i, (name, what, tech) in enumerate(parts):
        colour, x, w = TECH[tech][0], 210 + i * step, step - 30
        box(d, (x, 495, x + w, 710), colour)
        d.text((x + w / 2, 570), name, font=font(60, "bold"), fill=(*colour, 255), anchor="mm")
        d.text((x + w / 2, 645), what, font=font(38, "medium"), fill=WHITE, anchor="mm")
        d.polygon([(x + w / 2 - 25, 785), (x + w / 2 + 25, 785), (x + w / 2, 825)], fill=(*colour, 255))
    right = 210 + 3 * step - 30 if has_model_voice else W - 150
    middle, orange = (150 + right) / 2, TECH["TornadoVM"][0]
    box(d, (150, 850, right, 1040), orange)
    d.text((middle, 915), "TornadoVM", font=font(64, "bold"), fill=(*orange, 255), anchor="mm")
    d.text((middle, 988), "Compiles their Java code into GPU code while the game runs", font=font(42, "medium"), fill=WHITE, anchor="mm")
    d.polygon([(middle - 30, 1064), (middle + 30, 1064), (middle, 1110)], fill=(*orange, 255))
    box(d, (150, 1134, right, 1290))
    d.text((middle, 1190), "One GPU, shared with the game's graphics", font=font(50, "demi"), fill=WHITE, anchor="mm")
    d.text((middle, 1248), f"Filmed on: {gpu}. TornadoVM also targets CUDA and OpenCL.", font=font(34, "medium"), fill=SOFT, anchor="mm")
    if has_model_voice:
        blue, centre = TECH["jinfer"][0], (right + 30 + W - 150) / 2
        box(d, (right + 30, 850, W - 150, 1290), blue)
        d.text((centre, 1010), "CPU", font=font(64, "bold"), fill=(*blue, 255), anchor="mm")
        d.multiline_text((centre, 1130), "Java's Vector API,\nin the same process", font=font(40, "medium"), fill=WHITE, anchor="mm",
                         align="center", spacing=12)
    return image


def card_merits(columns):
    image, d = canvas()
    d.text((W / 2, 170), "What each one brings", font=font(92, "bold"), fill=WHITE, anchor="mm")
    for i, (tech, points, value, unit) in enumerate(columns):
        colour, role = TECH[tech]
        x = 110 + i * 790
        box(d, (x, 290, x + 760, 1290), colour)
        d.text((x + 60, 385), tech, font=font(78, "bold"), fill=(*colour, 255), anchor="lm")
        d.text((x + 62, 460), role, font=font(40, "medium"), fill=SOFT, anchor="lm")
        for j, point in enumerate(points):
            y = 575 + j * 128
            d.ellipse((x + 62, y - 9, x + 80, y + 9), fill=(*colour, 255))
            d.multiline_text((x + 108, y), point, font=font(40, "medium"), fill=WHITE, anchor="lm", spacing=8)
        d.rectangle((x + 60, 985, x + 700, 988), fill=(255, 255, 255, 60))
        d.text((x + 60, 1075), value, font=font(104, "bold"), fill=WHITE, anchor="lm")
        d.multiline_text((x + 62, 1195), unit, font=font(34, "medium"), fill=SOFT, anchor="lm", spacing=8)
    return image


def card_jar(jar, runtime, model, has_model_voice):
    image, d = canvas()
    d.text((W / 2, 200), "Small enough to share", font=font(92, "bold"), fill=WHITE, anchor="mm")
    rows = [(f"{jar:.1f} MB", "One mod jar", "Game code, jitllm, jitNN and jinfer together" if has_model_voice else "Game code, jitllm and jitNN together", TECH["jitllm"][0]),
            (f"{runtime:.1f} MB", "TornadoVM beside it", "Java jars only, with no native libraries", TECH["TornadoVM"][0]),
            (f"{model:.1f} GB", "Two models on your own disk" if has_model_voice else "One model file",
             "Granite 4.0 1B for words, Inflect Micro v2 for voices" if has_model_voice else "Granite 4.0 1B, stored on your own disk", (150, 170, 200))]
    for i, (size, name, what, colour) in enumerate(rows):
        y = 330 + i * 235
        box(d, (330, y, W - 330, y + 205), colour)
        d.text((880, y + 102), size, font=font(100, "bold"), fill=(*colour, 255), anchor="rm")
        d.text((960, y + 72), name, font=font(56, "demi"), fill=WHITE, anchor="lm")
        d.text((960, y + 142), what, font=font(40, "medium"), fill=SOFT, anchor="lm")
    d.text((W / 2, 1160), "No Python.   No cloud.   No C++ to build.", font=font(72, "bold"), fill=WHITE, anchor="mm")
    return image


def card_end(has_model_voice):
    image, d = canvas()
    d.text((W / 2, 480), "Crowds, conversation and learning.", font=font(100, "bold"), fill=WHITE, anchor="mm")
    d.text((W / 2, 610), "All in Java, all in one process.", font=font(100, "bold"), fill=WHITE, anchor="mm")
    f, gap = font(82, "bold"), 110
    techs = [t for t in TECH if t != "jinfer" or has_model_voice]
    x = W / 2 - (sum(d.textlength(t, font=f) for t in techs) + (len(techs) - 1) * gap) / 2
    for tech in techs:
        colour = TECH[tech][0]
        d.text((x, 800), tech, font=f, fill=(*colour, 255), anchor="lm")
        x += d.textlength(tech, font=f) + gap
    d.multiline_text((W / 2, 1200), "Scenes are staged and waiting is cut out. The villagers' key lines, their learning and the timings are live.\n"
                     "Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.",
                     font=font(32, "medium"), fill=SOFT, anchor="mm", align="center", spacing=16)
    return image


def megabytes(files):
    return sum(f.stat().st_size for f in files) / 1e6


def model_voice(events):
    return any(e["what"] == "voices" and e["model"] for e in events)


def plan(events, args):
    """Returns (from, to, picture) for everything laid over the film, the parts of the music, and the storm."""
    at = {}
    for e in events:
        at.setdefault(e["what"], []).append(e)
    first = {k: v[0]["at"] for k, v in at.items()}
    warnings, replies, learned = at["warning"], at["reply"], at["learned"]
    crowd = at["crowd"][0]
    has_model_voice = model_voice(events)
    layers = []

    def show(start, stop, image):
        layers.append((start, stop, image))

    def meters(e):
        return [("TornadoVM", e["storm"], e["villagers"]), ("Monsters", e["monsters"], e["villagers"])]

    show(first["crowd"] + 1, first["village"] - 0.4, strip(
        "TornadoVM", f"One route map guides all {crowd['villagers']:,} villagers",
        "The solver is plain Java, compiled for the GPU while the game runs", f"{crowd['ms']:.0f} ms", "to solve 512 × 512 blocks"))
    show(first["village"] + 0.4, first["village"] + 4.6, title("The Traveller Who Cried TornadoVM"))
    show(first["empty"] + 0.5, first["empty"] + 4, title("No TornadoVM came."))
    show(first["later"] + 0.2, first["later"] + 2.4, title("Later that day"))
    show(first["much later"] + 0.2, first["much later"] + 3.4, title("One more false TornadoVM\nand one real zombie attack later"))

    tellings = at["telling"]
    ordinal = ["first", "second", "third", "fourth", "fifth", "sixth", "seventh"]
    show(first["rumour"], tellings[0]["at"] - 0.3, speech(f"“{at['rumour'][0]['text']}”"))
    show(first["rumour"] + 0.3, tellings[0]["at"], strip(
        "jitllm", "One villager hears a rumour", "No script: the language model makes up every retelling, live, in one unbroken shot"))
    for i, t in enumerate(tellings):
        stop = tellings[i + 1]["at"] if i + 1 < len(tellings) else first["rumour over"]
        show(t["at"] + 0.1, stop - 0.1, speech(f"“{t['text']}”"))
        show(t["at"], stop, strip("jitllm", f"The {ordinal[i]} retelling", f"It began as: “{at['rumour'][0]['text']}”",
                                  f"{i + 1} of {len(tellings)}", "retellings"))

    said = ["A language model reads the warning and decides what to do", "It remembers being fooled, and answers for itself",
            "Another TornadoVM? By now it knows better", "The same model, a different danger"]
    for w, r, headline in zip(warnings, replies, said):
        show(w["at"] - 0.3, max(r["at"], w["at"] + 2.4), speech(f"“{w['text']}”"))
        detail = "Granite 4.0 1B, running inside the game on the same GPU that draws it"
        show(w["at"] + 0.2, r["at"], strip("jitllm", headline, detail, "…", "thinking"))
        show(r["at"], r["at"] + 2.6, strip("jitllm", headline, detail, f"{r['seconds']:.1f} s", "to decide and answer"))
    show(first["spread"] + 0.6, first["empty"] - 0.3, strip(
        "jinfer" if has_model_voice else "jitllm", "The word spreads from villager to villager", "jinfer runs the speech model inside the game" if has_model_voice else "The first five to react find their own words; the rest use stock lines",
        f"{np.median([v['ms'] for v in at['voice']]):.0f} ms", "to speak a line, on the CPU" if has_model_voice else "to speak a line, on the GPU"))
    show(first["angry"] + 1, first["angry"] + 6.5, strip(
        "jitNN", "Every villager has a small neural network of its own", "All 50 have just learned from the lie, trained together on the GPU",
        f"{learned[0]['ms']} ms", "to train 50 networks"))
    show(first["angry"] + 6.5, first["angry"] + 12.8, strip(
        "jitNN", "Who would still believe the traveller?", "Cloud and skull: each one's own trust, red to green", meters=meters(learned[0])))
    show(learned[1]["at"] + 0.3, learned[1]["at"] + 7.5, strip(
        "jitNN", "The warning was true: trust returns", f"Retrained in {learned[1]['ms']} ms while everyone runs", meters=meters(learned[1])))
    show(learned[2]["at"] + 0.2, warnings[2]["at"], strip(
        "jitNN", "They know which warnings to doubt", "Believing a warning about…", meters=meters(learned[2])))
    show(first["everyone runs"] + 0.6, first["zombies"] - 0.2, strip(
        "jitNN", "No zombies in sight: they run on trust", "Learned from experience, during this game", meters=meters(learned[2])))

    start = first["explainer"]
    jar = megabytes(f for f in (ROOT / "mod/build/libs").glob("mod-*.jar") if "sources" not in f.name)
    runtime = megabytes((ROOT / "build/gpu").glob("*.jar"))
    reply = np.mean([r["seconds"] for r in replies])
    merits = [
        ("TornadoVM", ["GPU kernels written in Java", "Routes, language and learning,\nall on one GPU" if has_model_voice else "Routes, voices, language and\nlearning, all on one GPU", "Metal, CUDA and OpenCL\nfrom the same source"],
         "4.4×", "faster than our CPU solver on a map of\n1024 × 1024 blocks (benchmark)"),
        ("jitllm", ["Runs GGUF language models\nin Java", "Shares the GPU with the game", "Nothing you say leaves\nthe computer"],
         f"{reply:.1f} s", "to decide and answer,\naverage in this film"),
        ("jitNN", ["Trains neural networks\nin Java", "50 small networks in one batch", "Learns while you play"],
         f"{np.median([e['ms'] for e in learned]):.0f} ms", "to train 50 networks,\nmedian in this film"),
    ]
    show(start + 0.8, start + 9, card_process(args.gpu, jar, has_model_voice))
    show(start + 9, start + 17.5, card_merits(merits))
    show(start + 17.5, start + 23.5, card_jar(jar, runtime, (args.model_bytes + (20.3e6 if has_model_voice else 0)) / 1e9, has_model_voice))
    show(start + 23.5, first["end"] + 1, card_end(has_model_voice))

    music = [(0, "grand"), (first["village"], "sunny"), (first["rumour"], "sly"), (first["first warning"], "sunny"), (replies[0]["at"], "rush"), (first["empty"], "still"), (first["angry"], "sly"),
             (first["storm"] + 1.5, "storm"), (first["much later"], "sly"), (replies[3]["at"], "chase"), (start, "proud")]
    return layers, music, (first["storm"], first["much later"]), [e["at"] for e in at["lightning"]], start, first["end"]


def read_voice(path):
    with wave.open(str(path)) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), "<i2") / 32768
        rate = w.getframerate()
    # The recording rate divides evenly into the film's.
    return np.interp(np.arange(len(x) * sound.RATE // rate) * rate / sound.RATE, np.arange(len(x)), x)


def add_voices(track, voices, folder):
    """Lays the villagers' voices over the music, which makes way for them."""
    spoken = np.zeros_like(track)
    for v in voices:
        if not (folder / v["file"]).exists():
            continue
        x = read_voice(folder / v["file"])
        i = int(v["at"] * sound.RATE)
        if i < 0 or i >= len(track):
            continue
        x = x[:len(track) - i] * 0.55 * min(1, 7 / max(v["distance"], 1))
        turn = (v["pan"] * 0.7 + 1) * np.pi / 4
        spoken[i:i + len(x), 0] += x * np.cos(turn) * 1.4
        spoken[i:i + len(x), 1] += x * np.sin(turn) * 1.4
    # Many at once must not drown everything.
    step = sound.RATE // 50
    size = np.array([np.abs(spoken[i:i + step]).max() for i in range(0, len(spoken), step)])
    size = np.convolve(size, np.ones(25) / 25, "same")
    level = np.interp(np.arange(len(track)), np.arange(len(size)) * step, size)[:, None]
    spoken /= np.maximum(1, level / 0.5)
    mixed = track * (1 - 0.6 * np.clip(level / 0.15, 0, 1)) + spoken
    return np.tanh(mixed * 1.1) / 1.1


def write_sound(path, track):
    with wave.open(str(path), "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(sound.RATE)
        w.writeframes((np.clip(track, -1, 1) * 32767).astype("<i2").tobytes())


def render(film, track, layers, explainer, end, out, share):
    """Puts the pictures and the sound on the film. The picture steps back behind the explainer, from that time on."""
    with tempfile.TemporaryDirectory() as folder:
        folder = Path(folder)
        write_sound(folder / "sound.wav", track)
        inputs = ["-i", str(film), "-i", str(folder / "sound.wav")]
        # Bright areas glow, colours are a little richer, and corners darker.
        steps = [f"[0:v]scale={W}:{H}:flags=lanczos,eq=contrast=1.04:saturation=1.1:gamma=1.14,format=gbrp,split[a][b]",
                 f"[b]scale={W // 4}:{H // 4},curves=all='0/0 0.62/0 1/0.75',gblur=sigma=9,scale={W}:{H},format=gbrp[glow]",
                 "[a][glow]blend=all_mode=screen:all_opacity=0.3,format=yuv420p,vignette=angle=PI/10[lit]",
                 f"[lit]gblur=sigma=14:enable='gte(t,{explainer + 0.4:.2f})',"
                 f"eq=brightness=-0.24:saturation=0.75:enable='gte(t,{explainer + 0.4:.2f})'[v0]"]
        for i, (start, stop, image) in enumerate(layers):
            path = folder / f"{i}.png"
            image.save(path)
            inputs += ["-loop", "1", "-framerate", "60", "-t", f"{stop - start:.3f}", "-i", str(path)]
            fade = min(0.35, (stop - start) / 4)
            steps.append(f"[{i + 2}:v]format=rgba,fade=in:st=0:d={fade:.2f}:alpha=1,fade=out:st={stop - start - fade:.2f}:d={fade:.2f}:alpha=1,"
                         f"setpts=PTS+{start:.3f}/TB[l{i}]")
            steps.append(f"[v{i}][l{i}]overlay=eof_action=pass:enable='between(t,{start:.3f},{stop:.3f})'[v{i + 1}]")
        steps.append(f"[v{len(layers)}]fade=in:st=0:d=0.5,fade=out:st={end - 1.2:.2f}:d=1.1,format=yuv420p[out]")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", *inputs, "-filter_complex", ";".join(steps), "-map", "[out]", "-map", "1:a",
                        "-t", f"{end:.2f}", "-c:v", "libx264", "-preset", "fast", "-crf", "18", "-c:a", "aac", "-b:a", "256k",
                        "-movflags", "+faststart", str(out)], check=True)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(out), "-vf", "scale=1920:1080:flags=lanczos,fps=30", "-c:v", "libx264",
                    "-preset", "medium", "-crf", "27", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart",
                    str(share)], check=True)


def short_plan(events, args):
    """The best 40 seconds, in a different order. Returns the pieces of film to join, and the rest as for plan()."""
    at = {}
    for e in events:
        at.setdefault(e["what"], []).append(e)
    first = {k: v[0]["at"] for k, v in at.items()}
    warnings, replies, learned, tellings = at["warning"], at["reply"], at["learned"], at["telling"]
    pieces, layers, music = [], [], []

    def piece(start, stop, mood=None):
        """Returns where film time zero falls in the new cut."""
        begins = sum(b - a for a, b in pieces)
        pieces.append((start, stop))
        if mood:
            music.append((begins, mood))
        return begins - start

    def show(offset, start, stop, image):
        layers.append((start + offset, stop + offset, image))

    trust = [("TornadoVM", learned[2]["storm"], learned[2]["villagers"]), ("Monsters", learned[2]["monsters"], learned[2]["villagers"])]
    w, a = warnings[2]["at"], replies[2]["at"]
    o = piece(w - 0.4, a + 2.6, "sly")
    show(o, w - 0.3, a, speech(f"“{warnings[2]['text']}”"))
    show(o, w - 0.3, a + 2.6, strip("jitNN", "They no longer believe in TornadoVMs", "Learned from experience, during this game", meters=trust))
    w, a, z = warnings[3]["at"], replies[3]["at"], first["zombies"]
    o = piece(w - 0.2, a + 5.2, "chase")
    show(o, w - 0.1, a + 0.4, speech(f"“{warnings[3]['text']}”"))
    show(o, w, a + 5.2, strip("jitNN", "But they do believe in zombies", "So they run, with no zombie in sight", meters=trust))
    piece(z + 1.5, z + 5)
    o = piece(first["crowd"] + 7, first["crowd"] + 13, "grand")
    show(o, first["crowd"] + 7.1, first["crowd"] + 13, strip(
        "TornadoVM", f"One route map guides all {at['crowd'][0]['villagers']:,} villagers", "Solved on the GPU, in plain Java",
        f"{at['crowd'][0]['ms']:.0f} ms", "to solve 512 × 512 blocks"))
    story = at["rumour"][0]["text"]
    for i in (0, 2, len(tellings) - 1):
        t = tellings[i]
        # Let each of them finish the sentence.
        said = next(v for v in at["voice"] if v["at"] >= t["at"])
        stop = max(t["at"] + 2.4, said["at"] + len(read_voice(args.folder / said["file"])) / sound.RATE + 0.25)
        o = piece(t["at"] - 0.2, stop, "sunny" if i == 0 else None)
        show(o, t["at"] - 0.1, stop - 0.1, speech(f"“{t['text']}”"))
        show(o, t["at"] - 0.2, stop, strip("jitllm", "Rumours grow with every retelling", f"It began as: “{story}”",
                                           f"{i + 1} of {len(tellings)}", "retellings"))
    e = first["explainer"]
    o = piece(e, e + 7, "proud")
    show(o, e + 0.3, e + 7, card_end(model_voice(events)))
    end = sum(b - a for a, b in pieces)
    voices = []
    for (a, b), begins in zip(pieces, np.cumsum([0] + [b - a for a, b in pieces])):
        voices += [{**v, "at": v["at"] - a + begins} for v in at["voice"] if a <= v["at"] < b - 0.5]
    return pieces, layers, music, voices, e + o, end


def join(film, pieces, out):
    steps = [f"[0:v]trim={a:.3f}:{b:.3f},setpts=PTS-STARTPTS[p{i}]" for i, (a, b) in enumerate(pieces)]
    steps.append("".join(f"[p{i}]" for i in range(len(pieces))) + f"concat=n={len(pieces)}[out]")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(film), "-filter_complex", ";".join(steps), "-map", "[out]", "-an",
                    "-c:v", "libx264", "-preset", "fast", "-crf", "14", str(out)], check=True)


def save_stills(layers, folder):
    folder.mkdir(parents=True, exist_ok=True)
    for i, (start, stop, image) in enumerate(layers):
        Image.alpha_composite(Image.new("RGBA", (W, H), (70, 95, 80, 255)), image).convert("RGB").resize((1280, 720)).save(folder / f"{i:02}.png")


def live(folder):
    """Leaves the picture alone and adds the voices."""
    events = json.loads((folder / "live.json").read_text())
    end = events[-1]["at"]
    track = add_voices(np.zeros((int((end + 1) * sound.RATE), 2)), [e for e in events if e["what"] == "voice"], folder)
    with tempfile.TemporaryDirectory() as temporary:
        write_sound(Path(temporary) / "sound.wav", track)
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(folder / "live.mp4"), "-i", f"{temporary}/sound.wav", "-map", "0:v",
                        "-map", "1:a", "-shortest", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart",
                        str(folder / "live-final.mp4")], check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--folder", type=Path, default=ROOT / "mod/build/demo/film")
    parser.add_argument("--gpu", default="Apple M4 Pro, through Metal")
    parser.add_argument("--model-bytes", type=float, default=1.74e9)
    parser.add_argument("--stills", type=Path, help="only write the pictures that would be laid over the film")
    parser.add_argument("--live", action="store_true", help="finish a live take instead of the story")
    parser.add_argument("--short-only", action="store_true")
    parser.add_argument("--long-only", action="store_true")
    args = parser.parse_args()
    if args.live:
        live(args.folder)
        return
    events = json.loads((args.folder / "story.json").read_text())
    voices = [e for e in events if e["what"] == "voice"]
    film = args.folder / "story.mp4"
    layers, music, rain, strikes, explainer, end = plan(events, args)
    pieces, short_layers, short_music, short_voices, short_explainer, short_end = short_plan(events, args)
    if args.stills:
        save_stills(layers + short_layers, args.stills)
        return
    if not args.long_only:
        with tempfile.TemporaryDirectory() as folder:
            joined = Path(folder) / "short.mp4"
            join(film, pieces, joined)
            track = sound.soundtrack(short_music, (0, 0), [], short_end - 3)
            render(joined, add_voices(track, short_voices, args.folder), short_layers, short_explainer, short_end,
                   args.folder / "short-final.mp4", args.folder / "short-share.mp4")
    if not args.short_only:
        track = sound.soundtrack(music, rain, strikes, end - 3)
        render(film, add_voices(track, voices, args.folder), layers, explainer, end,
               args.folder / "story-final.mp4", args.folder / "story-share.mp4")


if __name__ == "__main__":
    main()
