"""Bake the gunship's three exterior barrel meshes into its CDPM asset."""

import gzip
import math
import random
import struct
from pathlib import Path

from gunship_ports import fabric_tone, port_vertices

# Each 32px strip has a gutter to prevent neighbouring finishes bleeding at a distance.
DARK, STEEL, EDGE, BORE = range(4)
PAINT = 6


def metal_atlas():
    from PIL import Image

    rng = random.Random(130)
    atlas = Image.new("RGB", (128, 256))
    finishes = (
        (0, 32, (49, 55, 57)), (32, 32, (68, 75, 77)), (64, 32, (89, 94, 93)),
        (96, 32, (22, 24, 24)), (128, 64, (52, 55, 58)), (192, 64, (91, 97, 100)),
    )
    for row, height, base in finishes:
        grain = [rng.uniform(-1.6, 1.6) for _ in range(height)]
        for y in range(height):
            for x in range(128):
                brushed = grain[y] + rng.uniform(-2.5, 2.5)
                patina = 1.8 * math.sin(x / 17 + math.sin(y * math.tau / height))
                value = (brushed + patina) * (.4 if row == 96 else 1)
                if row == 128:
                    # Bake soft creases into the matching cloth panel, from the flange to the cuff.
                    panel = min(y // 21, 2)
                    radius = min(1, max(0, (y + .5 - 1 - 21*panel) / 18))
                    angle = (x + .5 - 2) * math.tau / 123
                    value += fabric_tone(panel, angle, radius) + 1.4 * ((x+y) % 2)
                atlas.putpixel((x, row + y), tuple(round(c + value) for c in base))
    return atlas

# In-game mesh coordinates: the centre of the existing port and the muzzle flash.
MOUNTS = (
    ((-.54851, -.168, -1.190), (-.873, -.190, -1.190)),
    ((-.54525, -.140, 1.806), (-.982, -.169, 1.815)),
    ((-.52884, -.126, 2.422), (-1.177, -.176, 2.434)),
)


def cross(a, b):
    return (a[1]*b[2] - a[2]*b[1], a[2]*b[0] - a[0]*b[2], a[0]*b[1] - a[1]*b[0])


def unit(vector):
    length = math.hypot(*vector)
    return tuple(x / length for x in vector)


class Barrel:
    def __init__(self, root, tip):
        self.root = root
        self.length = math.dist(root, tip)
        self.axis = unit(tuple(b - a for a, b in zip(root, tip)))
        self.side = unit(cross(self.axis, (0, 1, 0)))
        self.up = cross(self.side, self.axis)
        self.vertices = bytearray()

    def turn(self, sides, profile, up=0, side=0):
        """Each profile row ends a span at (fraction of barrel length, radius, atlas patch)."""
        origin = tuple(p + up*u + side*s for p, u, s in zip(self.root, self.up, self.side))
        angles = [i * math.tau / sides for i in range(sides)]
        circle = [(math.cos(a), math.sin(a)) for a in angles]
        radials = [tuple(c*u + s*v for u, v in zip(self.up, self.side)) for c, s in circle]

        for (t0, r0, _), (t1, r1, patch) in zip(profile, profile[1:]):
            advance, dr = (t1 - t0) * self.length, r1 - r0
            normals = [unit(tuple(advance*n - dr*a for n, a in zip(radial, self.axis))) for radial in radials]
            rings = []
            for t, radius in ((t0, r0), (t1, r1)):
                ring = []
                for i in range(sides + 1):
                    j = i % sides
                    pos = tuple(o + t*self.length*a + radius*n for o, a, n in zip(origin, self.axis, radials[j]))
                    if advance == 0:
                        c, s = circle[j]
                        fraction = 0.5 * radius / max(r0, r1)
                        u, v = 0.5 + fraction*c, 0.5 + fraction*s
                    else:
                        u, v = (t - t0) / (t1 - t0), i / sides
                    uv = ((2 + 124*u) / 128, (32*patch + 2 + 28*v) / 256)
                    ring.append(struct.pack(">8f", *pos, *uv, *normals[j]))
                rings.append(ring)
            start, end = rings
            for i in range(sides):
                # CDPM encodes triangles as quads with the last vertex repeated.
                if r0 == 0:
                    quad = (start[i], end[i+1], end[i], end[i])
                else:
                    quad = (start[i], start[i+1], end[i+1], end[i] if r1 else end[i+1])
                self.vertices.extend(b"".join(quad))


def light_barrel(barrel):
    # The port sleeve ends in a thin rolled edge above the exposed bundle.
    barrel.turn(24, [(0, 0, DARK), (0, .060, DARK), (.06, .063, STEEL), (.14, .062, DARK),
                     (.20, .056, DARK), (.30, .053, STEEL), (.32, .054, DARK),
                     (.344, .054, DARK), (.351, .052, STEEL), (.351, 0, DARK)])
    for i in range(5):
        angle = i * math.tau / 5
        barrel.turn(16, [(.345, .0138, DARK), (.923, .0129, STEEL), (.994, .0129, DARK),
                         (1, .0122, STEEL), (1, .0088, STEEL), (.996, .0081, DARK),
                         (.976, .0081, BORE), (.976, 0, BORE)],
                    .029 * math.cos(angle), .029 * math.sin(angle))
    barrel.turn(24, [(.684, .042, DARK), (.684, .043, DARK), (.690, .0445, STEEL),
                     (.722, .0445, DARK), (.728, .043, STEEL), (.728, .042, DARK), (.684, .042, DARK)])
    # Seat the front plate behind the recessed dark mouths so all five openings read from an oblique angle.
    barrel.turn(30, [(.896, 0, DARK), (.896, .0418, DARK), (.906, .044, STEEL),
                     (.958, .044, DARK), (.971, .0428, STEEL), (.971, 0, STEEL)])


def medium_barrel(barrel):
    # Slender tapered tube under the sleeve, with a lightly flared crown.
    barrel.turn(24, [(0, 0, DARK), (0, .068, DARK), (.042, .069, STEEL), (.14, .065, DARK),
                     (.16, .055, STEEL), (.19, .055, DARK), (.20, .051, STEEL), (.35, .048, STEEL),
                     (.36, .049, DARK), (.386, .049, DARK), (.40, .046, STEEL), (.41, .034, DARK),
                     (.81, .0245, STEEL), (.84, .0245, DARK), (.93, .031, DARK), (.987, .031, STEEL),
                     (1, .029, EDGE), (1, .020, STEEL), (.981, .0185, DARK), (.89, .018, BORE), (.89, 0, BORE)])
    flange_heads(barrel, radius=.060, start=.146, end=.166, size=.0035, count=6)


def heavy_barrel(barrel):
    # The exposed tube has a plain rolled lip and emerges through a rounded triangular plate.
    barrel.turn(36, [(0, 0, DARK), (0, .099, DARK), (.18, .095, DARK), (.235, .076, DARK),
                     (.30, .070, STEEL), (.405, .068, STEEL), (.42, .054, DARK),
                     (.96, .052, PAINT), (.994, .052, PAINT), (1, .051, STEEL),
                     (1, .045, EDGE), (.988, .044, DARK), (.84, .043, BORE), (.84, 0, BORE)])
    for offset in (-.048, .048):
        barrel.turn(12, [(.15, .017, DARK), (.21, .022, DARK), (.39, .018, STEEL), (.418, .017, DARK)],
                    up=.069, side=offset)
    heavy_plate(barrel)


def heavy_plate(barrel):
    corners = ((.125, 0), (-.069, .114), (-.069, -.114))
    outline = []
    for i, corner in enumerate(corners):
        prev, nxt = corners[i-1], corners[(i+1) % 3]
        before = tuple(.78*p + .22*q for p, q in zip(corner, prev))
        after = tuple(.78*p + .22*q for p, q in zip(corner, nxt))
        for step in range(5):
            t = step / 4
            outline.append(tuple((1-t)**2*a + 2*t*(1-t)*b + t*t*c for a, b, c in zip(before, corner, after)))
        # Subdivide the straight edges so the opening around the tube stays round.
        for t in (.34, .50, .66):
            outline.append(tuple((1-t)*a + t*b for a, b in zip(corner, nxt)))

    def point(station, coord):
        return tuple(o + station*barrel.length*a + coord[0]*u + coord[1]*s
                     for o, a, u, s in zip(barrel.root, barrel.axis, barrel.up, barrel.side))

    rear, front = .414, .430
    inward = tuple(-x for x in barrel.axis)

    def face(corners, normal, patch):
        for station, coord in corners:
            u = .5 + coord[1]*3.5
            v = .5 + coord[0]*3.5
            uv = ((2 + 124*u)/128, (32*patch + 2 + 28*v)/256)
            barrel.vertices.extend(struct.pack(">8f", *point(station, coord), *uv, *normal))

    for i, a in enumerate(outline):
        b = outline[(i+1) % len(outline)]
        inner_a = tuple(.053*c / math.hypot(*a) for c in a)
        inner_b = tuple(.053*c / math.hypot(*b) for c in b)
        edge = unit(tuple((b[1]-a[1])*u - (b[0]-a[0])*s for u, s in zip(barrel.up, barrel.side)))
        face(((front,a), (front,b), (front,inner_b), (front,inner_a)), barrel.axis, DARK)
        face(((rear,b), (rear,a), (rear,inner_a), (rear,inner_b)), inward, DARK)
        face(((rear,a), (rear,b), (front,b), (front,a)), edge, STEEL)
    for up, side in ((.086, 0), (-.053, .080), (-.053, -.080)):
        barrel.turn(8, [(front, .0038, DARK), (front+.003, .0035, STEEL), (front+.003, 0, STEEL)], up, side)


def flange_heads(barrel, radius, start, end, size, count):
    # Low hexagonal heads break up the smooth shoulder on the wider housings.
    for i in range(count):
        angle = math.tau * (i + .5) / count
        barrel.turn(6, [(start, size, DARK), (end, size, DARK),
                        (end + .002, size*.84, STEEL), (end + .002, 0, STEEL)],
                    up=radius*math.cos(angle), side=radius*math.sin(angle))


def refine_gunship(assets):
    path = assets / "models/entity/ac130u.mesh.gz"
    data = gzip.decompress(path.read_bytes())
    if data[:5] != b"CDPM\x01":
        raise ValueError("Unexpected gunship mesh format")
    # Material 0 is the imported airframe. Material 1 on the body is the fixed port trim.
    # Replace the latter on rebakes so that it stays stationary during barrel recoil.
    offset = 5
    output = bytearray(data[:5])
    fixed_ports = b"".join(port_vertices(i, *mount) for i, mount in enumerate(MOUNTS))
    for part in range(5):
        start = offset
        batches = data[offset + 12]
        offset += 13
        for _ in range(batches):
            batch_start = offset
            material, count = struct.unpack_from(">BI", data, offset)
            offset += 5 + 32 * count
            if part == 0 and material == 0:
                output.extend(data[start:start+12] + bytes([2]))
                output.extend(data[batch_start:offset])
                output.extend(struct.pack(">BI", 1, len(fixed_ports) // 32))
                output.extend(fixed_ports)
        if part != 0:
            output.extend(data[start:offset])
    for mount, sculpt in zip(MOUNTS, (light_barrel, medium_barrel, heavy_barrel)):
        barrel = Barrel(*mount)
        sculpt(barrel)
        output.extend(struct.pack(">3fBBI", 0, 0, 0, 1, 1, len(barrel.vertices) // 32))
        output.extend(barrel.vertices)
    path.write_bytes(gzip.compress(output, mtime=0))
    metal_atlas().save(assets / "textures/entity/ac130u_1.png", optimize=True)


if __name__ == "__main__":
    assets = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cdp_killstreak"
    refine_gunship(assets)
