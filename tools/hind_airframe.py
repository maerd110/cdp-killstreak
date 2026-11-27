"""Shape the Hind's lower hull and exterior fixtures."""

import math

from hind_pods import add_wing_pods


# Anchors in the original 1024-pixel camouflage atlas.
SKIN = (307, 153)
BELLY = (60, 410)
METAL = (780, 651)
GLASS = (164, 528)
EDGE = (567, 654)
WELL = (951, 407)
PRIMER = (60, 520)


def shape_tail_fixture(name, positions, point):
    """Reshape the fixed tail pieces in the source model, before face normals are built."""
    fin = name in ("Dorsal stabilizer", "Painted fin cap", "Beacon base", "Red position light",
                   "Port fin star white", "Port fin star red", "Starboard fin star white", "Starboard fin star red")
    skid = name.startswith("Tail bumper ")
    if not (fin or skid or name == "Tail drive cheek"):
        return

    origin = point((0, 0, 0))
    scale = point((1, 0, 0))[0] - origin[0]
    for key, vertex in positions.items():
        x, y, z = ((v - offset) / scale for v, offset in zip(vertex, origin))
        if fin:
            # Keep the original six-sided section. Its broad root rises to a
            # short sloping cap that meets the existing tail-rotor gearbox.
            height = y - 49
            x *= 1.23
            y = 49 + .70 * height - .085 * (z - 172)
            z -= .26 * height
        elif skid:
            # Translate each end of the existing struts as a single section so
            # the shoe remains level and the two thin legs keep their gauge.
            if y < 44:
                y -= 16
                z -= 4.6
            elif name == "Tail bumper forward leg":
                y -= 3.5
                z -= 9
        else:
            # The port-side collar seats against the pylon; its outboard face
            # still mates with the original gearbox and animated rotor axle.
            x += 1.65 * max(0, (x + 6.8) / 2.4)
        positions[key] = point((x, y, z))


