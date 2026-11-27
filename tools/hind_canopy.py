"""Shape the Hind's tandem cockpit and paired engine cowls in model coordinates."""

import math


# Each row traces one half of a transverse bulkhead from the crown through
# the edge of the windscreen, the shoulder and the side window sill. The
# gunner sits in a low, wide bow. The pilot looks over it through a narrower
# screen; the pilot's door extends forward at the sill and aft at the roof.
FRONT = (
    ((0,.348,-2.700), (.124,.342,-2.694), (.166,.324,-2.672), (.181,.298,-2.654)),
    ((0,.380,-2.626), (.145,.380,-2.626), (.213,.367,-2.526), (.241,.320,-2.485)),
    ((0,.617,-2.434), (.151,.617,-2.434), (.265,.548,-2.365), (.298,.345,-2.317)),
    ((0,.646,-2.252), (.146,.642,-2.249), (.2714,.558,-2.221), (.3064,.3678,-2.1822)),
    ((0,.629,-2.036), (.140,.622,-2.024), (.281,.573,-2.005), (.319,.402,-1.980)),
    ((0,.505,-1.823), (.153,.501,-1.823), (.257,.477,-1.827), (.276,.441,-1.836)),
)
REAR = (
    ((0,.554,-1.944), (.142,.550,-1.945), (.238,.503,-1.936), (.254,.451,-1.926)),
    ((0,.621,-1.869), (.140,.621,-1.869), (.253,.591,-1.763), (.290,.478,-1.723)),
    ((0,.913,-1.684), (.153,.913,-1.684), (.291,.789,-1.605), (.346,.517,-1.659)),
    ((0,.957,-1.482), (.154,.950,-1.479), (.2958,.8162,-1.4542), (.3528,.5506,-1.4602)),
    ((0,.934,-1.280), (.149,.923,-1.264), (.303,.857,-1.228), (.363,.601,-1.162)),
    ((0,.785,-1.051), (.174,.774,-1.059), (.300,.718,-1.083), (.333,.622,-1.097)),
)


def face_normal(points):
    a, b, c = points[:3]
    ux, uy, uz = (q-p for p, q in zip(a, b))
    vx, vy, vz = (q-p for p, q in zip(a, c))
    n = (uy*vz - uz*vy, uz*vx - ux*vz, ux*vy - uy*vx)
    length = math.hypot(*n)
    return tuple(v / length for v in n)


def add_face(part, points, uvs):
    n = face_normal(points)
    for p, uv in zip(points, uvs):
        part.append((*p, *uv, *n))


