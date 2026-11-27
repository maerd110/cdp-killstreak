"""Bake the hand-held field optic in player-hand coordinates (+Z faces the player)."""

import gzip
import math
import struct
from pathlib import Path

from build_guide_atlas import LENS_RECTS
from import_hind import normal


ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cdp_killstreak"
PAINT, GUARD, RUBBER, METAL, EDGE, RECESS, OBJECTIVE, AUX_GLASS = range(8)
SCREEN, INDICATOR, GRIP, BRUSHED, OCULAR, BUTTON, PLATE = range(8, 15)
REAR = ((1, 0, 0), (0, 1, 0), (0, 0, 1))
FRONT = ((-1, 0, 0), (0, 1, 0), (0, 0, -1))
TOP = ((1, 0, 0), (0, 0, -1), (0, 1, 0))
RIGHT = ((0, 0, -1), (0, 1, 0), (1, 0, 0))
LEFT = ((0, 0, 1), (0, 1, 0), (-1, 0, 0))


def local(origin, frame, x, y, z):
    return tuple(o + x*a + y*b + z*c for o, a, b, c in zip(origin, *frame))


def panel(w, h, cut):
    """Chamfered panel outline; dimensions are half-extents."""
    return [(-w+cut, -h), (w-cut, -h), (w, -h+cut), (w, h-cut),
            (w-cut, h), (-w+cut, h), (-w, h-cut), (-w, -h+cut)]


