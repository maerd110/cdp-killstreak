"""Render the exported in-game crate as a neutral gray HUD thumbnail."""

import argparse
import gzip
import math
import struct
from pathlib import Path

from PIL import Image


def unit(vector):
    length = math.hypot(*vector)
    return tuple(value / length for value in vector)


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def read_faces(model):
    data = memoryview(gzip.decompress(model.read_bytes()))
    if data[:5] != b"CDPM\x01":
        raise ValueError("Unexpected crate mesh format")
    offset = 5
    while offset < len(data):
        materials = data[offset + 12]
        offset += 13
        for _ in range(materials):
            _, count = struct.unpack_from(">BI", data, offset)
            offset += 5
            for _ in range(count // 4):
                vertices = tuple(struct.iter_unpack(">8f", data[offset:offset + 128]))
                offset += 128
                yield vertices


def render(model, icon):
    size = 512
    image = Image.new("RGBA", (size, size))
    pixels = image.load()
    depths = [-math.inf] * (size * size)
    camera = unit((4.5, 3.6, -6.5))
    right = unit(cross((0, 1, 0), camera))
    up = cross(camera, right)
    light = unit((-.45, .88, -.62))
    faces = list(read_faces(model))
    if not faces:
        raise ValueError("Missing crate geometry")
    u = [dot(point[:3], right) for face in faces for point in face]
    v = [-dot(point[:3], up) for face in faces for point in face]
    scale = 420 / max(max(u) - min(u), max(v) - min(v))
    origin_u = size / 2 - (max(u) + min(u)) * scale / 2
    origin_v = size / 2 - (max(v) + min(v)) * scale / 2

    def rasterize(a, b, c, shade):
        x0, y0, z0 = a
        x1, y1, z1 = b
        x2, y2, z2 = c
        divisor = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
        if abs(divisor) < 1e-9:
            return
        for y in range(max(0, math.floor(min(y0, y1, y2))), min(size, math.ceil(max(y0, y1, y2)))):
            dy = y + .5 - y2
            for x in range(max(0, math.floor(min(x0, x1, x2))), min(size, math.ceil(max(x0, x1, x2)))):
                dx = x + .5 - x2
                s = ((y1 - y2) * dx + (x2 - x1) * dy) / divisor
                t = ((y2 - y0) * dx + (x0 - x2) * dy) / divisor
                r = 1 - s - t
                if min(s, t, r) < -1e-7:
                    continue
                z = s * z0 + t * z1 + r * z2
                position = y * size + x
                if z > depths[position]:
                    depths[position] = z
                    pixels[x, y] = (shade, shade, shade, 255)

    for face in faces:
        normal = face[0][5:]
        if dot(normal, camera) <= 0:
            continue
        diffuse = max(0, dot(normal, light))
        height = sum(vertex[1] for vertex in face) / len(face)
        shade = round(min(253, 112 + 105 * diffuse + 24 * min(1, height)))
        a, b, c, d = [(dot(p[:3], right) * scale + origin_u, -dot(p[:3], up) * scale + origin_v, dot(p[:3], camera)) for p in face]
        rasterize(a, b, c, shade)
        rasterize(a, c, d, shade)
    image.resize((128, 128), Image.Resampling.LANCZOS).save(icon, optimize=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mesh", type=Path)
    parser.add_argument("icon", type=Path)
    args = parser.parse_args()
    render(args.mesh, args.icon)
