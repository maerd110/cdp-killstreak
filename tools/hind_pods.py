"""Low-poly exterior fittings for the Hind's stub wings."""

import math

from PIL import ImageDraw


# This tile is clear of the original camouflage, lettering and material swatches.
CAP_CENTER = (872, 952)
CAP_RADIUS = 30
CASING = (810, 683)
LIP = (695, 681)
END = (565, 656)
RAIL = (688, 408)


def paint_pod_face(atlas):
    """Paint the front plate at a scale that reads in distant, three-quarter views."""
    draw = ImageDraw.Draw(atlas)
    cx, cy = CAP_CENTER
    draw.rectangle((cx-32, cy-32, cx+32, cy+32), fill=(102, 108, 89))
    # A few broad, flat painted recesses read more clearly than subpixel geometry.
    for dx, dy in ((0, 0), (-16, 0), (16, 0), (-8, -14), (8, -14), (-8, 14), (8, 14)):
        x, y = cx + dx, cy + dy
        draw.ellipse((x-6, y-6, x+6, y+6), fill=(144, 145, 118))
        draw.ellipse((x-6, y-6, x+5, y+5), fill=(43, 47, 42))
        draw.ellipse((x-4, y-4, x+4, y+3), fill=(32, 37, 33))


def add_wing_pods(loft):
    """Fit one faceted pod to each inboard hanger and a narrow shoe at each tip."""
    for side in (-1, 1):
        x, y = side * 38.3, 28.0
        sections = ((-7, 5.7), (-5.7, 6.6), (-3.8, 6.6), (-3.4, 6.35),
                    (30.0, 6.35), (30.6, 6.55), (32.5, 6.55), (38.0, 4.5))
        angles = [(i + .5) * math.tau / 10 for i in range(10)]
        rings = [[(x + r*math.cos(a), y + r*math.sin(a), z) for a in angles]
                 for z, r in sections]

        def front_uv(vertex):
            px = CAP_CENTER[0] + CAP_RADIUS * (vertex[0] - x) / sections[0][1]
            py = CAP_CENTER[1] - CAP_RADIUS * (vertex[1] - y) / sections[0][1]
            return (px + .5) / 1024, (py + .5) / 1024

        bands = (LIP, LIP, END, CASING, END, LIP, CASING, END)
        loft(rings, lambda row, edge: bands[row], front_uv=front_uv)

        # The blunt, chamfered shoe spans the lower end of the drooped wingtip.
        profile = ((-1,.55), (-.73,1), (.73,1), (1,.55),
                   (1,-.55), (.73,-1), (-.73,-1), (-1,-.55))
        for station, height, length, width in ((64.2, 21.6, 8.0, 4.1),
                                                (61.8, 20.0, 18.0, 1.4),
                                                (66.6, 20.0, 18.0, 1.4)):
            rings = [[(side*(station + u*width*size), height + v*1.1*size, 30 + z)
                      for u, v in profile]
                     for z, size in ((-length,.70), (-length+1.6,1), (length-1,1), (length,.80))]
            loft(rings, lambda row, edge: RAIL if row == 1 else END)
