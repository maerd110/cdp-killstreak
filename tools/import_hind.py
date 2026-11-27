"""Export the supplied Mi-24 Blockbench mesh and its embedded textures."""

import argparse
import base64
import gzip
import io
import json
import math
import struct
from pathlib import Path

from PIL import Image

from hind_airframe import add_fairings, shape_hull, shape_tail_fixture
from hind_canopy import refine_front
from hind_cabin import cut_cabin_windows, add_cabin_windows
from hind_livery import apply_livery


# In-game scale and origin. Keep in sync with HindRig.java.
SCALE = 0.0185
ORIGIN = (0, 18, 18)
PARTS = ("body", "glass", "main_rotor", "tail_rotor")


def point(coordinates):
    return tuple((c - offset) * SCALE for c, offset in zip(coordinates, ORIGIN))


def normal(a, b, c):
    x, y, z = (v - u for u, v in zip(a, b))
    p, q, r = (v - u for u, v in zip(a, c))
    direction = (y * r - z * q, z * p - x * r, x * q - y * p)
    length = math.hypot(*direction)
    return tuple(v / length for v in direction) if length > 1e-10 else None


def export(source, assets, register=None):
    model = json.loads(source.read_text(encoding="utf-8-sig"))
    if any(g["name"] == "main_rotor" for g in model.get("groups", ())):
        from hind_blockbench import export_project
        return export_project(model, assets)
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    textures = model["textures"]
    meshes = {part: [] for part in PARTS}
    pivots = {part: (0, 0, 0) for part in PARTS}
    group_ranges = {}

    def visit(node, part, path=()):
        if isinstance(node, dict):
            group = groups[node["uuid"]]
            if not group.get("export", True):
                return
            if any(group["rotation"]):
                raise ValueError(f"Apply the group's rest rotation before exporting: {group['name']}")
            name = group["name"]
            if name.startswith("主旋翼"):
                part = "main_rotor"
            elif name == "Tail rotor":
                part = "tail_rotor"
            if name.startswith("主旋翼") or name == "Tail rotor":
                pivots[part] = point(group["origin"])
            starts = {key: len(vertices) for key, vertices in meshes.items()}
            for child in node["children"]:
                visit(child, part, (*path, name))
            group_ranges[name] = {key: slice(starts[key], len(vertices))
                                  for key, vertices in meshes.items() if starts[key] < len(vertices)}
            return

        element = elements[node]
        if not element.get("export", True):
            return
        if element["name"].startswith(("舷窗 ", "登舱门 · ")):
            return
        if element["type"] != "mesh" or any(element["rotation"]):
            raise ValueError(f"Expected an unrotated Blockbench mesh: {element['name']}")
        positions = {key: point(tuple(a + b for a, b in zip(vertex, element["origin"])))
                     for key, vertex in element["vertices"].items()}
        if element["name"].startswith("收放踏板"):
            positions = {key: (x, y, z - 28 * SCALE) for key, (x, y, z) in positions.items()}
        if element["name"].startswith(("下颌 · ", "着陆灯 · ")):
            # Drop the existing chamfered chin and its lenses together below the nose.
            chin_top = point((0, 28, 0))[1]
            positions = {key: (.89*x - 3.0*SCALE, chin_top + (y-chin_top)*1.28 - 2.1*SCALE, z)
                         for key, (x, y, z) in positions.items()}
        shape_tail_fixture(element["name"], positions, point)
        starts = {key: len(vertices) for key, vertices in meshes.items()} if register else {}
        body_start = len(meshes["body"])
        for face in element["faces"].values():
            texture = face["texture"]
            if texture not in (0, 2):
                raise ValueError(f"Unexpected texture on helicopter: {texture}")
            if texture == 2 and part != "body":
                raise ValueError("Unexpected glazing on a rotor")
            dest = meshes["glass" if texture == 2 else part]
            ids = face["vertices"]
            if len(ids) not in (3, 4):
                raise ValueError("Expected a triangle or a quad")
            direction = normal(*(positions[i] for i in ids[:3]))
            if direction is None:
                continue
            width, height = (textures[texture][dimension] for dimension in ("uv_width", "uv_height"))
            for vertex in (ids if len(ids) == 4 else [*ids, ids[-1]]):
                u, v = face["uv"][vertex]
                dest.append((*positions[vertex], u / width, v / height, *direction))
        if element["name"] == "铆接半硬壳机身":
            hull = shape_hull(meshes["body"][body_start:], normal)
            meshes["body"][body_start:] = cut_cabin_windows(hull, point)
        if register:
            for key, start in starts.items():
                if len(meshes[key]) > start:
                    register((*path[1:], element["name"]), meshes[key][start:])

    aircraft, = (node for node in model["outliner"]
                 if isinstance(node, dict) and "Mil Mi-24 Hind" in groups[node["uuid"]]["name"])
    visit(aircraft, "body")
    if any(not mesh for mesh in meshes.values()):
        raise ValueError("Expected an airframe, glazing and two separate rotors")

    texture_dir = assets / "textures" / "entity"
    mesh_dir = assets / "models" / "entity"
    texture_dir.mkdir(parents=True, exist_ok=True)
    mesh_dir.mkdir(parents=True, exist_ok=True)

    def embedded_texture(index):
        header, payload = textures[index]["source"].split(",", 1)
        if header != "data:image/png;base64":
            raise ValueError("Expected an embedded PNG")
        with Image.open(io.BytesIO(base64.b64decode(payload, validate=True))) as image:
            return image.convert("RGBA")

    parts = [meshes[name] for name in PARTS]
    refine_front(parts, group_ranges, register)
    starts = [len(part) for part in parts[:2]]
    add_cabin_windows(parts, point, normal)
    if register:
        for part, start, name in zip(parts, starts, ("Window frames and doors", "Cabin glazing")):
            for side, side_name in ((-1, "Port"), (1, "Starboard")):
                register(("Cabin sides", side_name, name), [v for v in part[start:] if side*v[0] > 0])
    add_fairings(parts[0], point, normal)
    camouflage, glazing = apply_livery(parts, embedded_texture(0), embedded_texture(2))
    camouflage.save(texture_dir / "hind_camouflage.png")
    glazing.save(texture_dir / "hind_glazing.png")
    write_mesh(mesh_dir, pivots, parts)


def write_mesh(mesh_dir, pivots, parts):
    data = bytearray(b"HIND\x01")
    for part, vertices in zip(PARTS, parts):
        if len(vertices) % 4 or not 4 <= len(vertices) <= 100_000:
            raise ValueError(f"Invalid Hind vertex count in {part}: {len(vertices)}")
        data.extend(struct.pack(">3fI", *pivots[part], len(vertices)))
        for vertex in vertices:
            data.extend(struct.pack(">8f", *vertex))
        print(f"{part}: {len(vertices) // 4} faces")
    (mesh_dir / "mi24_hind.mesh.gz").write_bytes(gzip.compress(data, mtime=0))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bbmodel", type=Path)
    parser.add_argument("--assets", type=Path, default=Path(__file__).resolve().parents[1]
                        / "src/main/resources/assets/cdp_killstreak")
    args = parser.parse_args()
    export(args.bbmodel, args.assets)