def cockpit(body, glass, sections, pilot):
    """Build the armor and the individual inset panes directly into the shell."""
    def xyz(point, side):
        return (side * point[0], *point[1:])

    def station_height(z, band):
        for front, rear in zip(sections, sections[1:]):
            a, b = front[band], rear[band]
            if z <= b[2]:
                t = max(0, (z - a[2]) / (b[2] - a[2]))
                return a[1] + t * (b[1] - a[1])
        return sections[-1][band][1]

    def glass_uv(x, y, z):
        nose, length, width = (-1.944, .90, .36) if pilot else (-2.700, .88, .32)
        crown, sill = station_height(z, 0), station_height(z, 3)
        drop = max(0, min(1, (crown - y) / max(.05, crown - sill)))
        beam = max(-1, min(1, x / width)) * (.45 + .55 * drop)
        return (.5 if pilot else 0) + .02 + .46*(z-nose)/length, .37 + .34*beam

    def patch(part, points, material, side=1):
        points = list(points)
        if side < 0:
            points.reverse()
        if len(points) == 3:
            points.append(points[-1])
        if material == "glass":
            uvs = [glass_uv(*p) for p in points]
        elif material == "skin":
            uvs = [(.12 + (z+2.71)*.20, .12 + x*.033 - y*.021) for x, y, z in points]
        elif material == "door rim":
            uvs = [(.185 + x*.02, .354 + y*.008) for x, y, _ in points]
        else:
            uvs = [(.166 + x*.022, .520 + y*.024) for x, y, _ in points]
        add_face(part, points, uvs)

    def pane(points, outline, side=1, raised_rim=False):
        # Match the eight corners of each clipped pane to the four corners of
        # its bay. The intervening faces are solid painted armor and a recessed
        # rubber channel. There is no underlying shell behind the glass.
        corners = (points[0], points[1], points[1], points[2],
                   points[2], points[3], points[3], points[0])
        center = tuple(sum(p[i] for p in outline)/len(outline) for i in (0, 1))
        # A pane is one flat sheet even when the surrounding skin changes
        # angle. The seal takes up the difference at its four corners.
        origin = tuple(sum(axis)/4 for axis in zip(*points))
        diagonal = tuple(a+d-b for a, b, d in zip(points[0], points[1], points[3]))
        normal = face_normal((points[0], points[2], diagonal))

        def project(uv, shrink=1, depth=0, planar=False):
            u, v = (c + (p-c)*shrink for p, c in zip(uv, center))
            weights = ((1-u)*(1-v), u*(1-v), u*v, (1-u)*v)
            p = tuple(sum(w*q[i] for w, q in zip(weights, points)) for i in range(3))
            inset = depth*side
            if planar:
                inset += sum((a-b)*n for a, b, n in zip(p, origin, normal))
            return tuple(a-inset*n for a, n in zip(p, normal))
        lip = [project(uv) for uv in outline]
        bevel = [project(uv, .977, -.004) for uv in outline] if raised_rim else lip
        seal = [project(uv, .947 if raised_rim else .966, .004, planar=True) for uv in outline]
        for j in range(8):
            k = (j+1) % 8
            if corners[j] == corners[k]:
                rim = (corners[j], lip[k], lip[j])
            else:
                rim = (corners[j], corners[k], lip[k], lip[j])
            patch(body, rim, "skin", side)
            if raised_rim:
                patch(body, (lip[j], lip[k], bevel[k], bevel[j]), "door rim", side)
            patch(body, (bevel[j], bevel[k], seal[k], seal[j]), "seal", side)
        for indices in ((0,1,2,3), (0,3,4,7), (4,5,6,7)):
            patch(glass, tuple(seal[i] for i in indices), "glass", side)

    # Coordinates around the perimeter, clockwise in bay coordinates. The
    # pilot's clipped lower forward and upper aft corners define its door.
    windshield = ((.12,.080),(.82,.080),(.91,.16),(.91,.84),
                  (.82,.92),(.12,.92),(.073,.86),(.073,.14))
    quarter = ((.19,.13),(.79,.13),(.88,.24),(.86,.78),
               (.76,.86),(.24,.83),(.13,.69),(.12,.24))
    skylight = ((.28,.24),(.67,.24),(.77,.34),(.77,.69),
                (.68,.78),(.32,.78),(.22,.66),(.20,.34))
    gunner_side = ((.15,.12),(.77,.12),(.87,.25),(.86,.69),
                   (.76,.80),(.24,.85),(.12,.73),(.105,.25))
    pilot_door = ((.16,.105),(.80,.105),(.90,.23),(.90,.76),
                  (.80,.85),(.23,.86),(.11,.72),(.10,.26))

    # The flat windscreen bridges the centreline between the two pillars.
    fore, brow = sections[1], sections[2]
    pane((xyz(fore[1],-1), xyz(brow[1],-1), xyz(brow[1],1), xyz(fore[1],1)), windshield)

    for side in (-1, 1):
        for row, (front, rear) in enumerate(zip(sections, sections[1:])):
            for band in range(3):
                if (row, band) in ((1, 0), (3, 2)):
                    continue
                points = [xyz(p, side) for p in (front[band], rear[band], rear[band+1], front[band+1])]
                if (row, band) == (1, 1):
                    pane(points, quarter, side)
                elif (row, band) == (2, 1):
                    pane(points, skylight, side)
                elif (row, band) == (2, 2):
                    # The door window spans the two roof stations. Its four
                    # corners share a single pane instead of a dummy mullion.
                    aft = sections[4]
                    door = [xyz(p, side) for p in (front[2], aft[2], aft[3], front[3])]
                    pane(door, pilot_door if pilot else gunner_side, side, raised_rim=pilot)
                else:
                    patch(body, points, "skin", side)
            a, b = xyz(front[-1], side), xyz(rear[-1], side)
            patch(body, (a, b, (.92*b[0], b[1]-.045, b[2]), (.92*a[0], a[1]-.045, a[2])),
                  "skin", side)
        for i in (0, -1):
            section = sections[i]
            center = (0, section[-1][1]-.018, section[-1][2])
            for edge, tip in zip(section, section[1:]):
                patch(body, (center, xyz(edge, side), xyz(tip, side)), "skin", side if i == 0 else -side)


def cowl_position(x, y, z, side):
    weight = max(0, min(1, (-.09 - z) / .95))
    weight = weight * weight * (3 - 2*weight)
    # Bring the two dust caps together above the rear glazing. The rear cowl
    # stations keep their original width where the exhausts meet the shoulders.
    return (x + weight * (-side*.042 + (x-side*.246)*.12),
            y + weight * (.222 + (y-.851)*.10),
            z - weight*.126)


