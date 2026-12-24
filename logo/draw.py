#!/usr/bin/env python3
"""Draws the logo: a whirlwind of blocks. Writes logo.svg and the sizes that the mod and the installer use."""
import math
import subprocess
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
SIZE = 1024
SCALE = 4
UNIT = 41
TOP = (25, 31, 48)
BOTTOM = (13, 16, 27)
WARM = [(255, 196, 92), (255, 146, 64), (236, 92, 60)]
COOL = [(94, 234, 212), (56, 189, 200), (139, 110, 246)]


def mix(colours, t):
    t = max(0, min(0.9999, t)) * (len(colours) - 1)
    a, b, f = colours[int(t)], colours[int(t) + 1], t % 1
    return tuple(a[i] + (b[i] - a[i]) * f for i in range(3))


def blocks():
    """(x, y, z, colour), where every layer is a ring that is wider and further along than the one below."""
    found = {}
    layers = 11
    for y in range(layers):
        t = y / (layers - 1)
        radius = 0.35 + 5.0 * t ** 1.35
        lean = 1.1 * math.sin(t * 3.0)
        for step in range(240):
            angle = step / 240 * 2 * math.pi
            # Two arms wind up the whirl, with gaps between them.
            arm = (angle * 2 - t * 9.5) % (2 * math.pi)
            if radius > 1.2 and arm > 4.7:
                continue
            x, z = round(lean + radius * math.cos(angle)), round(radius * math.sin(angle))
            second = (angle - t * 4.75) % (2 * math.pi) > math.pi
            found[x, y, z] = mix(COOL if second else WARM, 1 - t)
    return [(*place, colour) for place, colour in found.items()]


def faces():
    solid = {(x, y, z) for x, y, z, _ in blocks()}
    w, h = UNIT * math.cos(math.pi / 6), UNIT / 2
    drawn = []
    for x, y, z, colour in sorted(blocks(), key=lambda b: (b[0] + b[2] + b[1], b[1])):
        cx, cy = (x - z) * w, (x + z) * h - y * UNIT * 1.32
        shapes = [((x, y + 1, z), 1.12, [(0, -h), (w, 0), (0, h), (-w, 0)]),
                  ((x, y, z + 1), 0.80, [(-w, 0), (0, h), (0, h + UNIT), (-w, UNIT)]),
                  ((x + 1, y, z), 0.60, [(w, 0), (0, h), (0, h + UNIT), (w, UNIT)])]
        for beside, light, corners in shapes:
            if beside not in solid or beside == (x, y + 1, z):
                drawn.append(([(cx + a, cy + b) for a, b in corners], tuple(min(255, round(c * light)) for c in colour)))
    xs, ys = [p[0] for f, _ in drawn for p in f], [p[1] for f, _ in drawn for p in f]
    zoom = SIZE * 0.74 / max(max(xs) - min(xs), max(ys) - min(ys))
    mx, my = (max(xs) + min(xs)) / 2, (max(ys) + min(ys)) / 2
    return [([((a - mx) * zoom + SIZE / 2, (b - my) * zoom + SIZE / 2) for a, b in f], c) for f, c in drawn]


def picture():
    big = SIZE * SCALE
    ground = Image.new("RGB", (1, big))
    ground.putdata([tuple(round(TOP[i] + (BOTTOM[i] - TOP[i]) * y / big) for i in range(3)) for y in range(big)])
    shape = Image.new("L", (big, big), 0)
    ImageDraw.Draw(shape).rounded_rectangle((0, 0, big - 1, big - 1), big * 0.22, fill=255)
    image = ground.resize((big, big)).convert("RGBA")
    d = ImageDraw.Draw(image)
    for corners, colour in faces():
        d.polygon([(a * SCALE, b * SCALE) for a, b in corners], fill=colour, outline=colour)
    image.putalpha(shape)
    return image.resize((SIZE, SIZE), Image.LANCZOS)


def svg():
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {SIZE} {SIZE}">',
             '<defs><linearGradient id="g" x2="0" y2="1"><stop stop-color="#%02x%02x%02x"/><stop offset="1" stop-color="#%02x%02x%02x"/>'
             % (*TOP, *BOTTOM) + '</linearGradient></defs>',
             f'<rect width="{SIZE}" height="{SIZE}" rx="{SIZE * 0.22:.0f}" fill="url(#g)"/>']
    for corners, colour in faces():
        c = "#%02x%02x%02x" % colour
        parts.append(f'<path d="M{"L".join(f"{a:.1f} {b:.1f}" for a, b in corners)}Z" fill="{c}" stroke="{c}" stroke-width=".7"/>')
    return "\n".join(parts + ["</svg>\n"])


if __name__ == "__main__":
    whole = picture()
    whole.save(HERE / "logo.png")
    (HERE / "logo.svg").write_text(svg())
    whole.resize((256, 256), Image.LANCZOS).save(HERE / "icon.png", optimize=True)
    # Mac icons keep a margin around the shape.
    with tempfile.TemporaryDirectory(suffix=".iconset") as folder:
        padded = Image.new("RGBA", (SIZE, SIZE))
        padded.alpha_composite(whole.resize((824, 824), Image.LANCZOS), (100, 100))
        for size in (16, 32, 128, 256, 512):
            padded.resize((size, size), Image.LANCZOS).save(f"{folder}/icon_{size}x{size}.png")
            padded.resize((size * 2, size * 2), Image.LANCZOS).save(f"{folder}/icon_{size}x{size}@2x.png")
        subprocess.run(["iconutil", "-c", "icns", folder, "-o", str(HERE / "icon.icns")], check=True)