def atlas_uv(tile, u, v):
    # Sample inside the texture's padded cells, even on the outer silhouette.
    if tile in LENS_RECTS:
        left, top, right, bottom = LENS_RECTS[tile]
        return ((left + (right-left)*u)/256, (top + (bottom-top)*v)/256)
    return ((32 * (tile % 8) + 1 + 30*u) / 256, (64 * (tile // 8) + 2 + 60*v) / 256)


class Mesh:
    def __init__(self):
        self.data = bytearray()

    def face(self, tile, points, texcoords, normals=None):
        if normals is None:
            direction = normal(*points[:3])
            if direction is None:
                raise ValueError("Degenerate guide face")
            normals = [direction] * len(points)
        vertices = [struct.pack(">8f", *p, *atlas_uv(tile, *uv), *n)
                    for p, uv, n in zip(points, texcoords, normals)]
        if len(vertices) == 3:
            vertices.append(vertices[-1])
        self.data.extend(b"".join(vertices))

    def shell(self, origin, frame, outline, sections, cap):
        """Extrude an outline through (axial position, perimeter scale, finish) stations."""
        rings = [[local(origin, frame, x*s, y*s, depth) for x, y in outline]
                 for depth, s, _ in sections]
        lo_x, hi_x = min(x for x, _ in outline), max(x for x, _ in outline)
        lo_y, hi_y = min(y for _, y in outline), max(y for _, y in outline)
        chart = [((x-lo_x)/(hi_x-lo_x), (hi_y-y)/(hi_y-lo_y)) for x, y in outline]
        for j, (a, b) in enumerate(zip(rings, rings[1:])):
            for i in range(len(outline)):
                k = (i+1) % len(a)
                self.face(sections[j+1][2], (a[i], a[k], b[k], b[i]), ((0,1), (1,1), (1,0), (0,0)))
        for ring, order, tile in ((rings[0], -1, sections[0][2]), (rings[-1], 1, cap)):
            # A fan around an interior centre also works for the bevels on the silhouette.
            centre = tuple(sum(p[j] for p in ring)/len(ring) for j in range(3))
            uv = tuple(sum(p[j] for p in chart)/len(chart) for j in range(2))
            for i in range(len(ring)):
                k = (i+order) % len(ring)
                self.face(tile, (centre, ring[i], ring[k]), (uv, chart[i], chart[k]))

    def optic(self, origin, frame, profile, sides=32, oval=1, cup=False):
        """Turn a radial profile. Lens surfaces share a continuous planar texture chart."""
        glass = (OBJECTIVE, AUX_GLASS, OCULAR, BUTTON, INDICATOR)
        glass_radii = {tile: max(max(a[1], b[1]) for a, b in zip(profile, profile[1:]) if b[2] == tile)
                       for tile in glass if any(p[2] == tile for p in profile[1:])}
        circle = [(math.cos(i*math.tau/sides), math.sin(i*math.tau/sides)) for i in range(sides)]
        for (t0, r0, _), (t1, r1, tile) in zip(profile, profile[1:]):
            rings = []
            for depth, radius in ((t0, r0), (t1, r1)):
                ring = []
                for i in range(sides+1):
                    c, s = circle[i % sides]
                    # The soft lip projects further at the brow than against the cheek.
                    rise = min(1, max(0, (depth-.165)/.051)) if cup else 0
                    p = local(origin, frame, radius*c, radius*s*oval, depth+.008*rise*s)
                    if tile in glass or t0 == t1:
                        limit = glass_radii.get(tile, max(r0, r1))
                        uv = (.5+.5*c*radius/limit, .5-.5*s*radius/limit)
                    else:
                        uv = (i/sides, 1 if depth == t0 else 0)
                    n = ((t1-t0)*c, (t1-t0)*s/oval, r0-r1)
                    if radius == 0:
                        n = (0, 0, math.copysign(1, r0-r1))
                    length = math.hypot(*n)
                    world = local((0,0,0), frame, *(v/length for v in n))
                    ring.append((p, uv, world))
                rings.append(ring)
            a, b = rings
            for i in range(sides):
                if r0 == 0:
                    corners = (a[i], b[i+1], b[i])
                elif r1 == 0:
                    corners = (a[i], a[i+1], b[i])
                else:
                    corners = (a[i], a[i+1], b[i+1], b[i])
                self.face(tile, *zip(*corners))


def body(mesh):
    # The receiver has a raised left brow and sloped right shoulder, above a separate rubber sole.
    housing = [(-.112,-.090), (.083,-.090), (.116,-.077), (.140,-.045), (.140,.047),
               (.122,.071), (.078,.100), (-.074,.105), (-.111,.096), (-.138,.070),
               (-.146,.039), (-.146,-.048)]
    mesh.shell((0,.017,0), REAR, housing,
               [(-.148,.89,GUARD), (-.141,.97,GUARD), (-.124,1,PAINT), (.061,1,PAINT),
                (.064,.987,GUARD), (.069,.987,RECESS), (.072,.999,GUARD),
                (.104,.983,PAINT), (.125,.903,PAINT)], GUARD)
    mesh.shell((-.009,-.058,-.008), TOP, panel(.127,.133,.023),
               [(-.036,.86,RUBBER), (-.030,.95,RUBBER), (-.015,1,GUARD), (0,1,GUARD)], RUBBER)

    # The rear control panel is readable when the hands hold the eyecup below the player's view.
    mesh.shell((-.075,.045,0), REAR, panel(.052,.037,.007),
               [(.113,.97,GUARD), (.129,1,GUARD), (.136,.94,METAL)], METAL)
    mesh.shell((-.075,.050,0), REAR, panel(.042,.018,.0025),
               [(.136,1,RECESS), (.138,.94,RECESS)], SCREEN)
    for x in (-.098, -.077):
        mesh.optic((x,.021,0), REAR, [(.135,.0065,RUBBER), (.139,.0062,RUBBER),
                                     (.140,.0058,GUARD), (.140,0,BUTTON)], sides=14)
    mesh.optic((-.048,.020,0), REAR, [(.135,.0037,RECESS), (.139,.0034,METAL),
                                      (.139,0,INDICATOR)], sides=12)
    mesh.shell((-.078,-.018,0), REAR, panel(.025,.007,.0018),
               [(.121,1,METAL), (.127,1,METAL)], PLATE)

    # Top access cover, inset thumb controls and protected switch shoulders.
    mesh.shell((-.042,0,-.017), TOP, panel(.053,.062,.012),
               [(.108,.96,GUARD), (.120,1,RECESS), (.125,.96,PAINT)], PAINT)
    for z in (-.036,.009):
        mesh.shell((-.040,0,z), TOP, panel(.027,.010,.004),
                   [(.124,.97,RECESS), (.129,1,RUBBER), (.132,.86,GUARD)], RUBBER)
    for x in (-.079,-.001):
        mesh.shell((x,0,-.018), TOP, panel(.004,.046,.003),
                   [(.120,1,GUARD), (.134,1,GUARD), (.137,.80,PAINT)], PAINT)


def grips(mesh):
    contour = [(-.084,-.050), (-.069,-.086), (-.048,-.103), (.043,-.105), (.070,-.087),
               (.084,-.054), (.077,.038), (.053,.069), (-.046,.073), (-.077,.051)]
    mesh.shell((0,-.011,.007), RIGHT, contour,
               [(.095,.88,GUARD), (.129,1,PAINT), (.158,.99,GUARD), (.173,.92,GUARD)], GUARD)
    mesh.shell((0,-.014,.006), RIGHT, contour,
               [(.165,.84,GUARD), (.177,.84,RUBBER), (.183,.77,GRIP)], GRIP)
    for y, w in ((-.067,.040), (-.048,.050), (-.029,.055), (-.010,.054)):
        mesh.shell((0,y,.006), RIGHT, panel(w,.0025,.002),
                   [(.182,1,RUBBER), (.186,.93,RUBBER)], GRIP)
    mesh.shell((0,.010,-.014), LEFT, panel(.104,.054,.015),
               [(.132,.98,GUARD), (.146,1,GUARD), (.151,.94,PAINT)], PAINT)
    mesh.shell((0,.004,-.021), LEFT, panel(.071,.035,.010),
               [(.150,.99,RECESS), (.153,.95,GUARD)], BRUSHED)
    for z in (-.102,.074):
        mesh.optic((0,.033,z), LEFT, [(.150,.0048,METAL), (.153,.0043,GUARD),
                                     (.153,0,BUTTON)], sides=12)


def lenses(mesh):
    # Distinct optical apertures, each with a recessed glass dome and a separate annular seal.
    for x, y, radius, tip, glass in ((.048,.034,.066,.210,OBJECTIVE), (-.079,.044,.041,.186,AUX_GLASS)):
        mesh.optic((x,y,0), FRONT,
                   [(.125, radius*1.06,GUARD), (.148,radius*1.10,PAINT), (.158,radius*1.055,GUARD),
                    (tip-.009,radius,METAL), (tip-.003,radius*1.013,RUBBER), (tip,radius*.977,RUBBER),
                    (tip,radius*.856,GUARD), (tip-.004,radius*.81,RECESS),
                    (tip-.018,radius*.805,RECESS), (tip-.019,radius*.765,EDGE),
                    (tip-.017,radius*.54,glass), (tip-.016,0,glass)])
    for x, y in ((-.033,.094), (-.101,-.040), (.070,-.046)):
        mesh.optic((x,y,0), FRONT, [(.146,.0040,RECESS), (.149,.0040,RECESS), (.150,.0035,METAL),
                                   (.150,.0016,BRUSHED), (.149,.0016,RECESS), (.149,0,RECESS)], sides=8)
    mesh.optic((.053,.040,0), REAR,
               [(.103,.046,GUARD), (.122,.052,GUARD), (.130,.053,METAL), (.135,.055,RUBBER),
                (.146,.055,RUBBER), (.149,.050,GUARD), (.160,.049,RUBBER), (.177,.054,RUBBER),
                (.199,.067,RUBBER), (.211,.070,RUBBER), (.216,.068,RUBBER),
                (.217,.061,GUARD), (.211,.059,RUBBER), (.184,.047,RECESS),
                (.170,.039,RUBBER), (.167,.037,METAL), (.166,.034,RECESS),
                (.168,.026,OCULAR), (.169,0,OCULAR)], sides=40, oval=1.04, cup=True)


def bake():
    mesh = Mesh()
    body(mesh)
    grips(mesh)
    lenses(mesh)
    header = b"CDPM\x01" + struct.pack(">3fBBI", 0, 0, 0, 1, 0, len(mesh.data)//32)
    target = ASSETS / "models/entity/mortar_guide.mesh.gz"
    target.write_bytes(gzip.compress(header + mesh.data, mtime=0))


if __name__ == "__main__":
    bake()