def belly_panel(result, quad, nose_z, normal):
    """Form each bottom skin panel, including its recess or removable covers."""
    a, b, c, d = quad

    def sample(t, s, raised=0):
        p = [a[k] + s * (d[k] - a[k]) for k in range(5)]
        q = [b[k] + s * (c[k] - b[k]) for k in range(5)]
        x, y, z, u, v = (p[k] + (q[k] - p[k]) * t for k in range(5))
        # Interpolate the four hard facets, including positions between the chines.
        i = min(3, int(t * 4))
        h, j = i / 4, (i + 1) / 4
        sag = h*(1-h) + (t-h)*4*(j*(1-j) - h*(1-h))
        return x, y - (q[0]-p[0]) * .48 * sag + raised, z, u, v

    def emit(corners, swatch=None):
        direction = normal(*(v[:3] for v in corners[:3]))
        for x, y, z, u, v in corners:
            if swatch:
                u, v = (swatch[0] + 8*x) / 1024, (swatch[1] + 8*z) / 1024
            result.append((x, y, z, u, v, *direction))

    def patch(left, right, front, back, offset=0, paint=None):
        emit((sample(left, front, offset), sample(right, front, offset),
              sample(right, back, offset), sample(left, back, offset)), paint)

    # The front gear leg passes through this actual opening in the bottom skin.
    # Raise the centre two strips to form the well and turn their exposed edges in.
    near_nose = (a[2] + d[2]) / 2 - nose_z
    if .42 < near_nose < 1:
        depth = .09
        for left, right in ((0, .25), (.75, 1)):
            patch(left, right, 0, 1)
        for left, right in ((.25, .5), (.5, .75)):
            patch(left, right, 0, 1, depth, WELL)
            for s, end in ((0, a), (1, d)):
                if min(abs(end[2] - nose_z - bound) for bound in (.4255, .999)) < .001:
                    lip = [sample(left,s), sample(right,s), sample(right,s,depth), sample(left,s,depth)]
                    emit(lip if s == 0 else lip[::-1], PRIMER)
        for t in (.25, .75):
            lip = [sample(t,0), sample(t,0,depth), sample(t,1,depth), sample(t,1)]
            emit(lip if t == .25 else lip[::-1], PRIMER)
        return

    if 1.0 < near_nose < 1.82:
        # Pressed longitudinal edges stiffen the forward tray. They fair back
        # into the skin before the cabin access covers.
        ts = (0,.10,.133,.165,.25,.5,.75,.835,.867,.90,1)
        for l,r in zip(ts,ts[1:]):
            for f,bk in ((0,.18),(.18,.82),(.82,1)):
                pts = []
                for t,s in ((l,f),(r,f),(r,bk),(l,bk)):
                    taper = min(1, (a[2]-nose_z-.995 + s*(d[2]-a[2]))/.065,
                                (1.785-a[2]+nose_z - s*(d[2]-a[2]))/.085)
                    h = -.021*max(0,taper) if t in (.133,.867) else 0
                    pts.append(sample(t,s,h))
                emit(pts)
        if 1.26 < near_nose < 1.40:
            # A low, tapered vent under the cockpit. Its recessed aft opening
            # and the leading bevel are readable from the side as well as below.
            for l,r in ((.28,.47),(.53,.72)):
                base = [sample(l+.044,.16),sample(r-.044,.16),sample(r,.67),sample(l,.67)]
                cap  = [sample(l+.044,.16,-.002),sample(r-.044,.16,-.002),
                        sample(r,.67,-.032),sample(l,.67,-.032)]
                emit(cap, PRIMER)
                for i in (1,2,3):
                    j = (i+1)%4
                    emit((base[i],base[j],cap[j],cap[i]), WELL if i == 2 else PRIMER)
        return
    if d[2] - a[2] < .60:
        for left, right in zip((0, .25, .5, .75), (.25, .5, .75, 1)):
            patch(left, right, 0, 1)
        return

    # The forward station has two handed access covers. The rear one is a
    # single broad inspection plate. Their seams are bevels in the hull itself.
    twin = a[2] < -.6
    bays = ((.12,.42), (.45,.90)) if twin else ((.20,.78),)
    bevel = .012
    ts = sorted({0, .25, .5, .75, 1, *(x for l,r in bays for x in (l,l+bevel,r-bevel,r))})
    ss = (0,.09,.102,.175,.79,.87,.882,1)
    def lift(t,s):
        return -.008 if ss[2] <= s <= ss[-3] and any(l+bevel <= t <= r-bevel for l,r in bays) else 0
    def chamfer(t,s):
        if s not in (ss[1],ss[2],ss[-3],ss[-2]):
            return t
        return t + sum(.053 * (max(0,1-abs(t-l)/.080)-max(0,1-abs(t-r)/.080)) for l,r in bays)
    for l,r in zip(ts,ts[1:]):
        for f,bk in zip(ss,ss[1:]):
            uv = ((l,f),(r,f),(r,bk),(l,bk))
            offsets = [lift(t,s) for t,s in uv]
            finish = PRIMER if min(offsets) != max(offsets) else None
            emit([sample(chamfer(t,s),s,h) for (t,s),h in zip(uv,offsets)], finish)
    for l,r in bays:
        for s in (.22,.72):
            t = l+.07
            patch(t,t+.046,s,s+.035,-.0095,WELL)
            patch(t+.008,t+.035,s+.008,s+.026,-.011,PRIMER)
    if not twin:
        # Shallow cooling slots follow the rear cover on one side of its ridge.
        for s in (.29,.43,.57):
            l,r = .51,.68
            emit((sample(l,s,-.008),sample(r,s,-.008),
                  sample(r,s+.045,-.019),sample(l,s+.045,-.019)),PRIMER)
            emit((sample(l,s+.045,-.019),sample(r,s+.045,-.019),
                  sample(r,s+.059,-.008),sample(l,s+.059,-.008)),WELL)


