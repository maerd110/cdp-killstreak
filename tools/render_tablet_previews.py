"""Render orthographic clay previews from the models used by the R12 screen."""

import gzip
import math
import re
import struct
from pathlib import Path

from PIL import Image, ImageDraw

from import_hind import normal


PROJECT = Path(__file__).resolve().parents[1]
ASSETS = PROJECT / "src/main/resources/assets/cdp_killstreak"
OUTPUT = ASSETS / "textures/gui/tablet"


def mesh_faces(name, part_count):
    path = ASSETS / f"models/entity/{name}.mesh.gz"
    data = gzip.decompress(path.read_bytes())
    if data[:5] != b"CDPM\x01":
        raise ValueError(f"Unexpected format in {path.name}")
    offset = 5
    for _ in range(part_count):
        *_, batches = struct.unpack_from(">3fB", data, offset)
        offset += 13
        for _ in range(batches):
            _, vertices = struct.unpack_from(">BI", data, offset)
            offset += 5
            for _ in range(vertices // 4):
                face = [struct.unpack_from(">8f", data, offset + index * 32) for index in range(4)]
                yield [vertex[:3] for vertex in face], face[0][5:]
                offset += 128
    if offset != len(data):
        raise ValueError(f"Unexpected trailing data in {path.name}")


def missile_faces():
    source = (PROJECT / "src/main/java/com/cdp/killstreak/MissileRenderer.java").read_text(encoding="utf-8")
    polygon = []
    for match in re.finditer(r"new SupportAircraftRenderer\.Section\(([^)]+)\)", source):
        z, rx, ry, y = (float(value.strip().rstrip("f")) for value in match[1].split(","))
        ring = [(rx*math.cos(i*math.tau/16), y+ry*math.sin(i*math.tau/16), z) for i in range(16)]
        polygon.append(ring)
    for near, far in zip(polygon, polygon[1:]):
        for i in range(16):
            j = (i + 1) % 16
            face = (near[i], far[i], far[j], near[j])
            yield face, normal(*face[:3])
    for match in re.finditer(r"part\(pose, buffers, light, Blocks\.[A-Z_]+, ([^;]+)\);", source):
        x, y, z, dx, dy, dz = (float(value.strip().rstrip("f")) for value in match[1].split(","))
        corners = ((x, y+dy, z), (x, y+dy, z+dz), (x+dx, y+dy, z+dz), (x+dx, y+dy, z))
        yield corners, normal(*corners[:3])


def render(faces, filename, forward_is_negative):
    faces = list(faces)
    coords = [vertex for face, _ in faces for vertex in face]
    min_x, max_x = min(p[0] for p in coords), max(p[0] for p in coords)
    min_z, max_z = min(p[2] for p in coords), max(p[2] for p in coords)
    width, height = 576, 456
    scale = min((width - 58)/(max_x-min_x), (height - 44)/(max_z-min_z))
    mid_x, mid_z = (min_x+max_x)/2, (min_z+max_z)/2
    orientation = 1 if forward_is_negative else -1
    canvas = Image.new("RGBA", (width,height))
    draw = ImageDraw.Draw(canvas)
    for vertices, direction in sorted(faces, key=lambda face: sum(p[1] for p in face[0])/len(face[0])):
        if direction is None or abs(direction[1]) < .01:
            continue
        # Double-sided parts in the game also remain visible from above in the clay projection.
        nx, ny, nz = direction if direction[1] >= 0 else tuple(-axis for axis in direction)
        light = max(0, nx * .36 + ny * .78 - nz * .33)
        gray = round(105 + 146 * light)
        projected = [(width/2 + (x-mid_x)*scale*orientation, height/2 + (z-mid_z)*scale*orientation)
                     for x, _, z in vertices]
        draw.polygon(projected, fill=(gray, gray, gray, 255))
    canvas.resize((384,304), Image.Resampling.LANCZOS).save(OUTPUT / filename, optimize=True)


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    render(mesh_faces("ac130u", 8), "gunship_top.png", True)
    render(mesh_faces("wheelson", 9), "rover_top.png", False)
    render(missile_faces(), "air_to_ground_missile_top.png", False)

