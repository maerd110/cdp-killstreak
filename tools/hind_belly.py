"""Rebuild the lower skin of the 1.11.16 native Hind project in Blockbench units."""

from bisect import bisect_right
from uuid import NAMESPACE_URL, uuid5

from hind_belly_paint import RECESS_FLOOR, RECESS_WALL, belly_uv


HULL = "铆接半硬壳机身"
BELLY = "Ventral hull · 折面机腹"
STATIONS = (-80, -68, -55, -45, -38, 0, 37, 47, 57)
BANDS = (0, .325, .65, .82, .955, 1)
# Front, rear, half-width and corner cut of the three stamped access plates.
COVERS = ((-63, -39, 9.25, 2.4), (-30, 15, 13.0, 2.1), (19, 34, 9.8, 1.55))
RECESS = (-59.5, -43)


def interpolate(knots, values, x):
    i = max(0, min(len(knots) - 2, bisect_right(knots, x) - 1))
    t = (x - knots[i]) / (knots[i+1] - knots[i])
    return values[i] + (values[i+1] - values[i]) * t


def reshape_belly(project):
    """Replace the stock shell between the gear bays; return its editable belly mesh."""
    for mesh in project["elements"]:
        if mesh["name"] == BELLY:
            return mesh
    hull, = (mesh for mesh in project["elements"] if mesh["name"] == HULL)
    origin = hull["origin"]
    positions = {k: tuple(p+o for p, o in zip(vertex, origin)) for k, vertex in hull["vertices"].items()}
    texture, = (i for i, t in enumerate(project["textures"]) if t["name"] == "hind_camouflage.png")

    widths, stock = [], []
    for z in STATIONS:
        section = [(x, y) for x, y, s in positions.values() if abs(s-z) < .001 and x > -.001]
        width = max(x for x, _ in section)
        heights = [min(y for x, y in section if abs(x - f*width) < .003) for f in BANDS]
        widths.append(width)
        stock.append(heights)
    rim = [row[-1] for row in stock]
    # The retained upswept tail has a single straight transverse edge here.
    # The old sagged keel stopped below it; meet this edge to close the gap.
    stock[-1][:2] = [stock[-1][2]] * 2
    removed = []
    for key, face in hull["faces"].items():
        vertices = [positions[v] for v in face["vertices"]]
        # Retain the transverse wall at the back of the nose-wheel recess.
        if (all(STATIONS[0]-.001 <= z <= STATIONS[-1]+.001 and
                y <= interpolate(STATIONS, rim, z) + .001 for _, y, z in vertices)
                and max(z for _, _, z in vertices) > STATIONS[0]+.001
                and min(z for _, _, z in vertices) < STATIONS[-1]-.001):
            removed.append(key)
    if not removed:
        raise ValueError("Expected the stock lower shell and its access covers")

    # The two end sections are exact copies of the source sill. Inside them the
    # central 65% of the beam becomes a flat floor, with two long sloping chines.
    shaping = (0, .65, 1, 1, 1, 1, 1, .55, 0)
    heights = []
    for row, weight in zip(stock, shaping):
        floor = row[0] - .45
        height = row[-1] - floor
        target = [floor + f * height for f in (0, 0, 0, .22, .66, 1)]
        heights.append([a+(b-a)*weight for a, b in zip(row, target)])
    columns = list(zip(*heights))
    def surface(x, z):
        width = interpolate(STATIONS, widths, z)
        levels = [interpolate(STATIONS, column, z) for column in columns]
        return (x, interpolate(BANDS, levels, abs(x)/width), z)

    vertices, faces, ids = {}, {}, {}
    def face(points, paint=None):
        corners = list(dict.fromkeys(points))
        if len(corners) < 3:
            return
        # Positive area as viewed in the x,z plane gives a downward face normal.
        area = sum(a[0]*b[2]-b[0]*a[2] for a, b in zip(corners, corners[1:]+corners[:1]))
        if area < 0:
            corners.reverse()
        keys, uv = [], {}
        for p in corners:
            if p not in ids:
                key = f"v{len(ids):x}"
                ids[p] = key
                vertices[key] = [round(v-o, 7) for v, o in zip(p, origin)]
            key = ids[p]
            keys.append(key)
            uv[key] = ([paint[0] + .12*p[0], paint[1] + .12*(p[2]+51)] if paint
                       else list(belly_uv(p[0], p[2])))
        faces[f"f{len(faces):x}"] = {"vertices": keys, "uv": uv, "texture": texture}

    bevel = .36
    slot_front, slot_back = RECESS
    slot_breaks = (slot_front, slot_front+.75, slot_front+1.4, slot_front+1.75,
                   slot_back-1.75, slot_back-1.4, slot_back-.75, slot_back)
    cuts = sorted({*STATIONS, *slot_breaks, *(z for a, b, _, c in COVERS
                                for z in (a, a+bevel, a+c, b-c, b-bevel, b))})
    rows = {}
    for z in cuts:
        width = interpolate(STATIONS, widths, z)
        outer, inner, drop = .325*width, .19*width, 0
        if z in (STATIONS[0], STATIONS[-1]):
            inner = outer
        for front, back, half, clip in COVERS:
            if front <= z <= back:
                distance = min(z-front, back-z)
                outer = half - max(0, clip-distance)
                inner = outer-bevel
                drop = .26 * min(1, distance/bevel)
        strip = []
        for x, offset in ((-.65*width, 0), (-outer, 0), (-inner, drop), (0, drop),
                          (inner, drop), (outer, 0), (.65*width, 0)):
            _, y, _ = surface(x, z)
            strip.append((x, y-offset, z))
        rows[z] = strip

    def recessed_strip(z):
        # The forward cover turns in at the opening. The lip projects slightly
        # from the cover and the four cut-corner returns end at a closed floor.
        edge, center, opposite = rows[z][2:5]
        distance = min(z-slot_front, slot_back-z)
        rise = min(1, max(0, distance/.75)) * .24
        depth = min(1, max(0, (distance-.75))) * 2.65
        outer = 7.5 - max(0, 1.4-max(0, distance))
        mouth, bottom = outer-.75, outer-1.7
        if z in COVERS[0][:2]:
            outer = mouth = bottom = 0
        cover_offset = surface(0, z)[1] - center[1]
        strip = [edge]
        for x, height in ((-outer, 0), (-mouth, -rise), (-bottom, depth-rise),
                          (0, depth-rise), (bottom, depth-rise), (mouth, -rise), (outer, 0)):
            strip.append((x, surface(x, z)[1] - cover_offset + height, z))
        return [*strip, opposite]

    for a, b in zip(cuts, cuts[1:]):
        front, back = rows[a], rows[b]
        if b == STATIONS[-1]:
            mid = len(front)//2
            for j in range(len(front)-1):
                face([front[j], front[j+1], back[0 if j < mid else -1]])
            face([front[mid], back[-1], back[0]])
            continue
        forward_cover = COVERS[0][0] <= a and b <= COVERS[0][1]
        for j in range(len(front)-1):
            if forward_cover and j in (2, 3):
                continue
            face([front[j], front[j+1], back[j+1], back[j]])
        if forward_cover:
            near, far = recessed_strip(a), recessed_strip(b)
            mid = (a+b) / 2
            inset = min(mid-slot_front, slot_back-mid)
            for j in range(len(near)-1):
                paint = None
                if inset >= .75 and 2 <= j <= 5:
                    paint = RECESS_FLOOR if inset >= 1.75 and j in (3, 4) else RECESS_WALL
                face([near[j], near[j+1], far[j+1], far[j]], paint)

    for start, end, w0, w1 in zip(STATIONS, STATIONS[1:], widths, widths[1:]):
        for side in (-1, 1):
            # Connect the densely cut inspection plates to the original sparsely
            # spaced body stations. No T-junction along the sidewall or plate edge.
            strip = [rows[z][0 if side == -1 else -1] for z in cuts if start <= z <= end]
            near, far = surface(side*.82*w0, start), surface(side*.82*w1, end)
            if len(strip) == 2:
                face([strip[0], near, far, strip[1]])
            else:
                middle = len(strip)//2
                for j, (a, b) in enumerate(zip(strip, strip[1:])):
                    face([a, near if j < middle else far, b])
                face([strip[middle], near, far])
            for a, b in ((.82, .955), (.955, 1)):
                face([surface(side*a*w0, start), surface(side*b*w0, start),
                      surface(side*b*w1, end), surface(side*a*w1, end)])

    uuid = str(uuid5(NAMESPACE_URL, "cdp/hind/mesh/ventral-shell"))
    mesh = dict(hull, name=BELLY, uuid=uuid, vertices=vertices, faces=faces)
    def insert_sibling(nodes):
        if hull["uuid"] in nodes:
            nodes.insert(nodes.index(hull["uuid"])+1, uuid)
            return True
        return any(insert_sibling(n["children"]) for n in nodes if isinstance(n, dict))
    if not insert_sibling(project["outliner"]):
        raise ValueError("Cannot locate the fuselage in the Blockbench outliner")
    for key in removed:
        del hull["faces"][key]
    used = {v for f in hull["faces"].values() for v in f["vertices"]}
    hull["vertices"] = {k: v for k, v in hull["vertices"].items() if k in used}
    project["elements"].append(mesh)
    return mesh
