"""Convert the supplied Blockbench crate and Mi-24 into in-game meshes."""

import argparse
import base64
import gzip
import json
import math
import shutil
import struct
from pathlib import Path
from tempfile import TemporaryDirectory

from import_hind import export as export_hind, normal
from render_crate_icon import render as render_icon


SCALE = 1 / 16
CUBE_FACES = {
    "north": (1, 0, 3, 2),
    "south": (4, 5, 6, 7),
    "east": (5, 1, 2, 6),
    "west": (0, 4, 7, 3),
    "up": (6, 2, 3, 7),
    "down": (5, 4, 0, 1),
}


def rotate(point, origin, angles):
    x, y, z = (value - pivot for value, pivot in zip(point, origin))
    for index in (2, 1, 0):
        c, s = math.cos(math.radians(angles[index])), math.sin(math.radians(angles[index]))
        if index == 0:
            y, z = y * c - z * s, y * s + z * c
        elif index == 1:
            x, z = x * c + z * s, z * c - x * s
        else:
            x, y = x * c - y * s, x * s + y * c
    return tuple(value + pivot for value, pivot in zip((x, y, z), origin))


def cube_faces(element):
    x0, y0, z0 = element["from"]
    x1, y1, z1 = element["to"]
    vertices = ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),
                (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1))
    for face, data in element["faces"].items():
        if data.get("texture") is None or data["texture"] is False:
            continue
        u0, v0, u1, v1 = data["uv"]
        uv = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
        turns = data.get("rotation", 0) // 90
        yield data["texture"], [vertices[i] for i in CUBE_FACES[face]], uv[turns:] + uv[:turns]


def mesh_faces(element):
    for data in element["faces"].values():
        if data.get("texture") is None or data["texture"] is False:
            continue
        ids = data["vertices"]
        points = [tuple(a + b for a, b in zip(element["vertices"][i], element["origin"])) for i in ids]
        yield data["texture"], points, [data["uv"][i] for i in ids]


def export_crate(source, assets):
    model = json.loads(source.read_text(encoding="utf-8-sig"))
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    texture, = model["textures"]
    parts = {"body": [], "lid": [], "straps": []}
    lid_pivot = None

    def visit(node, part="body", parents=()):
        nonlocal lid_pivot
        if isinstance(node, dict):
            group = groups[node["uuid"]]
            if not group.get("export", True):
                return
            if group["name"] == "lid":
                part = "lid"
                lid_pivot = tuple(value * SCALE for value in group["origin"])
            elif group["name"] == "tie_downs":
                part = "straps"
            for child in node["children"]:
                visit(child, part, (*parents, group))
            return
        element = elements[node]
        if not element.get("export", True):
            return
        faces = cube_faces(element) if element["type"] == "cube" else mesh_faces(element)
        for index, positions, uv in faces:
            if index != 0 or len(positions) not in (3, 4):
                raise ValueError("Expected triangles or quads on the crate atlas")
            for transform in (element, *reversed(parents)):
                if any(transform.get("rotation", ())):
                    positions = [rotate(p, transform["origin"], transform["rotation"]) for p in positions]
            positions = [tuple(value * SCALE for value in p) for p in positions]
            direction = normal(*positions[:3])
            if direction is None:
                continue
            vertices = [(*p, u / texture["uv_width"], v / texture["uv_height"], *direction)
                        for p, (u, v) in zip(positions, uv)]
            parts[part].extend(vertices if len(vertices) == 4 else [*vertices, vertices[-1]])

    for node in model["outliner"]:
        visit(node)
    if lid_pivot is None or any(not values for values in parts.values()):
        raise ValueError("Expected the body, lid and strap groups in the crate")
    model_dir = assets / "models/entity"
    texture_dir = assets / "textures/entity"
    output = bytearray(b"CDPM\x01")
    for part, vertices in parts.items():
        pivot = lid_pivot if part == "lid" else (0, 0, 0)
        if part == "lid":
            # The delivery lid follows the top rim of the supplied shell.
            d = max(vertex[2] for vertex in vertices)
            h = min(vertex[1] for vertex in vertices if vertex[2] > d - .09)
            pivot = (pivot[0], h, d - .04)
        output.extend(struct.pack(">3fBBI", *pivot, 1, 0, len(vertices)))
        for vertex in vertices:
            output.extend(struct.pack(">8f", *vertex))
        print(f"Crate {part}: {len(vertices) // 4} faces")
    (model_dir / "care_package.mesh.gz").write_bytes(gzip.compress(output, mtime=0))
    header, embedded = texture["source"].split(",", 1)
    if header != "data:image/png;base64":
        raise ValueError("Expected the embedded crate PNG")
    (texture_dir / "care_package_0.png").write_bytes(base64.b64decode(embedded, validate=True))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("crate", type=Path)
    parser.add_argument("hind", type=Path)
    parser.add_argument("--assets", type=Path, default=Path(__file__).resolve().parents[1]
                        / "src/main/resources/assets/cdp_killstreak")
    args = parser.parse_args()
    export_crate(args.crate, args.assets)
    with TemporaryDirectory() as folder:
        temporary = Path(folder)
        export_hind(args.hind, temporary)
        for original, target in (("models/entity/mi24_hind.mesh.gz", "models/entity/mi24_cargo.mesh.gz"),
                                 ("textures/entity/hind_camouflage.png", "textures/entity/mi24_cargo_body.png"),
                                 ("textures/entity/hind_glazing.png", "textures/entity/mi24_cargo_glass.png")):
            shutil.copyfile(temporary / original, args.assets / target)
    render_icon(args.assets / "models/entity/care_package.mesh.gz",
                args.assets / "textures/gui/reward/care_package.png")
