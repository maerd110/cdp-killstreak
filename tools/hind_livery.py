"""Bake the Hind's olive camouflage, blue-grey underside and smoked glazing."""

from math import cos, exp, pi, sin
from random import Random

from PIL import Image, ImageDraw, ImageFilter

from hind_pods import paint_pod_face


# Keep the original embedded swatches, fasteners, lights and insignia at their
# authored UVs. The top 352 rows of the original atlas held a repeating motif.
SKIN_ROWS = 352
KHAKI = (169, 161, 115)
OLIVE = (100, 109, 73)
BELLY = (157, 176, 180)
DUST_CAP = (183, 181, 133)


def skin_pixel(s, t):
    return (s + 3.65) * (1023 / 7.3), (1.9 - t) * ((SKIN_ROWS - 1) / 2.35)


def skin_uv(vertex):
    x, y, z = vertex[:3]
    # One projection across adjoining panels, with a bias across the beam so
    # the wing tops and the two flanks show different sections of the pattern.
    px, py = skin_pixel(z + .61 * x, y + .33 * abs(x))
    return (*vertex[:3], (px + .5) / 1024, (py + .5) / 1024, *vertex[5:])


def curved_mask():
    # Longitudinal and vertical model coordinates. Some patches wrap over the
    # spine, while others stop on the flank between the doors and the belly.
    fields = [
        [(-3.98, -.7), (-3.15, -.63), (-2.89, -.12), (-3.03, .32),
         (-2.97, .56), (-3.11, .92), (-3.51, 1.38), (-3.97, 1.47)],
        [(-2.65, .23), (-2.57, .41), (-2.35, .52), (-2.31, .66),
         (-2.13, .74), (-2.02, .66), (-2.16, .51), (-2.27, .46),
         (-2.34, .28), (-2.52, .21)],
        [(-2.93, 2.1), (-2.71, 1.41), (-2.43, 1.05), (-2.18, .91),
         (-1.89, .95), (-1.70, .74), (-1.72, .57), (-1.54, .45),
         (-1.28, .51), (-1.14, .37), (-.92, .38), (-1.00, .59),
         (-1.27, .71), (-1.20, .93), (-1.37, 1.04), (-1.68, 1.10),
         (-1.79, 1.44), (-1.65, 2.10)],
        [(-.79, 2.18), (-.63, 1.43), (-.35, 1.19), (-.39, .95),
         (-.61, .78), (-.59, .64), (-.37, .65), (-.25, .49),
         (-.02, .49), (.10, .71), (.35, .77), (.55, .94),
         (.42, 1.13), (.17, 1.18), (.14, 1.41), (.41, 1.64), (.50, 2.18)],
        [(.03, -.64), (.06, .12), (.30, .33), (.39, .53),
         (.55, .56), (.66, .44), (.91, .43), (.99, .25),
         (.73, .14), (.66, -.64)],
        [(1.09, 2.18), (1.22, 1.51), (1.56, 1.23), (1.47, 1.05),
         (1.19, .96), (1.21, .81), (1.54, .71), (1.64, .48),
         (1.94, .41), (2.24, .51), (2.11, .70), (1.99, .80),
         (2.16, 1.01), (2.08, 1.24), (2.33, 1.62), (2.10, 2.18)],
        [(2.85, -.65), (3.03, -.07), (2.93, .31), (3.05, .59),
         (2.97, .81), (2.78, 1.03), (2.81, 1.29), (3.00, 1.37),
         (3.05, 1.74), (2.89, 2.18), (3.98, 2.18), (3.98, -.65)],
    ]
    mask = Image.new("L", (1024, SKIN_ROWS))
    draw = ImageDraw.Draw(mask)
    for field in fields:
        path = []
        for i, b in enumerate(field):
            a, c, d = (field[(i + j) % len(field)] for j in (-1, 1, 2))
            for step in range(10):
                t = step / 10
                coords = []
                for p, q, r, s in zip(a, b, c, d):
                    coords.append((2*q + (-p+r)*t + (2*p-5*q+4*r-s)*t**2
                                   + (-p+3*q-3*r+s)*t**3) / 2)
                path.append(skin_pixel(*coords))
        draw.polygon(path, fill=255)
    return mask.filter(ImageFilter.GaussianBlur(1.05))