def shape_hull(vertices, normal):
    """Shape the nose cheeks, bevel the nose cap and crease the belly between the chines."""
    result = []
    nose_z = min(v[2] for v in vertices)
    nose_edge = {}
    for i in range(0, len(vertices), 4):
        quad = vertices[i:i + 4]
        a, b, c, d = quad
        if all(abs(v[2] - nose_z) < 1e-5 for v in quad):
            for v in quad:
                nose_edge[v[:3]] = v
            continue
        if (abs(a[6]) < 1e-7 and abs(a[5]) > .75 and abs(a[2] - b[2]) < 1e-7
                and max(v[2] for v in quad) <= nose_z + 1.001):
            # The tall slab below the canopy rolls under the nose in three
            # broad planes. Keep its upper edge flush with the side louvers.
            side = 1 if a[0] > 0 else -1
            def cheek_edge(p, q):
                low, high = sorted((p, q), key=lambda v: v[1])
                station = low[2] - nose_z
                depth = .050 * max(0, min(1, station / .24, (.998 - station) / .35))
                edge = []
                for t, offset in ((0, 0), (.15, .91), (.28, 1), (.47, 0), (1, 0)):
                    x, y, z, u, v = (l + (h - l) * t for l, h in zip(low[:5], high[:5]))
                    edge.append((x + side * depth * offset, y, z, u, v))
                return edge if p[1] < q[1] else edge[::-1]
            front, rear = cheek_edge(a, b), cheek_edge(d, c)
            for j in range(len(front) - 1):
                face = (front[j], front[j+1], rear[j+1], rear[j])
                direction = normal(*(v[:3] for v in face[:3]))
                result.extend((*v, *direction) for v in face)
            continue
        if (a[6] > -.85 or a[0] >= 0 or abs(a[0] + b[0]) > 1e-5
                or abs(a[2] - b[2]) > 1e-5 or abs(c[2] - d[2]) > 1e-5):
            result.extend(quad)
            continue

        belly_panel(result, quad, nose_z, normal)

    # Two bevels leave a narrow, flat centre panel. Keep the authored hard
    # normals at every break, including where the nose meets the side skin.
    center_y = (min(v[1] for v in nose_edge) + max(v[1] for v in nose_edge)) / 2
    ring = sorted(nose_edge.values(), key=lambda v: math.atan2(v[1] - center_y, v[0]))
    previous = [v[:5] for v in ring]
    for fraction, depth in ((.76, .032), (.43, .055)):
        current = [(x * fraction, center_y + (y - center_y) * fraction, z - depth, u, v)
                   for x, y, z, u, v, *_ in ring]
        for i in range(len(ring)):
            j = (i + 1) % len(ring)
            quad = previous[i], current[i], current[j], previous[j]
            n = normal(*(v[:3] for v in quad[:3]))
            result.extend((*v, *n) for v in quad)
        previous = current
    center = tuple(sum(column) / len(previous) for column in zip(*previous))
    for i, v in enumerate(previous):
        tip = previous[(i+1) % len(previous)], v, center, center
        result.extend((*p, 0, 0, -1) for p in tip)
    return result


def add_dorsal_intake(body, point, normal):
    """Build the low, bevelled scoop between the two engine cowls."""
    def section(z, width, floor, roof):
        return [(width * x, floor + (roof - floor) * y, z) for x, y in (
            (-1, 0), (1, 0), (1, .54), (.74, .86), (.45, 1),
            (-.45, 1), (-.74, .86), (-1, .54))]

    def face(corners, paint):
        direction = normal(*corners[:3])
        for x, y, z in corners:
            body.append((*point((x, y, z)), (paint[0] + .14 * (z + x)) / 1024,
                         (paint[1] - .10 * y) / 1024, *direction))

    lip = section(-32, 7.5, 70, 84.3)
    crown = section(-28, 8.3, 69, 85.8)
    shoulder = section(-20, 8.4, 69, 84.2)
    base = section(-7, 6.7, 70, 75)
    opening = section(-32, 6.1, 71.0, 82.8)
    throat = section(-27, 5.4, 72.3, 81.2)
    # The lip turns back into an open, dark throat. The rear end of the
    # housing is buried in the transmission cover ahead of the rotor mast.
    for i in range(len(lip)):
        j = (i + 1) % len(lip)
        for front, rear in ((lip, crown), (crown, shoulder), (shoulder, base)):
            face((front[i], front[j], rear[j], rear[i]), SKIN)
        face((lip[i], opening[i], opening[j], lip[j]), SKIN)
        face((opening[i], throat[i], throat[j], opening[j]), EDGE)
        face(((0, 76, -27), throat[j], throat[i], throat[i]), GLASS)


