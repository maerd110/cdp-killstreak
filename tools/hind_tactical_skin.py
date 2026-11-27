"""Continuous, dark splinter paint for the editable Hind's upper airframe UVs."""

from math import hypot

from PIL import Image, ImageChops, ImageDraw, ImageFilter


SIZE = (1024, 352)
GRAPHITE = (40, 45, 51)
CHARCOAL = (27, 31, 36)
GUNMETAL = (58, 66, 74)
IVORY = (218, 219, 208)
COOL_WHITE = (202, 211, 214)
SILVER = (158, 171, 178)


def stripe_outline(stations):
    """Outline a paint stroke with mitred corners and a width at each station."""
    left, right = [], []
    normals = []
    for (x, y, _), (nx, ny, _) in zip(stations, stations[1:]):
        length = hypot(nx-x, ny-y)
        normals.append((-(ny-y)/length, (nx-x)/length))
    for i, (x, y, width) in enumerate(stations):
        a = normals[max(0, i-1)]
        b = normals[min(i, len(normals)-1)]
        # The offset edges intersect at this multiple of the two unit normals.
        size = .5 * width / (1 + a[0]*b[0] + a[1]*b[1])
        dx, dy = (a[0]+b[0])*size, (a[1]+b[1])*size
        left.append((x+dx, y+dy))
        right.append((x-dx, y-dy))
    return left + right[::-1]


