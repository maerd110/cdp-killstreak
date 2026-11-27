"""Create a native editable Hind project from the original airframe; import_hind.py exports it."""

import argparse
import base64
from collections import defaultdict
import gzip
import json
import math
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
from uuid import NAMESPACE_URL, uuid5

from PIL import Image

from import_hind import ORIGIN, PARTS, SCALE, export, normal, point, write_mesh


TEXTURES = ("hind_camouflage.png", "hind_glazing.png")


def source_position(p):
    return [round(x / SCALE + origin, 7) for x, origin in zip(p, ORIGIN)]


def face_key(vertices):
    return struct.pack(">12f", *(x for v in vertices for x in v[:3]))


def read_mesh(path):
    data = gzip.decompress(path.read_bytes())
    if data[:5] != b"HIND\x01":
        raise ValueError("Invalid Hind mesh")
    cursor, parts, pivots = 5, {}, {}
    for name in PARTS:
        *pivot, count = struct.unpack_from(">3fI", data, cursor)
        cursor += 16
        pivots[name] = source_position(pivot)
        parts[name] = list(struct.iter_unpack(">8f", data[cursor:cursor + 32 * count]))
        cursor += 32 * count
    if cursor != len(data):
        raise ValueError("Unexpected trailing geometry")
    return parts, pivots


def fixture_islands(faces):
    """The lofts added after import each have a connected shell and a distinct physical location."""
    neighbors = defaultdict(list)
    for i, face in enumerate(faces):
        for v in face:
            neighbors[v[:3]].append(i)
    unused = set(range(len(faces)))
    while unused:
        first = min(unused)
        unused.remove(first)
        stack, indices = [first], []
        while stack:
            i = stack.pop()
            indices.append(i)
            for v in faces[i]:
                for j in neighbors[v[:3]]:
                    if j in unused:
                        unused.remove(j)
                        stack.append(j)
        island = [faces[i] for i in sorted(indices)]
        bounds = [(min(a), max(a)) for a in zip(*(v[:3] for face in island for v in face))]
        x, y, z = ((a+b)/2 for a, b in bounds)
        side = "Port" if x < 0 else "Starboard"
        if y > .89:
            path = ("Twin engines", "Dorsal intake")
        elif abs(x) > .60:
            path = ("Anhedral stub wings", side + " wing", "Pods and pylons")
        elif z < -2.52:
            path = ("Nose fittings", "Nose blister" if x > 0 else "Aerial")
        elif z < -1.7:
            path = ("Undercarriage", "Nose gear doors")
        else:
            path = ("Undercarriage", side + " wheel bay")
        yield path, island


def add_native_mesh(model, path, faces, texture, size, ensure_group):
    positions, keys, polygons = {}, {}, {}
    for face in faces:
        corners = face[:3] if face[2][:3] == face[3][:3] else face
        ids, uv = [], {}
        for v in corners:
            p = v[:3]
            if p not in keys:
                key = f"v{len(keys):x}"
                keys[p] = key
                positions[key] = source_position(p)
            key = keys[p]
            ids.append(key)
            uv[key] = [round(v[3]*size[0], 8), round(v[4]*size[1], 8)]
        if len(set(ids)) != len(ids):
            raise ValueError(f"Coincident corners in {'/'.join(path)}")
        polygons[f"f{len(polygons):x}"] = {"vertices": ids, "uv": uv, "texture": texture}
    bounds = list(zip(*positions.values()))
    origin = [round((max(axis) + min(axis)) / 2, 7) for axis in bounds]
    for key, p in positions.items():
        positions[key] = [round(v-o, 7) for v, o in zip(p, origin)]
    uuid = str(uuid5(NAMESPACE_URL, "cdp/hind/mesh/" + "/".join(path)))
    model["elements"].append({"name": path[-1], "uuid": uuid, "type": "mesh", "origin": origin,
                              "rotation": [0, 0, 0], "shading": "flat", "vertices": positions,
                              "faces": polygons, "color": len(model["groups"]) % 8})
    ensure_group(path[:-1])["children"].append(uuid)


