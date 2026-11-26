"""Export the supplied Mi-24 Blockbench mesh and its embedded textures."""

import argparse
import base64
import gzip
import json
import math
import struct
from pathlib import Path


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


def export(source, assets):
    model = json.loads(source.read_text(encoding="utf-8-sig"))
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    textures = model["textures"]
    meshes = {part: [] for part in PARTS}
    pivots = {part: (0, 0, 0) for part in PARTS}

    def visit(node, part):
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
            for child in node["children"]:
                visit(child, part)
            return

        element = elements[node]
        if not element.get("export", True):
            return
        if element["type"] != "mesh" or any(element["rotation"]):
            raise ValueError(f"Expected an unrotated Blockbench mesh: {element['name']}")
        positions = {key: point(tuple(a + b for a, b in zip(vertex, element["origin"])))
                     for key, vertex in element["vertices"].items()}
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

    aircraft, = (node for node in model["outliner"]
                 if isinstance(node, dict) and "Mil Mi-24 Hind" in groups[node["uuid"]]["name"])
    visit(aircraft, "body")
    if any(not mesh for mesh in meshes.values()):
        raise ValueError("Expected an airframe, glazing and two separate rotors")

    texture_dir = assets / "textures" / "entity"
    mesh_dir = assets / "models" / "entity"
    texture_dir.mkdir(parents=True, exist_ok=True)
    mesh_dir.mkdir(parents=True, exist_ok=True)
    for index, name in ((0, "hind_camouflage.png"), (2, "hind_glazing.png")):
        header, payload = textures[index]["source"].split(",", 1)
        if header != "data:image/png;base64":
            raise ValueError("Expected an embedded PNG")
        (texture_dir / name).write_bytes(base64.b64decode(payload, validate=True))
    data = bytearray(b"HIND\x01")
    for part in PARTS:
        data.extend(struct.pack(">3fI", *pivots[part], len(meshes[part])))
        for vertex in meshes[part]:
            data.extend(struct.pack(">8f", *vertex))
        print(f"{part}: {len(meshes[part]) // 4} faces")
    (mesh_dir / "mi24_hind.mesh.gz").write_bytes(gzip.compress(data, mtime=0))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bbmodel", type=Path)
    parser.add_argument("--assets", type=Path, default=Path(__file__).resolve().parents[1]
                        / "src/main/resources/assets/cdp_killstreak")
    args = parser.parse_args()
    export(args.bbmodel, args.assets)