def paint_skin():
    mask = curved_mask().load()
    skin = Image.new("RGB", (1024, SKIN_ROWS))
    pixels = skin.load()
    rng = Random(24)
    for px in range(skin.width):
        s = px * 7.3 / 1023 - 3.65
        # The lower colour rises along the tapered tail boom and curls up at
        # the chin. A low-amplitude wave breaks up the edge of the spray line.
        boundary = (.267 + .152 * max(0, min(2.6, s + .12))
                    + .123 * exp(-((s + 2.69) / .43)**2)
                    + .011 * sin(5.3*s + .8))
        for py in range(skin.height):
            t = 1.9 - py * 2.35 / (SKIN_ROWS - 1)
            patch = mask[px, py] / 255
            lower = max(0, min(1, .5 + (boundary - t) / .023))
            fade = (2.1 * sin(4*s + 3*t) + 1.9 * cos(8*t - 3*s)
                    + 1.3 * sin(9*s + 11*t) + rng.uniform(-1.65, 1.65))
            colour = []
            for khaki, olive, grey in zip(KHAKI, OLIVE, BELLY):
                top = khaki + patch * (olive - khaki)
                colour.append(round(top + lower * (grey - top) + fade))
            pixels[px, py] = tuple(colour)

    # Faint lap lines, fasteners and small service covers stay beneath the
    # existing modelled doors, window seals, lettering and tail insignia.
    detail = Image.new("RGBA", skin.size)
    draw = ImageDraw.Draw(detail)
    for station, low, high in ((-2.42, .17, .39), (-1.85, .15, .43),
                               (-1.28, .15, .73), (-.78, .13, .90),
                               (.64, .25, .93), (.96, .28, .87),
                               (1.57, .41, .81), (2.30, .55, .78)):
        draw.line([skin_pixel(station, low), skin_pixel(station+.025, high)],
                  fill=(38, 41, 35, 48), width=1)
        for index in range(1, int((high-low) / .032)):
            t = low + index*.032
            x, y = skin_pixel(station + .017 + .025*(t-low)/(high-low), t)
            draw.point((round(x), round(y)), fill=(43, 47, 39, 73))
    for s, t in ((-1.96, .385), (-.92, .32), (.80, .51)):
        draw.rounded_rectangle([skin_pixel(s, t + .07), skin_pixel(s + .13, t)],
                               radius=2, outline=(49, 50, 39, 63), width=1)
    return Image.alpha_composite(skin.convert("RGBA"), detail)


def smoke_glass(source):
    image = source.convert("RGB").resize((512, 512), Image.Resampling.BILINEAR)
    pixels = image.load()
    for y in range(image.height):
        v = (y + .5) / image.height
        for x in range(image.width):
            u = (x + .5) / image.width
            if v >= .75:
                # The flat cabin glass is recessed behind its rubber gasket.
                old = sum(pixels[x, y]) / 3
                tint = (old - 180) * .28 + 7 * cos(pi*(v-.75)*4)
                pixels[x, y] = tuple(round(base+tint) for base in (44, 63, 67))
                continue
            rear = u >= .5
            s = (u - (.5 if rear else 0) - .004) / .492
            a = 2 * (v - .008) / .728 - 1
            side = abs(a)
            # Dark glazing reveals the top of the instrument panel through the
            # windshield, and the headrest and seat back through each side light.
            coaming = max(0, min(1, (.235 - .055*side*side - s) / .065))
            seat_s = s - (.68 if rear else .64) - .12*(side-.60)
            headrest = exp(-(seat_s/.074)**4 - ((side-.60)/.13)**4)
            backrest = exp(-(seat_s/.13)**4 - ((side-.93)/.26)**4)
            interior = max(coaming*.74, headrest*.87, backrest*.75)
            # The forward panes pick up a slightly lighter sky tone than the
            # door lights. A broad strip crosses each slab at a constant angle.
            upper_pane = max(0, min(1, (.54-side)/.18))
            sky = .19 + .10*upper_pane - .025*a
            offset = s - (.25 if rear else .18) - .23*a
            reflection = max(0, min(1, offset/.022, (.33-offset)/.055))
            bright_edge = max(0, 1 - abs(offset-.023)/.012)
            strength = .14*reflection + .065*bright_edge
            colour = []
            for dark, light, seat, sun in zip((38, 50, 59), (116, 144, 155),
                                             (35, 44, 49), (182, 199, 207)):
                base = dark + (light-dark)*sky
                base += (seat-base)*interior
                colour.append(round(base + (sun-base)*strength))
            pixels[x, y] = tuple(colour)
    return image


def apply_livery(parts, camouflage, glazing):
    """Remap painted body vertices in place; return the finished two atlases."""
    if camouflage.size != (1024, 1024):
        raise ValueError("Expected the 1024px Mi-24 paint and material atlas")
    for start in range(0, len(parts[0]), 4):
        quad = parts[0][start:start+4]
        if all(v[4] < SKIN_ROWS / 1024 for v in quad):
            parts[0][start:start+4] = [skin_uv(v) for v in quad]
    image = camouflage.convert("RGBA")
    image.paste(paint_skin(), (0, 0))
    # The belly panels and the two intake dust caps use dedicated swatches.
    for left, colour in ((0, BELLY), (256, DUST_CAP)):
        grain = image.crop((left, SKIN_ROWS, left + 128, 496)).convert("L")
        base = grain.getpixel((64, 72))
        channels = [grain.point(lambda v: v-base+c) for c in colour]
        image.paste(Image.merge("RGB", channels), (left, SKIN_ROWS))
    paint_pod_face(image)
    return image.convert("RGB"), smoke_glass(glazing)