def add_fairings(body, point, normal):
    """Add details in Blockbench coordinates, converted with the airframe's scale."""
    def loft(rings, material, front_uv=None):
        """Join closed profiles, including the two end caps, with outward-facing normals."""
        def center(points):
            return tuple(sum(axis) / len(points) for axis in zip(*points))

        def face(corners, interior, paint, cap_uv=None):
            corners = list(corners)
            direction = normal(*corners[:3])
            if direction is None:
                raise ValueError("Degenerate Hind fairing")
            outside = tuple(a - b for a, b in zip(center(corners), interior))
            if sum(a * b for a, b in zip(direction, outside)) < 0:
                corners.reverse()
                direction = normal(*corners[:3])
            axis = max(range(3), key=lambda i: abs(direction[i]))
            u_axis, v_axis = ((2, 1), (0, 2), (0, 1))[axis]
            for vertex in corners if len(corners) == 4 else [*corners, corners[-1]]:
                if cap_uv:
                    u, v = cap_uv(vertex)
                else:
                    u = (paint[0] + 0.12 * vertex[u_axis]) / 1024
                    v = (paint[1] + 0.12 * vertex[v_axis]) / 1024
                body.append((*point(vertex), u, v, *direction))

        for section, (first, second) in enumerate(zip(rings, rings[1:])):
            inside = center(first + second)
            for i in range(len(first)):
                j = (i + 1) % len(first)
                face([first[i], first[j], second[j], second[i]], inside, material(section, i))
        for k, j in ((0, 1), (len(rings) - 1, len(rings) - 2)):
            end, neighbor = rings[k], rings[j]
            inside = center(end + neighbor)
            for i in range(len(end)):
                face([center(end), end[i], end[(i + 1) % len(end)]], inside, material(k, i),
                     front_uv if k == 0 else None)

    add_wing_pods(loft)

    def wing_fixture(side, sections, outer):
        # Cross sections have a rounded leading edge and taper to a narrow trailing edge.
        chord = ((0, 0), (-.84, .10), (-1, .25), (-.64, .78), (-.22, 1),
                 (.22, 1), (.64, .78), (1, .25), (.84, .10))
        rings = [[(side * (x + width * dx), y, front + (back - front) * t)
                  for dx, t in chord] for x, y, front, back, width in sections]
        def finish(row, edge):
            if row >= len(sections) - 2:
                return EDGE
            return SKIN if outer else METAL
        loft(rings, finish)

    add_dorsal_intake(body, point, normal)

    def door(side, sections):
        # Cross section through one folded door: outside skin, bevel, rolled
        # lower lip, inner face. Each root is buried in the rim of its own bay.
        rings = []
        for z, top_x, top_y, lower_x, lower_y in sections:
            rings.append([(side*x, y, z) for x,y in (
                (top_x-.40,top_y), (top_x+.25,top_y+.16),
                (lower_x+.48,lower_y+.65), (lower_x+.22,lower_y),
                (lower_x-.38,lower_y+.06), (lower_x-.52,lower_y+.75))])
        loft(rings, lambda row, edge: (BELLY,BELLY,PRIMER,WELL,PRIMER,PRIMER)[edge])

    def bearing(side, x, y, z, radius, width):
        # Short transverse pins and their caps pick out the joints of the legs.
        profile = ((x-width*.5,radius*.82), (x-width*.32,radius),
                   (x+width*.32,radius), (x+width*.5,radius*.76))
        rings = [[(side*station, y+r*math.cos(i*math.tau/8), z+r*math.sin(i*math.tau/8))
                  for i in range(8)] for station,r in profile]
        loft(rings, lambda row, edge: WELL if row in (0,2) else PRIMER)

    for side in (-1, 1):
        # The wingtip continues below the navigation light. The two slimmer inboard
        # fairings leave a clean gap under the wing when seen from the nose.
        wing_fixture(side, ((62.2, 32.4, 22, 42.2, 1.28), (63.0, 29.6, 21, 41.8, 1.20),
                            (64.0, 23.3, 22.2, 39.8, .82), (64.2, 21.9, 23.8, 39.0, .58)), True)
        for x, top, front in ((37.5, 41.8, 7.6), (51.8, 36.7, 13.6)):
            wing_fixture(side, ((x, top, front, front + 20.0, 1.64),
                                (x + .25, top - 2.1, front + .8, front + 18.6, 1.26),
                                (x + .80, top - 6.7, front + 3.0, front + 15.5, .85),
                                (x + .80, top - 7.8, front + 3.4, front + 15.0, .78)), False)
        # Sweep the upper cheek beyond a returned lower lip. The recessed
        # shoulder exposes the door's top edge above the deployed main wheel.
        sections = ((7.0, 22.4, 21.9, .9, .9), (12.0, 23.3, 23.0, 2.8, 2.6),
                    (18.5, 24.1, 24.0, 4.5, 4.2), (28.0, 24.8, 24.2, 5.0, 4.8),
                    (36.5, 24.0, 24.5, 4.5, 4.1), (43.0, 22.8, 24.8, 3.0, 3.0),
                    (50.0, 20.1, 25.4, 1.1, 1.1))
        cheek = ((-1,.15),(-.72,.78),(-.19,1),(.42,.90),(.84,.57),(1,.19),
                 (.99,-.25),(.79,-.44),(.56,-.29),(.31,-.56),(-.37,-.94),(-.91,-.62))
        rings = [[(side*(x+rx*dx),y+ry*dy,z) for dx,dy in cheek]
                 for z,x,y,rx,ry in sections]
        loft(rings, lambda row, edge: WELL if edge in (7,8) else BELLY)

        door(side, ((13.6,24.3,22.2,24.8,21.2), (17.0,26.7,23.0,26.9,18.9),
                    (22.8,28.0,23.2,27.1,16.5), (35.0,27.8,23.6,27.0,17.2),
                    (40.0,26.2,23.9,26.4,19.6), (43.0,24.9,24.0,25.2,22.1)))
        for z in (18.7,36.2):
            bearing(side,27.5,23.1,z,.84,1.85)
        bearing(side,25.8,14.4,26.7,1.62,3.80)
        bearing(side,22.3,18.2,36.2,.93,2.4)

        door(side, ((-110.3,5.2,13.4,6.0,12.7),(-107.2,5.6,13.15,7.8,10.7),
                    (-101.5,5.7,13.05,8.4,9.8),(-98.5,5.8,12.95,8.45,9.7),
                    (-96.5,5.8,12.85,7.7,10.8),(-95.3,5.8,12.85,7.0,11.5)))
        door(side, ((-92.3,5.8,12.85,6.5,12.15),(-90.5,5.9,12.8,7.8,10.5),
                    (-84.8,6.0,12.55,7.5,10.45),(-80.5,6.1,12.6,6.5,11.95)))
        bearing(side,1.5,11.35,-94.3,1.25,1.55)

    def nose_profile(sections, palette, count):
        angles = [math.tau * i / count for i in range(count)]
        rings = [[(x + rx * math.cos(a), y + ry * math.sin(a), z) for a in angles]
                 for x, y, z, rx, ry in sections]
        loft(rings, lambda row, edge: palette[row])

    # The cheek blister has a dark glazed face. The narrow aerial sits
    # high on the opposite side of the nose, clear of the forward windscreen.
    nose_profile(((8.2, 18.7, -120.8, 2.1, 2.0), (8.2, 18.7, -123.8, 5.2, 4.9),
                  (8.2, 18.7, -128.7, 5.7, 5.4), (8.2, 18.7, -132.3, 4.3, 4.0),
                  (8.2, 18.7, -133.2, 3.1, 2.8), (8.2, 18.7, -133.27, 2.5, 2.2)),
                 (BELLY, BELLY, BELLY, METAL, GLASS, GLASS), 16)
    nose_profile(((-4.2, 33.3, -127.2, 1.1, 1), (-4.2, 34.5, -132.6, .8, .75),
                  (-4.2, 35.4, -136.2, .43, .42), (-4.2, 39.0, -152.0, .24, .23)),
                 (SKIN, METAL, METAL, METAL), 8)
