"""Paint the Hind's ventral skin directly in the UVs of the lower hull."""

from math import cos, pi, sin

from PIL import Image, ImageDraw, ImageFont


# The long axis of this free section of the camouflage atlas follows the hull.
TILE = (128, 784, 816, 1011)
PIXELS_PER_UNIT = 3.5
ORIGIN_UV = (508, 898)
RECESS_FLOOR = (790, 978)
RECESS_WALL = (790, 996)


def belly_uv(x, z):
    """Return native Blockbench pixel UVs for a point on the underside."""
    return ORIGIN_UV[0] + z*PIXELS_PER_UNIT, ORIGIN_UV[1] + x*PIXELS_PER_UNIT


def paint_belly(atlas):
    """Paint the keel, physical access covers and insignia into a 1024px atlas."""
    # The mesh builder imports belly_uv; read the shared lid dimensions once
    # the two modules are loaded so the paint stays registered to the bevels.
    from hind_belly import COVERS

    if atlas.size != (1024, 1024):
        raise ValueError("Expected the 1024px Hind camouflage atlas")
    left, top, right, bottom = TILE
    tile = Image.new("RGB", (right-left, bottom-top))
    pixels = tile.load()
    # Match the adjacent original belly swatch. The centre has slightly
    # warmer, streaked paint and the folded edges retain the cleaner blue-grey.
    blue = atlas.getpixel((64, 424))[:3]
    for y in range(tile.height):
        x = (top+y-ORIGIN_UV[1]) / PIXELS_PER_UNIT
        centre = min(1, max(0, (21-abs(x))/11))
        for column in range(tile.width):
            z = (left+column-ORIGIN_UV[0]) / PIXELS_PER_UNIT
            mottling = 1.6*cos(.43*x + .06*z) + 1.1*sin(.91*x - .12*z)
            grain = .65*sin(column*19.6 + y*11.3)
            pixels[column, y] = tuple(round(c + centre*wear + mottling + grain)
                                      for c, wear in zip(blue, (1, -5, -8)))
    # Distinguish the two removable covers with translucent paint, preserving
    # the texture underneath. The centre tray retains the original base colour.
    tint = ImageDraw.Draw(tile, "RGBA")
    for (front, back, half, clip), colour in (
        (COVERS[0], (191, 199, 196, 94)), (COVERS[-1], (107, 132, 133, 86))
    ):
        outline = ((-half+clip, front), (half-clip, front), (half, front+clip),
                   (half, back-clip), (half-clip, back), (-half+clip, back),
                   (-half, back-clip), (-half, front+clip))
        uv = [belly_uv(x, z) for x, z in outline]
        tint.polygon([(u-left, v-top) for u, v in uv], fill=colour)
    atlas.paste(tile, (left, top))
    draw = ImageDraw.Draw(atlas)

    # The lower ledge and floor of the physical recess use these two swatches.
    for (u, v), ink in ((RECESS_FLOOR, (66, 82, 89)), (RECESS_WALL, (114, 133, 138))):
        draw.rectangle((u-7, v-7, u+7, v+7), fill=ink)

    # Short, uneven rubs follow the forward and aft access-cover catches. The
    # larger joints and lid edges are bevels in the actual belly geometry.
    for x, z, length in ((-4.5,-61.4,1.5), (6.5,-42.0,1.7), (-5.4,23,2.9), (5.4,31,2.3)):
        draw.polygon([belly_uv(x-.48, z), belly_uv(x+.49, z),
                      belly_uv(x+.23, z+length), belly_uv(x-.20, z+length*.64)],
                     fill=(137, 151, 150))
        draw.line((belly_uv(x-.44, z), belly_uv(x+.44, z+.24)),
                  fill=(92, 109, 109), width=2)
        draw.point(belly_uv(x-.44, z-.18), fill=(192, 198, 188))

    # Two oval flush plugs flank the insignia. Staggering them across the beam
    # keeps each clear of the stencil, the star and the folded lid edges.
    for x, z, rx, rz in ((-4.1,-21.0,2.0,3.35), (5.1,9.45,1.45,2.15)):
        bounds = (belly_uv(x-rx, z-rz), belly_uv(x+rx, z+rz))
        draw.ellipse(bounds, fill=(147, 160, 159), outline=(100, 116, 117), width=2)
        draw.arc(bounds, 190, 312, fill=(187, 196, 192), width=1)
        draw.line((belly_uv(x-.23, z-.83), belly_uv(x+.16, z+.54)),
                  fill=(105, 121, 121), width=1)
    u, v = (round(c) for c in belly_uv(1.1, -23.6))
    stencil = (97, 112, 111)
    draw.line(((u+4,v), (u,v), (u,v+11), (u+18,v+11), (u+18,v+7)), fill=stencil)
    draw.text((u+3,v), "04", font=ImageFont.load_default(size=9), fill=stencil)

    # In the underside reference the single aft-pointing star sits on the
    # centre tray. Its narrow faded border follows the five tips continuously.
    center_z = -4
    for radius, ink in ((9.4, (189, 187, 168)), (8.6, (136, 58, 53))):
        points = []
        for i in range(10):
            arm = radius if i % 2 == 0 else radius * .39
            angle = pi*i / 5
            points.append(belly_uv(arm*sin(angle), center_z + arm*cos(angle)))
        draw.polygon(points, fill=ink)

    # Two small chips break the enamel without obscuring its outline at a
    # distance. They are part of the colour of the plate, like the star itself.
    for x, z in ((-1.8, -6.2), (1.2, -2.5)):
        draw.line((belly_uv(x, z), belly_uv(x+.11, z+.58)),
                  fill=(155, 115, 102), width=1)