def make_project(original, output):
    model = json.loads(original.read_text(encoding="utf-8-sig"))
    catalog = {}

    def register(path, vertices):
        # The coordinates identify the finished face even after its paint UVs are baked.
        aliases = {"发动机舱 | Twin nacelles": "Twin engines", "起落架 | Undercarriage": "Undercarriage"}
        path = (aliases.get(path[0], path[0]), *path[1:])
        for offset in range(0, len(vertices), 4):
            catalog[face_key(vertices[offset:offset+4])] = path

    with TemporaryDirectory() as directory:
        assets = Path(directory)
        export(original, assets, register)
        parts, pivots = read_mesh(assets / "models/entity/mi24_hind.mesh.gz")
        pivots["Forward canopy"] = source_position((0, .36, -2.25))
        pivots["Pilot canopy"] = source_position((0, .53, -1.46))
        textures = []
        for n, filename in enumerate(TEXTURES):
            old = model["textures"][0 if n == 0 else 2].copy()
            png = assets / "textures/entity" / filename
            with Image.open(png) as image:
                w, h = image.size
            old.update(name=filename, id=str(n), width=w, height=h, uv_width=w, uv_height=h,
                       internal=True, source="data:image/png;base64," + base64.b64encode(png.read_bytes()).decode())
            for key in ("path", "relative_path"):
                old.pop(key, None)
            textures.append(old)
    root_group = model["groups"][0]
    model.update(name="Mi-24 Hind", model_identifier="mi24_hind", textures=textures,
                 elements=[], groups=[], outliner=[])
    root = {"children": model["outliner"]}
    nodes = {(): root}

    def ensure_group(path):
        if path not in nodes:
            parent = ensure_group(path[:-1])
            name = path[-1]
            uuid = str(uuid5(NAMESPACE_URL, "cdp/hind/group/" + "/".join(path)))
            group = dict(root_group, name=name, uuid=uuid, children=[], origin=pivots.get(name, [0, 0, 0]))
            model["groups"].append(group)
            nodes[path] = {"uuid": uuid, "isOpen": False, "children": []}
            parent["children"].append(nodes[path])
        return nodes[path]

    meshes = defaultdict(list)
    for part, vertices in parts.items():
        missing = []
        for i in range(0, len(vertices), 4):
            face = vertices[i:i+4]
            path = catalog.get(face_key(face))
            if path is None:
                missing.append(face)
                continue
            if part in PARTS[2:]:
                path = (part, path[-1])
            meshes[(path, int(part == "glass"))].append(face)
        for path, island in fixture_islands(missing):
            meshes[(path, 0)].extend(island)
    for (path, texture), faces in meshes.items():
        info = textures[texture]
        add_native_mesh(model, path, faces, texture, (info["uv_width"], info["uv_height"]), ensure_group)
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("w", encoding="utf-8") as stream:
        json.dump(model, stream, ensure_ascii=False, separators=(",", ":"))
    print(f"Editable project: {len(model['groups'])} groups, {len(model['elements'])} meshes, {output}")


def rotate(p, node):
    rotation = node.get("rotation", (0, 0, 0))
    if not any(rotation):
        return p
    center = node.get("origin", (0, 0, 0))
    x, y, z = (v-c for v, c in zip(p, center))
    for axis, degrees in enumerate(rotation):
        a = math.radians(degrees)
        c, s = math.cos(a), math.sin(a)
        if axis == 0:
            y, z = y*c - z*s, y*s + z*c
        elif axis == 1:
            x, z = x*c + z*s, z*c - x*s
        else:
            x, y = x*c - y*s, x*s + y*c
    return tuple(v+c for v, c in zip((x, y, z), center))


def export_project(model, assets):
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    textures = model["textures"]
    by_filename = {t["name"]: t for t in textures}
    pivots, parts = {p: (0, 0, 0) for p in PARTS}, {p: [] for p in PARTS}

    def transformed(p, chain):
        for node in reversed(chain):
            p = rotate(p, node)
        return point(p)

    def visit(node, part, chain):
        if isinstance(node, dict):
            group = groups[node["uuid"]]
            if not group.get("export", True):
                return
            name = group["name"]
            if name in PARTS[2:]:
                part = name
                pivots[part] = transformed(group["origin"], chain)
            for child in node["children"]:
                visit(child, part, (*chain, group))
            return
        element = elements[node]
        if not element.get("export", True):
            return
        if element.get("type") != "mesh":
            raise ValueError(f"Convert {element['name']} to a mesh in Blockbench before export")
        origin = element["origin"]
        vertices = {key: transformed(tuple(a+b for a, b in zip(v, origin)), (*chain, element))
                    for key, v in element["vertices"].items()}
        for face in element["faces"].values():
            ids = face["vertices"]
            if len(ids) not in (3, 4):
                raise ValueError(f"Triangulate n-gons in {element['name']} before export")
            if face.get("texture") is None:
                continue
            texture = textures[int(face["texture"])]
            name = texture["name"]
            if name not in TEXTURES or name == TEXTURES[1] and part != "body":
                raise ValueError(f"Unsupported texture {name} on {element['name']}")
            direction = normal(*(vertices[i] for i in ids[:3]))
            if direction is None:
                raise ValueError(f"Degenerate face in {element['name']}")
            target = parts["glass" if name == TEXTURES[1] else part]
            for key in ids if len(ids) == 4 else [*ids, ids[-1]]:
                u, v = face["uv"][key]
                target.append((*vertices[key], u/texture["uv_width"], v/texture["uv_height"], *direction))

    for node in model["outliner"]:
        visit(node, "body", ())
    mesh_dir = assets / "models/entity"
    texture_dir = assets / "textures/entity"
    encoded = {}
    for filename in TEXTURES:
        header, data = by_filename[filename]["source"].split(",", 1)
        if header != "data:image/png;base64":
            raise ValueError(f"Embed {filename} as PNG in the project")
        encoded[filename] = base64.b64decode(data, validate=True)
    mesh_dir.mkdir(parents=True, exist_ok=True)
    texture_dir.mkdir(parents=True, exist_ok=True)
    write_mesh(mesh_dir, pivots, [parts[name] for name in PARTS])
    for filename, data in encoded.items():
        (texture_dir / filename).write_bytes(data)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    make_project(args.original, args.output)
