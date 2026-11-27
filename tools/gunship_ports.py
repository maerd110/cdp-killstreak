"""Exterior fabric boots, clamping strips and fasteners for the three gun ports."""

import math
import struct


# Port-side skin stations measured on the imported airframe. Each section follows
# the four original chines from belly to upper side, in (height, port X) order.
_SKIN = (
    (.658, ((-.4801, -.4528), (-.2959, -.5315), (.0204, -.5390), (.2238, -.5352))),
    (1.638, ((-.4783, -.4518), (-.2946, -.5303), (.0209, -.5379), (.2238, -.5341))),
    (2.170, ((-.4649, -.4445), (-.2846, -.5218), (.0251, -.5292), (.2241, -.5255))),
    (2.604, ((-.4329, -.4292), (-.2599, -.5038), (.0372, -.5110), (.2282, -.5074))),
    (3.024, ((-.2772, -.3763), (-.1341, -.4417), (.1117, -.4480), (.2697, -.4449))),
)


def _lerp(a, b, t):
    return a + (b - a) * t


def _skin_x(y, z):
    section = _SKIN[0][1]
    if z > _SKIN[0][0]:
        for (z0, s0), (z1, s1) in zip(_SKIN, _SKIN[1:]):
            if z <= z1:
                t = (z - z0) / (z1 - z0)
                section = [(_lerp(h, j, t), _lerp(x, w, t)) for (h, x), (j, w) in zip(s0, s1)]
                break
        else:
            section = _SKIN[-1][1]
    for (h0, x0), (h1, x1) in zip(section, section[1:]):
        if y <= h1:
            return _lerp(x0, x1, (y - h0) / (h1 - h0))
    return section[-1][1]


def _sub(a, b):
    return tuple(x-y for x, y in zip(a, b))


def _cross(a, b):
    return (a[1]*b[2] - a[2]*b[1], a[2]*b[0] - a[0]*b[2], a[0]*b[1] - a[1]*b[0])


def _unit(v):
    length = math.hypot(*v)
    return tuple(n / length for n in v)


def _band(output, rings, y_range, v_positions=None):
    """Connect closed rings with welded shading, including across the UV seam."""
    sides = len(rings[0])
    vertices = []
    for j, row in enumerate(rings):
        before, after = rings[max(0, j-1)], rings[min(len(rings)-1, j+1)]
        t = j / (len(rings)-1) if v_positions is None else v_positions[j]
        v = _lerp(*y_range, t) / 256
        strip = []
        for i in range(sides+1):
            k = i % sides
            normal = _unit(_cross(_sub(row[(k+1) % sides], row[k-1]), _sub(after[k], before[k])))
            strip.append(struct.pack(">8f", *row[k], (2 + 123*i/sides)/128, v, *normal))
        vertices.append(strip)
    for r0, r1 in zip(vertices, vertices[1:]):
        for i in range(sides):
            output.extend(r0[i] + r0[i+1] + r1[i+1] + r1[i])


def _rivet(output, y, z, radius):
    # A short bevel and a shallow domed head stay readable at grazing angles.
    angles = [i * math.tau / 8 for i in range(8)]
    def ring(r, lift):
        points = []
        for a in angles:
            yy, zz = y + r*math.sin(a), z + r*math.cos(a)
            points.append((_skin_x(yy, zz) - lift, yy, zz))
        return points
    base = ring(radius, .0085)
    bevel = ring(radius*.86, .011)
    crown = ring(radius*.48, .0125)
    _band(output, [base, bevel, crown], (35, 61))
    centre = (_skin_x(y, z)-.013, y, z)
    for i, p in enumerate(crown):
        q = crown[(i+1) % len(crown)]
        normal = _unit(_cross(_sub(q,p), _sub(centre,p)))
        for pos, u, v in ((p, 29, 74), (q, 44, 74), (centre, 36, 84), (centre, 36, 84)):
            output.extend(struct.pack(">8f", *pos, u/128, v/256, *normal))