def shape_cowl(vertices, side):
    mesh = []
    for i in range(0, len(vertices), 4):
        original = vertices[i:i+4]
        # The author assigned the separate intake rings and dust cap to solid
        # palette cells. The nacelle skin here uses the upper camouflage strip.
        if all(v[2] < -.961 and v[4] > .34 for v in original):
            continue
        if all(v[2] >= -.09 for v in original):
            mesh.extend(original)
            continue
        points = [cowl_position(*v[:3], side) for v in original]
        add_face(mesh, points, [v[3:5] for v in original])

    # A narrow return behind the lip separates it from the large dust cap.
    # Four broad changes in pitch carry the dome forward to its tip.
    skin, rim, throat, gasket, cap = (.12, .14), (.79, .66), (.52, .65), (.16, .55), (.31, .36)
    profile = (
        (-.947, .165, skin), (-1.021, .176, skin), (-1.053, .174, rim),
        (-1.073, .165, rim), (-1.075, .157, throat), (-1.055, .153, gasket),
        (-1.057, .141, gasket), (-1.080, .147, cap), (-1.111, .144, cap),
        (-1.148, .127, cap), (-1.179, .094, cap), (-1.198, .051, cap),
        (-1.207, .0, cap),
    )
    rings = []
    segments = 12
    for z, radius, _ in profile:
        rings.append([cowl_position(side*.246 + radius*math.cos(math.tau*k/segments),
                                    .851 + radius*math.sin(math.tau*k/segments), z, side)
                      for k in range(segments)])
    for j, (outer, inner) in enumerate(zip(rings, rings[1:])):
        u, v = profile[j][2]
        for k in range(segments):
            other = (k+1) % segments
            if j == len(rings)-2:
                points = (outer[k], inner[k], outer[other], outer[other])
            else:
                points = (outer[k], inner[k], inner[other], outer[other])
            add_face(mesh, points, [(u+x*.015, v+y*.007) for x, y, _ in points])
    return mesh


def cowl_saddle(body):
    # Fair the raised twin intakes into the cabin shoulders. The end sections
    # sit inside the existing rear canopy decking and upper fuselage.
    sections = []
    for z, width, sill, crown in (
            (-1.28, .280, .566, .848), (-1.14, .348, .573, .927),
            (-1.00, .394, .593, .942), (-.81, .416, .611, .932),
            (-.53, .423, .626, .896), (-.29, .401, .642, .839),
            (-.07, .361, .650, .805)):
        sections.append([(width*x, sill+(crown-sill)*y, z) for x, y in
                         ((-1, 0), (-.98, .42), (-.84, .83), (-.63, 1),
                          (.63, 1), (.84, .83), (.98, .42), (1, 0))])
    for front, rear in zip(sections, sections[1:]):
        for j in range(len(front)-1):
            points = (front[j], rear[j], rear[j+1], front[j+1])
            add_face(body, points, [(.18 + (z+1.3)*.2, .12 + x*.02) for x, _, z in points])


def refine_front(parts, groups, register=None):
    """Replace the authored cockpit groups while keeping the cabin glazing intact."""
    body, glass = parts[:2]
    cowls = [(groups[name]["body"], side) for name, side in (("左发动机短舱", -1), ("右发动机短舱", 1))]
    for span, side in sorted(cowls, key=lambda pair: pair[0].start, reverse=True):
        cowl = shape_cowl(body[span], side)
        body[span] = cowl
        if register:
            register(("Twin engines", "Port nacelle" if side < 0 else "Starboard nacelle"), cowl)
    old_canopies = (groups["02 | Forward canopy · 前座"], groups["03 | Pilot canopy · 后座"])
    for part, vertices in (("body", body), ("glass", glass)):
        spans = sorted((group[part] for group in old_canopies), key=lambda s: s.start, reverse=True)
        for span in spans:
            del vertices[span]
    for sections, pilot, name in ((FRONT, False, "Forward canopy"), (REAR, True, "Pilot canopy")):
        b, g = len(body), len(glass)
        cockpit(body, glass, sections, pilot)
        if register:
            register((name, "Canopy frame"), body[b:])
            register((name, "Canopy glazing"), glass[g:])
    start = len(body)
    cowl_saddle(body)
    if register:
        register(("Twin engines", "Engine saddle"), body[start:])
    return parts
