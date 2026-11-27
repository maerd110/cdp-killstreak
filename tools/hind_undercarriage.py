"""Reshape the deployed wheels and their wells in the editable Hind project."""

from collections import defaultdict
from math import copysign


def world_vertices(mesh):
    return {key: tuple(a+b for a, b in zip(v, mesh["origin"]))
            for key, v in mesh["vertices"].items()}


def write_vertices(mesh, points):
    axes = zip(*points.values())
    origin = [round((min(axis)+max(axis))/2, 7) for axis in axes]
    mesh["origin"] = origin
    mesh["vertices"] = {key: [round(a-b, 7) for a, b in zip(p, origin)]
                        for key, p in points.items()}


def clamp(value):
    return max(0, min(1, value))


def align_door_faces(mesh):
    # On the original folded doors a few narrow return faces point into the
    # shell. Use their shared edges to align them with the neighboring skin.
    faces = mesh["faces"]
    edges, neighbors = defaultdict(list), defaultdict(list)
    for key, face in faces.items():
        corners = face["vertices"]
        for a, b in zip(corners, corners[1:]+corners[:1]):
            edges[tuple(sorted((a,b)))].append((key, a))
    for (first, a), (second, b) in edges.values():
        neighbors[first].append((second, a == b))
        neighbors[second].append((first, a == b))
    left = set(faces)
    while left:
        seed = left.pop()
        stack, flip = [seed], {seed: False}
        while stack:
            face = stack.pop()
            for neighbor, reversed_edge in neighbors[face]:
                if neighbor in left:
                    left.remove(neighbor)
                    flip[neighbor] = flip[face] ^ reversed_edge
                    stack.append(neighbor)
        reverse_shell = 2*sum(flip.values()) > len(flip)
        for key, backwards in flip.items():
            if backwards != reverse_shell:
                faces[key]["vertices"].reverse()


def recess_cheek(mesh, points):
    """Open the lower sponson skin and turn its border into the wheel well."""
    if "well0" in points:
        return
    # The lower cheek has three folds running through these native sections.
    # Pick them by position so Blockbench can reorder vertices and faces.
    profiles = {12: (23.3, 23.0, 2.8, 2.6), 18.5: (24.1, 24.0, 4.5, 4.2),
                28: (24.8, 24.2, 5.0, 4.8), 36.5: (24.0, 24.5, 4.5, 4.1),
                43: (22.8, 24.8, 3.0, 3.0)}
    bottom = set()
    for key, (x, y, z) in points.items():
        profile = profiles.get(round(z, 4))
        if profile is None:
            continue
        cx, cy, rx, ry = profile
        for sx, sy in ((.56,-.29), (.31,-.56), (-.37,-.94)):
            if abs(abs(x)-cx-rx*sx) < .002 and abs(y-cy-ry*sy) < .002:
                bottom.add(key)
                break
    panels = [f for f in mesh["faces"].values() if set(f["vertices"]) <= bottom]
    if len(panels) != 8:
        raise ValueError(f"Expected eight wheel-well floor panels in {mesh['name']}")

    # Raise the connected floor together. Only boundary edges need new walls.
    inset, border = {}, {}
    for face in panels:
        outer = face["vertices"]
        for a, b in zip(outer, outer[1:] + outer[:1]):
            if a not in inset:
                key = f"well{len(inset):x}"
                x, y, z = points[a]
                inset[a] = key
                points[key] = (x-copysign(.65,x), y+2.45, z)
            edge = tuple(sorted((a, b)))
            if edge in border:
                del border[edge]
            else:
                border[edge] = (a, b)
        face["vertices"] = [inset[k] for k in outer]
        face["uv"] = {k: [951+.08*points[k][0], 407+.08*points[k][2]] for k in face["vertices"]}
    for i, (a, b) in enumerate(border.values()):
        corners = [a, b, inset[b], inset[a]]
        mesh["faces"][f"wellwall{i:x}"] = {
            "vertices": corners, "texture": 0,
            "uv": {k: [60+.14*points[k][2], 520+.14*points[k][1]] for k in corners}}


def reshape_undercarriage(project):
    meshes = {e["name"]: e for e in project["elements"]}
    main = world_vertices(meshes["主轮 · 轮胎"]).values()
    nose = world_vertices(meshes["前轮 · 轮胎"]).values()

    def midpoint(values):
        return (min(values)+max(values))/2

    # Keep both wheel radii and the four contact patches at their original y.
    main_dx = 33.8 - midpoint([abs(p[0]) for p in main])
    main_dz = 29.8 - midpoint([p[2] for p in main])
    nose_dz = -97.8 - midpoint([p[2] for p in nose])

    def main_leg(x, y, z, rigid=False):
        reach = 1 if rigid else clamp((20.25-y)/9.35)
        return x + copysign(1, x)*main_dx*reach, y, z + main_dz*reach

    def nose_leg(x, y, z, rigid=False):
        reach = 1 if rigid else clamp((18.0-y)/9.0)
        return x, y, z + nose_dz*reach

    main_wheels = ("轮轴", "主轮 · 轮胎", "主轮 · 轮毂")
    nose_wheels = ("前轮 · 轮胎", "前轮 · 轮毂")
    main_legs = ("主承力支柱", "减震活塞", "斜撑杆", "前拉杆")
    nose_legs = ("前轮支柱", "镀铬支柱", "前叉", "前轮后撑")
    moved_main = max(abs(main_dx),abs(main_dz)) > .001
    moved_nose = abs(nose_dz) > .001
    wheel_bays = ("Port wheel bay", "Starboard wheel bay")
    if not (moved_main or moved_nose) and all("well0" in meshes[n]["vertices"] for n in wheel_bays):
        return project
    for name in (*main_wheels, *nose_wheels, *main_legs, *nose_legs, "轮毂螺栓"):
        mesh = meshes[name]
        points = world_vertices(mesh)
        for k, (x, y, z) in points.items():
            if name in main_wheels or name in main_legs or (name == "轮毂螺栓" and z > 0):
                if moved_main:
                    points[k] = main_leg(x, y, z, name not in main_legs)
            elif moved_nose and (name != "前轮后撑" or z < -85):
                points[k] = nose_leg(x, y, z, name not in nose_legs)
        write_vertices(mesh, points)

    for name in wheel_bays:
        mesh = meshes[name]
        points = world_vertices(mesh)
        if moved_main:
            # The centre of the deployed door arches over the tyre. Its hinges
            # and its pointed fore and aft ends remain seated against the cheek.
            door_arch = {17: .30, 22.8: 1, 35: 1, 40: .25}
            for k, (x, y, z) in points.items():
                arch = door_arch.get(round(z, 4), 0)*clamp((22.2-y)/4.8)
                if arch:
                    points[k] = x-copysign(.60*arch,x), y+2.45*arch, z
                elif y < 16.1 or (abs(z-36.2) < 1 and 17 < y < 19.2):
                    # Transverse pins stay on their respective moving legs.
                    points[k] = main_leg(x, y, z)
        recess_cheek(mesh, points)
        align_door_faces(mesh)
        write_vertices(mesh, points)

    if moved_nose:
        mesh = meshes["Nose gear doors"]
        points = world_vertices(mesh)
        for k, (x, y, z) in points.items():
            if abs(x) < 3:
                points[k] = nose_leg(x, y, z)
            else:
                # Splay the free edges of the split doors away from the fork.
                opening = clamp((13.1-y)/3.35)
                points[k] = x+copysign(1.65*opening,x), y-.65*opening, z
        align_door_faces(mesh)
        write_vertices(mesh, points)
    return project
