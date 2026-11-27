"""Recessed troop-cabin windows and the split doors on the Hind's flat sides."""


# Positions and sizes in the source Blockbench model (z, y, width, height).
WINDOWS = ((-48.5, 42.25, 9.0, 7.0), (-35.2, 43.0, 10.0, 7.5),
           (-21.9, 43.0, 10.0, 7.5), (-8.6, 43.0, 9.4, 7.5))


def window_outline(window, inset):
    z, y, width, height = window
    l, r = z - width / 2 + inset, z + width / 2 - inset
    b, t = y - height / 2 + inset, y + height / 2 - inset
    # Short clipped corners give the gasket a pressed-steel outline.
    cut = max(.28, .93 - .44 * inset)
    return [(l + cut, b), (r - cut, b), (r, b + cut), (r, t - cut),
            (r - cut, t), (l + cut, t), (l, t - cut), (l, b + cut)]


def split_polygon(polygon, distance):
    """Clip to both sides of a line, interpolating every vertex attribute."""
    inside, outside = [], []
    for p, q in zip(polygon, polygon[1:] + polygon[:1]):
        dp, dq = distance(p), distance(q)
        if dp >= -1e-10:
            inside.append(p)
        if dp <= 1e-10:
            outside.append(p)
        if (dp < -1e-10 and dq > 1e-10) or (dq < -1e-10 and dp > 1e-10):
            ratio = dp / (dp - dq)
            joint = tuple(x + (y - x) * ratio for x, y in zip(p, q))
            inside.append(joint)
            outside.append(joint)
    return inside, outside


def subtract_opening(polygon, outline):
    """Keep the strips surrounding the window in a convex side panel."""
    outside = []
    for a, b in zip(outline, outline[1:] + outline[:1]):
        def distance(vertex):
            return (b[0] - a[0]) * (vertex[1] - a[1]) - (b[1] - a[1]) * (vertex[2] - a[0])

        inside, strip = split_polygon(polygon, distance)
        if len(strip) >= 3:
            outside.append(strip)
        if len(inside) < 3:
            break
        polygon = inside
    return outside


def cut_cabin_windows(vertices, point):
    """Cut matching apertures in the original skin, retaining interpolated paint UVs."""
    holes = []
    for window in WINDOWS:
        yz = [point((0, y, z)) for z, y in window_outline(window, .24)]
        outline = [(z, y) for _, y, z in yz]
        edges = tuple((min(axis), max(axis)) for axis in zip(*outline))
        holes.append((outline, edges))
    result = []
    for i in range(0, len(vertices), 4):
        quad = vertices[i:i + 4]
        if abs(quad[0][5]) < .85:
            result.extend(quad)
            continue
        polygons = [quad]
        changed = False
        for outline, ((z0, z1), (y0, y1)) in holes:
            remainders = []
            for polygon in polygons:
                if (min(v[2] for v in polygon) >= z1 or max(v[2] for v in polygon) <= z0
                        or min(v[1] for v in polygon) >= y1 or max(v[1] for v in polygon) <= y0):
                    remainders.append(polygon)
                    continue
                remainders.extend(subtract_opening(polygon, outline))
                changed = True
            polygons = remainders
        if not changed:
            result.extend(quad)
            continue
        for polygon in polygons:
            # Flat facets share one normal; a fan also works for the little
            # triangular scraps where a hole straddles a fuselage station.
            a = polygon[0]
            for b, c in zip(polygon[1:], polygon[2:]):
                area = (b[2]-a[2])*(c[1]-a[1]) - (b[1]-a[1])*(c[2]-a[2])
                if abs(area) > 1e-10:
                    result.extend((a, b, c, c))
    return result


def wall_x(z):
    # Widths of the stock hull at the cabin frames. All of the window band
    # and the split door sit between the upper and lower longitudinal creases.
    if z < -45:
        return 21.6 + (z + 55) * .155
    if z < -38:
        return 23.15 + (z + 45) * (.85 / 7)
    return 24.