def _folds(index, angle, t):
    phase = (1.28, 3.54, .42)[index]
    twist = (1-t)*(1.25*math.sin(2*angle+phase) + .68*math.cos(3*angle-phase))
    wave = (9+index)*angle + phase + .68*math.sin(3*angle+phase) + twist
    ridge = (.5 + .5*math.cos(wave))**2.7
    crease = (.5 - .5*math.cos(wave))**2.2
    secondary = (.5 + .5*math.cos(2*wave+2*t+.55))**3
    strength = .86 + .31*math.sin(4*angle+phase)
    return ridge, crease, secondary, strength


def fabric_tone(index, angle, t):
    """Subtle shadow in each gathered valley and wear along its raised edge."""
    ridge, crease, secondary, strength = _folds(index, angle, t)
    fade = max(0.0, math.sin(math.pi*t))**.80
    return fade * ((9.4*ridge - 6.9*crease - .9)*strength + 1.7*secondary*(1-t))


def port_vertices(index, root, tip):
    # Horizontal/vertical outer radii, neck station, open and closed cuff radii.
    rz, ry, reach, outer, inner = (
        (.180, .158, .064, .062, .045),
        (.207, .180, .072, .070, .047),
        (.243, .201, .104, .098, .075),
    )[index]
    axis = _unit(_sub(tip, root))
    centre = tuple(r + reach*d for r,d in zip(root, axis))
    phase = (1.28, 3.54, .42)[index]
    sides = 64
    angles = [i * math.tau / sides for i in range(sides)]
    output = bytearray()

    def outline(a, radius):
        s, c = math.sin(a), math.cos(a)
        shape = 1 - .038*math.cos(4*a) + .018*math.cos(3*a+phase)
        y = root[1] - .005 + ry*s*radius*shape
        z = root[2] + rz*(c+.035*s)*radius*shape
        return y, z

    def flange(radius, lift):
        points = []
        for a in angles:
            y, z = outline(a, radius)
            points.append((_skin_x(y, z)-lift, y, z))
        return points

    # Embed the lip in the fuselage, then turn its bevel over the pinned fabric.
    _band(output, [flange(1, -.002), flange(1, .003), flange(.984, .008)], (2, 30))
    _band(output, [flange(.984, .008), flange(.917, .008), flange(.905, .006)], (34, 62))

    def cloth(t):
        points = []
        envelope = math.sin(math.pi*t)
        for a in angles:
            s, c = math.sin(a), math.cos(a)
            y0,z0 = outline(a, .905)
            # Ridges branch and turn between the outer seam and the circular cuff.
            ridge, _, secondary, strength = _folds(index, a, t)
            gathers = ((.032+.006*index)*strength*(ridge-.26)
                       + .008*secondary*(1-t))*envelope
            lower = max(0, -s)
            y = _lerp(y0, centre[1]+outer*s, t) - .012*lower*envelope
            z = _lerp(z0, centre[2]+outer*c, t) + .004*envelope*math.sin(2*a+phase)
            x = _lerp(_skin_x(y, z)-.006, centre[0], t) - (.012+.012*lower)*envelope - gathers
            if index == 0:
                # Pull the upper cloth taut where the flyby camera grazes the front port.
                x += .028 * max(0, s)**2 * envelope
            points.append((x,y,z))
        return points

    stations = (0,.11,.23,.39,.56,.74,.89,1)
    fabric_y = 129 + 21*index
    _band(output, [cloth(t) for t in stations], (fabric_y, fabric_y+18), stations)

    def cuff(radius, outward):
        return [(centre[0]-outward, centre[1]+radius*math.sin(a), centre[2]+radius*math.cos(a))
                for a in angles]

    _band(output, [cuff(outer,0), cuff(outer*.985,.004), cuff(inner,.004)], (fabric_y,fabric_y+1))
    _band(output, [cuff(inner,.004), cuff(inner,-.012)], (98,126))
    count = (13,15,17)[index]
    for i in range(count):
        y,z = outline((i+.28)*math.tau/count, .951)
        _rivet(output, y, z, ry*.023)
    return output
