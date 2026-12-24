"""Adds titles, explanations, light and sound to a recording of the story scene.

    python3 film/edit.py [--gpu "Apple M4 Pro, through Metal"]

Reads story.mp4 and story.json from mod/build/demo/film and writes story-final.mp4 and story-share.mp4 next to them.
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
    f = font(58, "demi")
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


def card_process(gpu, jar):
    image, d = canvas()
    d.text((W / 2, 170), "How it runs", font=font(92, "bold"), fill=WHITE, anchor="mm")
    d.text((W / 2, 262), "One Java process, from the game to the GPU", font=font(46, "medium"), fill=SOFT, anchor="mm")
    box(d, (150, 370, W - 150, 760))
    d.text((210, 430), "Minecraft with one mod jar", font=font(46, "demi"), fill=WHITE, anchor="lm")
    d.text((W - 210, 430), f"{jar:.1f} MB", font=font(46, "bold"), fill=WHITE, anchor="rm")
    parts = [("Crowds", "Route maps for thousands", TECH["TornadoVM"][0]), ("jitllm", "Understands and talks", TECH["jitllm"][0]),
             ("jitNN", "Learns whom to trust", TECH["jitNN"][0])]
    for i, (name, what, colour) in enumerate(parts):
        x = 210 + i * 725
        box(d, (x, 495, x + 690, 710), colour)
        d.text((x + 345, 570), name, font=font(60, "bold"), fill=(*colour, 255), anchor="mm")
        d.text((x + 345, 645), what, font=font(38, "medium"), fill=WHITE, anchor="mm")
        d.polygon([(x + 320, 785), (x + 370, 785), (x + 345, 825)], fill=(*colour, 255))
    box(d, (150, 850, W - 150, 1040), TECH["TornadoVM"][0])
    d.text((W / 2, 915), "TornadoVM", font=font(64, "bold"), fill=(*TECH["TornadoVM"][0], 255), anchor="mm")
    d.text((W / 2, 988), "Compiles their Java code into GPU code while the game runs", font=font(42, "medium"), fill=WHITE, anchor="mm")
    d.polygon([(W / 2 - 30, 1064), (W / 2 + 30, 1064), (W / 2, 1110)], fill=(*TECH["TornadoVM"][0], 255))
    box(d, (150, 1134, W - 150, 1290))
    d.text((W / 2, 1190), "One GPU, shared with the game's graphics", font=font(50, "demi"), fill=WHITE, anchor="mm")
    d.text((W / 2, 1248), f"Filmed on: {gpu}. TornadoVM also targets CUDA and OpenCL.", font=font(34, "medium"), fill=SOFT, anchor="mm")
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


def card_jar(jar, runtime, model):
    image, d = canvas()
    d.text((W / 2, 200), "Small enough to share", font=font(92, "bold"), fill=WHITE, anchor="mm")
    rows = [(f"{jar:.1f} MB", "One mod jar", "Game code, jitllm and jitNN together", TECH["jitllm"][0]),
            (f"{runtime:.1f} MB", "TornadoVM beside it", "Java jars only, with no native libraries", TECH["TornadoVM"][0]),
            (f"{model:.1f} GB", "One model file", "Granite 4.0 1B, stored on your own disk", (150, 170, 200))]
    for i, (size, name, what, colour) in enumerate(rows):
        y = 330 + i * 235
        box(d, (330, y, W - 330, y + 205), colour)
        d.text((880, y + 102), size, font=font(100, "bold"), fill=(*colour, 255), anchor="rm")
        d.text((960, y + 72), name, font=font(56, "demi"), fill=WHITE, anchor="lm")
        d.text((960, y + 142), what, font=font(40, "medium"), fill=SOFT, anchor="lm")
    d.text((W / 2, 1160), "No Python.   No cloud.   No C++ to build.", font=font(72, "bold"), fill=WHITE, anchor="mm")
    return image


def card_end():
    image, d = canvas()
    d.text((W / 2, 480), "Crowds, conversation and learning.", font=font(100, "bold"), fill=WHITE, anchor="mm")
    d.text((W / 2, 610), "All in Java, all on one GPU.", font=font(100, "bold"), fill=WHITE, anchor="mm")
    f, gap = font(82, "bold"), 110
    x = W / 2 - (sum(d.textlength(t, font=f) for t in TECH) + 2 * gap) / 2
    for tech, (colour, _) in TECH.items():
        d.text((x, 800), tech, font=f, fill=(*colour, 255), anchor="lm")
        x += d.textlength(tech, font=f) + gap
    d.multiline_text((W / 2, 1200), "Scenes are staged and waiting is cut out. The villagers' key lines, their learning and the timings are live.\n"
                     "Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.",
                     font=font(32, "medium"), fill=SOFT, anchor="mm", align="center", spacing=16)
    return image


def megabytes(files):
    return sum(f.stat().st_size for f in files) / 1e6


def plan(events, args):
    """Returns (from, to, picture) for everything laid over the film, the parts of the music, and the storm."""
    at = {}
    for e in events:
        at.setdefault(e["what"], []).append(e)
    first = {k: v[0]["at"] for k, v in at.items()}
    warnings, replies, learned = at["warning"], at["reply"], at["learned"]
    crowd = at["crowd"][0]
    layers = []

    def show(start, stop, image):
        layers.append((start, stop, image))

    def meters(e):
        return [("A storm", e["storm"], e["villagers"]), ("Monsters", e["monsters"], e["villagers"])]

    show(first["crowd"] + 1, first["village"] - 0.4, strip(
        "TornadoVM", f"One route map guides all {crowd['villagers']:,} villagers",
        "The solver is plain Java, compiled for the GPU while the game runs", f"{crowd['ms']:.0f} ms", "to solve 512 × 512 blocks"))
    show(first["village"] + 0.4, first["village"] + 4.6, title("The Traveller Who Cried Storm"))
    show(first["empty"] + 0.5, first["empty"] + 4, title("No storm came."))
    show(first["later"] + 0.2, first["later"] + 2.4, title("Later that day"))
    show(first["much later"] + 0.2, first["much later"] + 3.4, title("One more false storm\nand one real zombie attack later"))

    said = ["A language model reads the warning and decides what to do", "It remembers being fooled, and answers for itself",
            "Another storm? By now it knows better", "The same model, a different danger"]
    for w, r, headline in zip(warnings, replies, said):
        show(w["at"] - 0.3, max(r["at"], w["at"] + 2.4), speech(f"“{w['text']}”"))
        detail = "Granite 4.0 1B, running inside the game on the same GPU that draws it"
        show(w["at"] + 0.2, r["at"], strip("jitllm", headline, detail, "…", "thinking"))
        show(r["at"], r["at"] + 2.6, strip("jitllm", headline, detail, f"{r['seconds']:.1f} s", "to decide and answer"))
    show(first["spread"] + 0.6, first["empty"] - 0.3, strip(
        "jitllm", "The word spreads from villager to villager", "The first five to react find their own words; the rest use stock lines"))
    show(first["angry"] + 1, first["angry"] + 6.5, strip(
        "jitNN", "Every villager has a small neural network of its own", "All 50 have just learned from the lie, trained together on the GPU",
        f"{learned[0]['ms']} ms", "to train 50 networks"))
    show(first["angry"] + 6.5, first["angry"] + 12.8, strip(
        "jitNN", "Who would still believe the traveller?", "Decided by each villager's own network, not by a script", meters=meters(learned[0])))
    show(learned[1]["at"] + 0.3, learned[1]["at"] + 7.5, strip(
        "jitNN", "The warning was true, so trust comes back", f"Retrained in {learned[1]['ms']} ms while everyone runs", meters=meters(learned[1])))
    show(learned[2]["at"] + 0.2, warnings[2]["at"], strip(
        "jitNN", "They know which warnings to doubt", "Believing a warning about…", meters=meters(learned[2])))
    show(first["everyone runs"] + 0.6, first["zombies"] - 0.2, strip(
        "jitNN", "No zombies in sight: they run on trust", "Learned from experience, during this game", meters=meters(learned[2])))

    start = first["explainer"]
    jar = megabytes(f for f in (ROOT / "mod/build/libs").glob("mod-*.jar") if "sources" not in f.name)
    runtime = megabytes((ROOT / "build/gpu").glob("*.jar"))
    reply = np.mean([r["seconds"] for r in replies])
    merits = [
        ("TornadoVM", ["GPU kernels written in Java", "Compiled at run time for\nthe GPU it finds", "Metal, CUDA and OpenCL\nfrom the same source"],
         "4.4×", "faster than our CPU solver on a map of\n1024 × 1024 blocks (benchmark)"),
        ("jitllm", ["Runs GGUF language models\nin Java", "Shares the GPU with the game", "Nothing you say leaves\nthe computer"],
         f"{reply:.1f} s", "to decide and answer,\naverage in this film"),
        ("jitNN", ["Trains neural networks\nin Java", "50 small networks in one batch", "Learns while you play"],
         f"{np.median([e['ms'] for e in learned]):.0f} ms", "to train 50 networks,\nmedian in this film"),
    ]
    show(start + 0.8, start + 9, card_process(args.gpu, jar))
    show(start + 9, start + 17.5, card_merits(merits))
    show(start + 17.5, start + 23.5, card_jar(jar, runtime, args.model_bytes / 1e9))
    show(start + 23.5, first["end"] + 1, card_end())

    music = [(0, "grand"), (first["village"], "sunny"), (replies[0]["at"], "rush"), (first["empty"], "still"), (first["angry"], "sly"),
             (first["storm"] + 1.5, "storm"), (first["much later"], "sly"), (replies[3]["at"], "chase"), (start, "proud")]
    return layers, music, (first["storm"], first["much later"]), [e["at"] for e in at["lightning"]], start, first["end"]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--folder", type=Path, default=ROOT / "mod/build/demo/film")
    parser.add_argument("--gpu", default="Apple M4 Pro, through Metal")
    parser.add_argument("--model-bytes", type=float, default=1.74e9)
    parser.add_argument("--stills", type=Path, help="only write the pictures that would be laid over the film")
    args = parser.parse_args()
    events = json.loads((args.folder / "story.json").read_text())
    layers, music, rain, strikes, explainer, end = plan(events, args)
    if args.stills:
        args.stills.mkdir(parents=True, exist_ok=True)
        for i, (start, stop, image) in enumerate(layers):
            Image.alpha_composite(Image.new("RGBA", (W, H), (70, 95, 80, 255)), image).convert("RGB").resize((1280, 720)).save(args.stills / f"{i:02}.png")
        return
    with tempfile.TemporaryDirectory() as folder:
        folder = Path(folder)
        track = sound.soundtrack(music, rain, strikes, end - 3)
        with wave.open(str(folder / "sound.wav"), "wb") as w:
            w.setnchannels(2)
            w.setsampwidth(2)
            w.setframerate(sound.RATE)
            w.writeframes((track * 32767).astype("<i2").tobytes())
        inputs = ["-i", str(args.folder / "story.mp4"), "-i", str(folder / "sound.wav")]
        # Bright areas glow, colours are a little richer, and corners darker. Behind the explainer the picture steps back.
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
        steps.append(f"[v{len(layers)}]fade=in:st=0:d=0.8,fade=out:st={end - 1.2:.2f}:d=1.1,format=yuv420p[out]")
        final = args.folder / "story-final.mp4"
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", *inputs, "-filter_complex", ";".join(steps), "-map", "[out]", "-map", "1:a",
                        "-t", f"{end:.2f}", "-c:v", "libx264", "-preset", "fast", "-crf", "18", "-c:a", "aac", "-b:a", "256k",
                        "-movflags", "+faststart", str(final)], check=True)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(final), "-vf", "scale=1920:1080:flags=lanczos,fps=30", "-c:v", "libx264",
                    "-preset", "medium", "-crf", "27", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart",
                    str(args.folder / "story-share.mp4")], check=True)


if __name__ == "__main__":
    main()
