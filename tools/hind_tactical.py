"""Paint the black-and-white Hind atlas from the embedded underside-edition texture."""

import argparse
import base64
from io import BytesIO
import json
from pathlib import Path

from PIL import Image, ImageStat

from hind_tactical_belly import paint_tactical_belly
from hind_tactical_skin import paint_tactical_skin


# The small material tiles carry the authored grain and are shared across parts.
# Unlisted cells include the tires, glass lenses, red stars, stencil and navigation lamps.
SWATCHES = (
    (352, 496, {
        0: (43, 48, 54),       # Lower nose, wheel doors and wing undersides
        1: (38, 43, 48),       # Window frames, hubs and wing roots
        2: (65, 72, 79),       # Twin intake caps
        4: (34, 39, 44),       # Boom joints and solid painted fittings
        5: (48, 55, 62),       # Hangers and structural hardware
        7: (64, 72, 78),       # Wheel rims, exhausts and rotor fittings
    }),
    (496, 640, {
        0: (100, 109, 115),    # Bare metal on bolts and pistons
        1: (22, 28, 33),       # Gaskets and dark recesses
        7: (186, 193, 198),    # Main rotor tip bands
    }),
    (640, 784, {
        2: (25, 30, 35),
        3: (46, 51, 55),
        4: (38, 43, 49),
        5: (69, 76, 83),
        6: (53, 59, 66),       # Pod shells and landing gear struts
        7: (152, 161, 170),    # Rotor tips and service stencils
    }),
)


def paint_hardware(atlas, original):
    for top, bottom, cells in SWATCHES:
        for column, rgb in cells.items():
            box = (column * 128, top, (column + 1) * 128, bottom)
            grain = original.crop(box).convert("L")
            middle = ImageStat.Stat(grain).median[0]
            channels = [grain.point([max(0, min(255, value-middle+base)) for value in range(256)])
                        for base in rgb]
            atlas.paste(Image.merge("RGB", channels), box[:2])

    # These four inks make up the front plates on both wing pods.
    plate = original.crop((840, 920, 905, 985))
    inks = {(102,108,89): (57,64,71), (144,145,118): (92,101,109),
            (43,47,42): (25,30,35), (32,37,33): (15,18,22)}
    pixels = plate.load()
    for y in range(plate.height):
        for x in range(plate.width):
            pixels[x, y] = inks.get(pixels[x, y], pixels[x, y])
    atlas.paste(plate, (840, 920))

    # The original number samples the same warm-white paint as the star borders.
    # The Blackline project shifts only the number's U coordinate by 48 pixels.
    digit_grain = original.crop((768, 496, 800, 528)).convert("L")
    middle = ImageStat.Stat(digit_grain).median[0]
    inks = [digit_grain.point(lambda value: value-middle+channel) for channel in (188, 197, 202)]
    atlas.paste(Image.merge("RGB", inks), (816, 496))


def paint_atlas(original):
    original = original.convert("RGB")
    if original.size != (1024, 1024):
        raise ValueError("Expected a 1024px Hind camouflage atlas")
    atlas = original.copy()
    atlas.paste(paint_tactical_skin(original), (0, 0))
    paint_hardware(atlas, original)
    paint_tactical_belly(atlas, original)
    return atlas


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("project", type=Path)
    parser.add_argument("output_png", type=Path)
    args = parser.parse_args()
    project = json.loads(args.project.read_bytes())
    texture, = (t for t in project["textures"] if t["name"] == "hind_camouflage.png")
    with Image.open(BytesIO(base64.b64decode(texture["source"].split(",", 1)[1]))) as image:
        paint_atlas(image).save(args.output_png)
