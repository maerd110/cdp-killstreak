"""Paint the native Hind belly tile in graphite and carry the flank stripes across its chines."""

from math import cos, pi, sin

from PIL import Image, ImageDraw

from hind_belly_paint import ORIGIN_UV, PIXELS_PER_UNIT, RECESS_FLOOR, RECESS_WALL, TILE, belly_uv
from hind_tactical_skin import stripe_outline


def paint_tactical_belly(atlas, original):
    """Update only the ventral UV tile, using the original painted belly as the source."""
    if atlas.mode != "RGB" or original.mode != "RGB" or atlas.size != (1024, 1024) or original.size != atlas.size:
        raise ValueError("Expected two 1024px RGB Hind atlases")
    left, top, right, bottom = TILE
    source = original.crop(TILE)
    tile = source.copy()
    pixels = tile.load()
    details = {
        # The two flush plugs and their stamped slots.
        (147, 160, 159): (53, 60, 65), (100, 116, 117): (20, 25, 29),
        (187, 196, 192): (88, 94, 96), (105, 121, 121): (98, 105, 107),
        # Scuffs and catches on the removable front and rear covers.
        (137, 151, 150): (69, 75, 78), (92, 109, 109): (22, 27, 30),
        (192, 198, 188): (119, 125, 123),
    }
    stencil_u, stencil_v = (round(n) for n in belly_uv(1.1, -23.6))
    for py in range(tile.height):
        x = (py+top-ORIGIN_UV[1])/PIXELS_PER_UNIT
        centre = max(0, min(1, (22-abs(x))/11))
        for px in range(tile.width):
            old = pixels[px, py]
            detail = details.get(old)
            if detail is not None:
                pixels[px, py] = detail
                continue
            red, green, blue = old
            light = .213*red + .715*green + .072*blue
            # Preserve the changes in value at the cover edges and the existing
            # rubbed paint. The sidewalls meet the wheel-well skins at (43,48,54).
            offset = (light - 173) * .64 - 6*centre
            base = [max(0, min(255, round(channel+offset))) for channel in (43,48,54)]
            if stencil_u <= px+left <= stencil_u+20 and stencil_v <= py+top <= stencil_v+12:
                # Recover the original antialiased strokes of the tiny 04 stencil.
                coverage = max(0, min(1, (167-light)/58))
                base = [round(c + (ink-c)*coverage) for c, ink in zip(base, (128,135,137))]
            pixels[px, py] = tuple(base)

    def local(x, z):
        u, v = belly_uv(x, z)
        return u-left, v-top

    def stripe(nodes, ink):
        points = [local(x, z) for x, z in stripe_outline(nodes)]
        mask = Image.new("L", (4*tile.width, 4*tile.height))
        ImageDraw.Draw(mask).polygon([(round(4*u), round(4*v)) for u, v in points], fill=255)
        tile.paste(ink, (0, 0, tile.width, tile.height), mask.resize(tile.size, Image.Resampling.LANCZOS))

    # The first turns meet the continuous upper skin at (-22.84,-47) and
    # (24,27) respectively. Both marks taper out before the next body seam.
    stripe(((-31,-37.3,1.2), (-22.84,-47,1.2), (-15.1,-56.2,1.42),
            (-14.7,-62.4,1.36), (-9.4,-71.4,1.02), (-8.6,-76.7,0)), (218,219,208))
    stripe(((30,19.5,1.2), (24,27,1.2), (16,37,1.35),
            (16.0,41.8,1.16), (11.9,48,1.0), (7.1,51.6,0)), (202,211,214))
    stripe(((16.1,36.9,.77), (12.7,38.1,.72), (10.1,41.7,0)), (202,211,214))

    draw = ImageDraw.Draw(tile)
    for (u, v), ink in ((RECESS_FLOOR, (17,21,25)), (RECESS_WALL, (55,62,68))):
        draw.rectangle((u-left-7, v-top-7, u-left+7, v-top+7), fill=ink)

    # Copy the complete original outer stencil, including the two small chips
    # and every outline pixel. The surrounding graphite stays continuous.
    emblem = Image.new("L", tile.size)
    points = []
    for i in range(10):
        radius = 9.4 if i % 2 == 0 else 9.4*.39
        angle = pi*i/5
        points.append(local(radius*sin(angle), -4+radius*cos(angle)))
    ImageDraw.Draw(emblem).polygon(points, fill=255)
    tile.paste(source, (0, 0), emblem)
    atlas.paste(tile, (left, top))
