"""Bake the material swatches for the handheld observation optics into their CDPM atlas."""

import math
import random
from pathlib import Path

from PIL import Image, ImageDraw


SIZE = (32, 64)
ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cdp_killstreak"
# Sampled texel centres, also used to unwrap the three glass faces in the mesh.
LENS_RECTS = {
    6: (2.5, 130.5, 81.5, 253.5),
    7: (88.5, 130.5, 167.5, 253.5),
    12: (174.5, 130.5, 253.5, 253.5),
}


def mix(a, b, t):
    t = min(1, max(0, t))
    return tuple(x + t * (y - x) for x, y in zip(a, b))


def rgb(color, light=0):
    return tuple(round(min(255, max(0, value + light))) for value in color)


def finish(color, seed, grain, brush=0, grip=False):
    rng = random.Random(seed)
    image = Image.new("RGB", SIZE)
    for y in range(image.height):
        line = brush * rng.uniform(-1, 1)
        for x in range(image.width):
            wear = 1.3 * math.sin(x * .17 + .6 * math.sin(y * .15))
            if grip:
                # Shallow staggered stippling below the modelled grip ribs.
                wear += 3.2 if (x + 2 * (y // 4)) % 5 == 1 and y % 4 == 1 else 0
            image.putpixel((x, y), rgb(color, line + wear + grain * rng.uniform(-1, 1)))
    return image


def disk(shader, size=SIZE, span=None):
    """A circular face maps to the full rectangular cell when drawn on the model."""
    width, height = size
    span_x, span_y = span or (.96 * width, .96 * height)
    large = Image.new("RGB", (width * 3, height * 3))
    for y in range(large.height):
        for x in range(large.width):
            u = (2 * (x + .5) / 3 - width) / span_x
            v = (2 * (y + .5) / 3 - height) / span_y
            large.putpixel((x, y), rgb(shader(u, v, math.hypot(u, v))))
    return large.resize(size, Image.Resampling.LANCZOS)


def lens(deep, coat, sky, rect):
    def glass(u, v, r):
        # The dark edge is the shadow of the surrounding cell. Broad, off-axis
        # reflections leave the centre clear even on very small on-screen lenses.
        edge = min(1, max(0, (1 - r) / .15))
        base = mix(deep, coat, .22 + .34 * r**2 + .15 * u)
        curved = v + .33 + .35 * u + .14 * u**2
        reflection = math.exp(-((curved / .21)**2) - ((u + .24) / .81)**2)
        glint = math.exp(-(((r - .75) / .035)**2) - ((u + .42) / .34)**2) if v < 0 else 0
        lower = math.exp(-(((r - .80) / .08)**2) - ((u - .47) / .39)**2) if v > 0 else 0
        glass_color = mix(base, sky, .52 * reflection + .53 * glint + .14 * lower)
        return mix((13, 20, 23), glass_color, edge)

    width = int(rect[2] - rect[0])
    height = int(rect[3] - rect[1])
    # Include two dark guard texels on each side, beyond the sampled disc.
    return disk(glass, (width + 5, height + 5), (width, height))


def dial(u, v, radius):
    angle = math.atan2(u, -v)
    base = mix((42, 47, 46), (63, 69, 66), .48 - .26*u - .23*v)
    if radius > .94:
        return (30, 34, 34)
    if radius > .78:
        return rgb(base, 4 * math.cos(24 * angle) - 2)
    if .35 < radius < .70 and abs(angle + .51) < .065:
        return (136, 143, 131)
    return base


def display():
    image = finish((56, 73, 68), 8, 1.2, .7)
    draw = ImageDraw.Draw(image)
    # Short segmented readouts and a subdued status symbol on the rear LCD.
    draw.rectangle((21, 12, 27, 18), outline=(126, 147, 128))
    draw.line((28, 14, 28, 16), fill=(123, 143, 125))
    draw.rectangle((22, 14, 24, 16), fill=(142, 161, 140))
    for x, height in ((5, 4), (8, 7), (11, 10), (14, 13)):
        draw.rectangle((x, 39-height, x+1, 39), fill=(122, 147, 129))
    draw.line((5, 46, 26, 46), fill=(75, 95, 85))
    return image


def plate():
    image = finish((53, 60, 58), 14, 1.7, 1.3)
    draw = ImageDraw.Draw(image)
    for y, length in ((14, 9), (21, 15), (47, 6)):
        draw.line((4, y, 4+length, y), fill=(128, 132, 118))
    for x in (16, 17, 19, 22, 24, 25, 27):
        draw.line((x, 36, x, 48), fill=(116, 121, 110))
    return image


def build():
    tiles = {
        0: finish((105, 107, 84), 0, 3.2),  # painted shell
        1: finish((73, 78, 65), 1, 2.7),    # darker protective frame
        2: finish((42, 45, 43), 2, 3.1),    # rubber
        3: finish((58, 65, 65), 3, 2, 1.4),
        4: finish((99, 106, 103), 4, 2.2, 2),
        5: finish((22, 26, 26), 5, .9),
        8: display(),
        9: finish((132, 172, 121), 9, 1),
        10: finish((47, 51, 48), 10, 2, grip=True),
        11: finish((78, 85, 80), 11, 2, 3),
        13: disk(dial),
        14: plate(),
    }
    glass_colors = {
        6: ((13, 33, 38), (37, 84, 85), (139, 195, 179)),
        7: ((29, 26, 24), (107, 77, 47), (201, 164, 105)),
        12: ((24, 29, 37), (64, 63, 81), (153, 166, 194)),
    }
    atlas = Image.new("RGB", (256, 256), (50, 55, 50))
    for index, tile in tiles.items():
        atlas.paste(tile, ((index % 8) * SIZE[0], (index // 8) * SIZE[1]))
    for index, rect in LENS_RECTS.items():
        origin = (int(rect[0]) - 2, int(rect[1]) - 2)
        atlas.paste(lens(*glass_colors[index], rect), origin)
    return atlas


if __name__ == "__main__":
    build().save(ASSETS / "textures/entity/mortar_guide_0.png", optimize=True)