def paint_tactical_skin(original):
    """Return the RGB 1024×352 paint strip to paste at the original atlas origin."""
    if original.size not in ((1024, 1024), SIZE):
        raise ValueError("Expected the 1024px Hind atlas or its 352-row skin strip")
    paint = Image.new("RGB", SIZE, GRAPHITE)
    draw = ImageDraw.Draw(paint)
    # The painted UVs span more of the texture on the wings than on the two
    # flanks. Oversized angular fields keep their shapes at both scales.
    fields = (
        (CHARCOAL, ((0,0),(276,0),(258,129),(202,163),(180,206),(107,221),(59,277),(0,277))),
        (GUNMETAL, ((31,235),(141,215),(172,183),(209,175),(192,198),(157,236),(82,246))),
        ((47,53,61), ((156,352),(221,245),(266,241),(303,167),(339,160),(302,213),(279,270),(249,352))),
        (CHARCOAL, ((254,0),(474,0),(428,97),(378,125),(358,164),(314,181),(330,139),(304,126))),
        (GUNMETAL, ((353,77),(472,56),(513,72),(481,107),(441,113),(412,143),(369,142),(391,110))),
        (CHARCOAL, ((297,352),(329,256),(386,242),(419,205),(467,195),(442,236),(412,248),(378,352))),
        ((53,60,67), ((384,201),(426,166),(488,158),(518,128),(561,126),(534,160),(478,175),(449,192))),
        (CHARCOAL, ((509,0),(785,0),(744,83),(672,118),(659,153),(589,174),(570,169),(619,123))),
        (GUNMETAL, ((495,352),(525,263),(562,229),(550,204),(594,175),(633,169),(601,205),(613,224),(583,259),(560,352))),
        ((49,55,63), ((612,235),(651,197),(693,186),(719,153),(773,149),(749,184),(684,207),(666,230))),
        (CHARCOAL, ((629,352),(680,250),(758,226),(785,191),(820,182),(799,228),(766,247),(724,352))),
        (GUNMETAL, ((755,92),(814,57),(1024,37),(1024,81),(931,94),(913,117),(849,124),(865,101))),
        (CHARCOAL, ((798,0),(1024,0),(1024,47),(905,70),(846,127),(790,139),(817,91))),
        ((58,64,70), ((819,211),(849,180),(853,155),(875,140),(895,135),(876,157),(871,185),(844,212))),
        (CHARCOAL, ((876,352),(917,242),(949,230),(977,185),(1024,171),(1024,352))),
    )
    for colour, vertices in fields:
        draw.polygon(vertices, fill=colour)

    # Positions are measured on the continuous, projected skin of the native
    # project. Leave open ground behind the two cabin numbers and fin stars.
    stripes = (
        # Nose cheek and a short detached return ahead of the lower windshield.
        (IVORY, ((124,243,0),(151,236,5.5),(170,236,5.5),(196,217,6.4),(205,215,2.3))),
        (IVORY, ((209,213,2.9),(219,210,3.4),(232,193,0))),
        # Forward port flank. The line reaches the left bevel of the belly.
        (IVORY, ((296,267,2),(306.865,249.670,3.2),(317,233,5.1),(332,228,7.0),(335,208,5.2))),
        (IVORY, ((336,203,4.4),(340,194,3.0),(356,188,0))),
        (IVORY, ((331,228,2.8),(327,221,2.4),(326,212,0))),
        # Raised engine deck with one thin independent branch over the shoulder.
        (COOL_WHITE, ((370,111,0),(398,119,4.2),(414,141,7.4),(452,145,6.2),(472,162,0))),
        (COOL_WHITE, ((415,142,3.1),(427,129,2.8),(446,121,0))),
        # Across the wing root, bending down to meet the starboard belly stripe.
        (COOL_WHITE, ((471,175,0),(496,180,3.9),(506,180,4.0))),
        (COOL_WHITE, ((512,181,4.2),(524,182,6.0),(543,200,8.0),(555,202,6.0),
                      (561,221,4.3),(570,235,3.2),(572.788,244.356,3.2),(585,265,2.0))),
        # One long broken sweep follows the narrowing boom. Its two flanks
        # project to different stations; leave clearance for both red stars.
        (IVORY, ((662,234,0),(680,229,4.0),(692,229,4.8),(700,211,6.5),(704,209,4.2))),
        (IVORY, ((742,204,5.4),(750,201,6.0),(762,187,2.6))),
        (IVORY, ((769,184,2.5),(781,177,3.4),(799,175,0))),
        (COOL_WHITE, ((834,191,0),(850,181,3.5),(858,164,4.0),(874,154,0))),
        # A lower-contrast band runs under the door and rises in steps across
        # the aft cabin to the tape break just ahead of the wheel fairing.
        (SILVER, ((387,238,1.0),(404,243,3.5),(433,243,3.6))),
        (SILVER, ((441,244,3.8),(467,244,4.8),(486,231,5.6),(515,231,5.8),
                  (530,215,6.1),(551,215,5.4))),
        (SILVER, ((567,212,4.8),(608,212,5.5),(630,194,5.3),(651,194,4.5),(662,184,1.6))),
        # The tip skins overlap the body UVs in a narrow strip. The port elbow
        # runs diagonally across the chord; the starboard one follows the edge.
        (SILVER, ((422,190,1.7),(435,183,4.2),(450,182,4.4),(459,175,4.5),(468,175,2.5))),
        (SILVER, ((600,174,1.3),(617,177,3.7),(632,184,4.6),(651,184,4.2),(662,190,1.8))),
    )
    for colour, stations in stripes:
        draw.polygon(stripe_outline(stations), fill=colour)

    # Fine panel joints show through the paint. Keep their contrast low enough
    # that their rows of fasteners disappear before the main pattern does.
    details = ImageDraw.Draw(paint, "RGBA")
    for x, top, bottom, sweep in ((174,221,245,1), (257,202,245,3), (338,175,237,3),
                                  (401,181,238,0), (545,171,224,-2), (620,179,219,-3),
                                  (733,179,211,-4), (815,178,201,-3)):
        details.line(((x, bottom), (x+sweep, top)), fill=(14,20,25,105))
        for y in range(top+4, bottom-1, 7):
            u = round(x + sweep*(bottom-y)/(bottom-top)) + 2
            details.point((u, y), fill=(115,123,127,98))

    # Retain only the original one-pixel grain from the paint. The median
    # removes the old large olive fields and clipping limits edge carry-over.
    source = original.crop((0, 0, *SIZE)).convert("L")
    grain = ImageChops.subtract(source, source.filter(ImageFilter.MedianFilter(3)), offset=128)
    grain = grain.point(lambda n: max(126, min(130, n)))
    return ImageChops.add(paint, grain.convert("RGB"), offset=-128)