def add_cabin_windows(parts, point, normal):
    body, glass = parts[:2]
    skin = (295, 161)
    rubber = (184, 522)
    edge = (698, 401)
    seam = (575, 408)
    latch = (952, 398)

    def surface(side, z, y, depth):
        return point((side * (wall_x(z) + depth), y, z))

    def face(dest, side, positions, uvs):
        n = normal(*positions[:3])
        if n[0] * side < 0:
            positions = list(reversed(positions))
            uvs = list(reversed(uvs))
            n = normal(*positions[:3])
        for index in (range(4) if len(positions) == 4 else (0, 1, 2, 2)):
            dest.append((*positions[index], *uvs[index], *n))

    def body_face(side, corners, swatch):
        u, v = swatch
        strips = [corners]
        # The cabin narrows in front of the wing. Long door seams must follow
        # both bends or the middle of their ribbon disappears inside the skin.
        for station in (-45., -38.):
            cut = []
            for strip in strips:
                if not min(p[0] for p in strip) < station < max(p[0] for p in strip):
                    cut.append(strip)
                    continue
                cut.extend(split_polygon(strip, lambda p: station - p[0]))
            strips = cut
        for strip in strips:
            positions = [surface(side, *p) for p in strip]
            uvs = [((u + .08*z) / 1024, (v + .08*y) / 1024) for z, y, depth in strip]
            if len(strip) <= 4:
                face(body, side, positions, uvs)
            else:
                for j in range(1, len(strip) - 1):
                    ids = (0, j, j+1)
                    face(body, side, [positions[k] for k in ids], [uvs[k] for k in ids])

    def ring(side, outer, inner, d1, d2, paint):
        for i in range(len(outer)):
            j = (i+1) % len(outer)
            body_face(side, [(*outer[i], d1), (*outer[j], d1),
                             (*inner[j], d2), (*inner[i], d2)], paint)

    def plate(side, z0, z1, y0, y1, depth, paint):
        body_face(side, [(z0, y0, depth), (z1, y0, depth),
                         (z1, y1, depth), (z0, y1, depth)], paint)

    for side in (-1, 1):
        for index, window in enumerate(WINDOWS):
            rim, seat, gasket, pane = [window_outline(window, inset)
                                       for inset in (0, .35, .58, .84)]
            ring(side, rim, seat, .12, .19, skin)
            ring(side, seat, gasket, .19, -.16, edge)
            ring(side, gasket, pane, -.16, -.62, rubber)
            z, y, width, height = window
            center = surface(side, z, y, -.62)
            # Keep these flat ports in the cabin's reserved glazing strip.
            def uv(pz, py):
                return (.18 + .17*index + side*(pz-z)*.010, .965 - .174*((py-y)/height + .5))
            for i, (z1, y1) in enumerate(pane):
                z2, y2 = pane[(i+1) % len(pane)]
                positions = [center, surface(side, z1, y1, -.62), surface(side, z2, y2, -.62)]
                face(glass, side, positions, [uv(z,y), uv(z1,y1), uv(z2,y2)])

        # Two middle lights sit in a clamshell door. Its centre hinge and its
        # latch follow the side skin; the existing retractable step stays below.
        door = (-28.55, 36.35, 26.5, 25.4)
        outer = window_outline(door, 0)
        inner = window_outline(door, .31)
        ring(side, outer, inner, .12, .12, seam)
        plate(side, -41.6, -15.5, 38.08, 38.38, .14, edge)
        for z in (-37.3, -20.1):
            plate(side, z-1.20, z+1.20, 37.86, 38.54, .20, edge)
            plate(side, z-.76, z+.76, 38.16, 38.42, .29, latch)
        plate(side, -19.25, -16.45, 34.7, 35.65, .18, seam)
        plate(side, -18.95, -16.77, 35.06, 35.42, .34, latch)
