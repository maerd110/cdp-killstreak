"""Convert the supplied AC-130U, R12 and Wheelson Blockbench meshes."""
import argparse
import base64
import gzip
import json
import struct
from collections import defaultdict
from pathlib import Path

from gunship_barrels import refine_gunship
from import_hind import normal

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cdp_killstreak"


def export(path, name, roots, parts, transform, selected, assets):
    model = json.loads(path.read_text(encoding="utf-8-sig"))
    groups = {group["uuid"]: group for group in model["groups"]}
    elements = {element["uuid"]: element for element in model["elements"]}
    textures = model["textures"]
    materials = {part: defaultdict(list) for part in parts}
    origins = dict.fromkeys(parts, (0, 0, 0))

    def visit(node, part):
        if isinstance(node, dict):
            group = groups[node["uuid"]]
            if any(group["rotation"]):
                raise ValueError(f"Bake the rest rotation of {group['name']}")
            key = group["name"]
            if key in roots:
                part = roots[key]
                origins[part] = transform(part, group["origin"])
            for child in node["children"]:
                visit(child, part)
            return
        element = elements[node]
        part = selected(part, element["name"])
        if part is None or not element.get("export", True):
            return
        if element["type"] != "mesh" or any(element["rotation"]):
            raise ValueError(f"Expected a mesh in its rest position: {element['name']}")
        positions = {key: transform(part, tuple(a + b for a, b in zip(vertex, element["origin"])))
                     for key, vertex in element["vertices"].items()}
        for face in element["faces"].values():
            ids = face["vertices"]
            if len(ids) not in (3, 4):
                raise ValueError("Expected a triangle or a quad")
            direction = normal(*(positions[vertex] for vertex in ids[:3]))
            if direction is None:
                continue
            texture = face["texture"]
            w, h = (textures[texture][key] for key in ("uv_width", "uv_height"))
            for vertex in (ids if len(ids) == 4 else [*ids, ids[-1]]):
                u, v = face["uv"][vertex]
                materials[part][texture].append((*positions[vertex], u / w, v / h, *direction))

    for node in model["outliner"]:
        if isinstance(node, dict) and groups[node["uuid"]]["name"] in roots:
            visit(node, None)

    dest = assets / "models/entity"
    dest.mkdir(parents=True, exist_ok=True)
    output = bytearray(b"CDPM\x01")
    used = set()
    for part in parts:
        batches = materials[part]
        if not batches:
            raise ValueError(f"Missing {part} in {path.name}")
        output.extend(struct.pack(">3fB", *origins[part], len(batches)))
        for index, vertices in sorted(batches.items()):
            used.add(index)
            output.extend(struct.pack(">BI", index, len(vertices)))
            for vertex in vertices:
                output.extend(struct.pack(">8f", *vertex))
        print(f"{name} {part}: {sum(len(batch) for batch in batches.values()) // 4} faces")
    (dest / f"{name}.mesh.gz").write_bytes(gzip.compress(output, mtime=0))
    for index in used:
        header, payload = textures[index]["source"].split(",", 1)
        if header != "data:image/png;base64":
            raise ValueError("Expected embedded PNG textures")
        (assets / f"textures/entity/{name}_{index}.png").write_bytes(base64.b64decode(payload, validate=True))


def aircraft(part, coordinates):
    x, y, z = coordinates
    return (.014 * x, .014 * (y - 60), .014 * z)


def aircraft_part(part, name):
    for prefix, label in (("前舷口", "light"), ("中舷口", "medium"), ("后舷口", "heavy")):
        if name.startswith(prefix) and not name.endswith("围板"):
            return label
    return part


def tablet(part, coordinates):
    x, y, z = coordinates
    if part == "stylus":
        return ((z - 2.418 - .16 * (x - .357)) * .071, (x - .265) * .071, (y - .094) * .071)
    return (.137 * x, -.137 * z, .058 + .137 * (y - .3992))


def rover(part, coordinates):
    x, y, z = coordinates
    if part == "barrel":
        y += .086 * z
    scale = 1.8 / 34.4
    return (-scale * x, scale * y, -scale * z)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("gunship", type=Path)
    parser.add_argument("tablet", type=Path)
    parser.add_argument("rover", type=Path)
    parser.add_argument("--assets", type=Path, default=ASSETS)
    args = parser.parse_args()
    rotors = ("inner_left", "outer_left", "inner_right", "outer_right")
    aircraft_roots = dict(zip(("左内四叶螺旋桨", "左外四叶螺旋桨", "右内四叶螺旋桨", "右外四叶螺旋桨"), rotors))
    aircraft_roots["AC-130U · SPOOKY"] = "body"
    export(args.gunship, "ac130u", aircraft_roots, ("body", *rotors, "light", "medium", "heavy"), aircraft, aircraft_part, args.assets)
    refine_gunship(args.assets)
    export(args.tablet, "r12_tablet", {"三防战术平板 · R12": "body", "触控笔 · Stylus": "stylus"},
           ("body", "stylus"), tablet, lambda part, name: None if name.startswith("触屏 · ") else part, args.assets)
    import_rover(args.rover, args.assets)


def import_rover(path, assets=ASSETS):
    wheels = ("左前轮", "左中轮", "左后轮", "右前轮", "右中轮", "右后轮")
    roots = {"WHEELSON · 遥控战车": "body", "05 · 高置炮塔": "turret", **{wheel: wheel for wheel in wheels}}
    export(path, "wheelson", roots, ("body", "turret", "barrel", *wheels), rover,
           lambda part, name: "barrel" if name.startswith("炮管") or name == "暗色端面" else part, assets)


if __name__ == "__main__":
    main()

