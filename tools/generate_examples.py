"""Generate the bundled Minecraft 1.20.1 courses, or verify them with --check."""

import argparse
import gzip
import io
import json
from itertools import pairwise, product
from math import hypot
from pathlib import Path
from struct import pack

DEFAULTS = Path(__file__).resolve().parents[1] / "src/main/resources/defaults"

# Each square pad is (minimum x, surface block y, minimum z, side length).
# South is forward. The open space between pads and their widths set the difficulty.
COURSES = {
    "easy": ("첫 번째 도약", "ANY", 10, "prismarine_bricks", "dark_prismarine", "sea_lantern", [
        (3, 2, 1, 5), (4, 2, 7, 3), (5, 3, 11, 3), (6, 3, 15, 3),
        (5, 3, 19, 3), (4, 4, 23, 3), (3, 4, 27, 5),
    ]),
    "normal": ("자수정 능선", "ALL", 5, "amethyst_block", "polished_blackstone_bricks", "sea_lantern", [
        (5, 2, 1, 5), (6, 2, 8, 2), (8, 3, 11, 2), (10, 3, 15, 2),
        (10, 4, 18, 2), (8, 4, 22, 2), (6, 4, 26, 2), (4, 5, 29, 2),
        (3, 5, 33, 2), (2, 5, 37, 5),
    ]),
    "hard": ("노을의 징검다리", "COUNT", 2, "red_concrete", "chiseled_nether_bricks", "shroomlight", [
        (4, 2, 1, 5), (6, 2, 8, 2), (8, 2, 12, 1), (10, 3, 14, 1),
        (11, 3, 17, 1), (11, 4, 20, 1), (9, 4, 23, 2), (7, 4, 27, 1),
        (5, 5, 29, 1), (4, 5, 32, 1), (4, 6, 35, 1), (6, 6, 38, 1), (4, 6, 42, 5),
    ]),
}


def build(difficulty):
    name, mode, weight, surface, base, light, pads = COURSES[difficulty]
    blocks = {}
    for x, y, z, width in pads:
        for dx, dz in product(range(width), repeat=2):
            corner = dx in (0, width - 1) and dz in (0, width - 1)
            blocks[x + dx, y, z + dz] = light if width >= 3 and corner else surface
            blocks[x + dx, y - 1, z + dz] = light if width <= 2 else base
        blocks[x + width // 2, y - 2, z + width // 2] = light if width >= 3 else base

    # A quartz arrow points away from spawn. Mark the full finish area in yellow.
    sx, sy, sz, _ = pads[0]
    for dx, dz in [(2, 0), (2, 1), (1, 2), (2, 2), (3, 2), (2, 3)]:
        blocks[sx + dx, sy, sz + dz] = "quartz_block"
    gx, gy, gz, _ = pads[-1]
    for dx, dz in product(range(1, 4), repeat=2):
        blocks[gx + dx, gy, gz + dz] = "yellow_concrete"
    for dx in (0, 4):
        for dy in range(1, 6):
            blocks[gx + dx, gy + dy, gz + 3] = light if dy in (1, 5) else "yellow_concrete"
    for dx in range(1, 4):
        blocks[gx + dx, gy + 5, gz + 3] = "yellow_concrete"
    blocks[gx + 2, gy + 6, gz + 3] = light

    course_id = difficulty + "_01"
    course = {
        "id": course_id,
        "display_name": name,
        "enabled": True,
        "structure": course_id + ".nbt",
        "difficulty": difficulty,
        "spawn": {"x": sx + 2.5, "y": sy + 1, "z": sz + 1.5, "yaw": 0, "pitch": 12},
        "goal": {"min": [gx + 1, gy + 1, gz + 1], "max": [gx + 4, gy + 4, gz + 4]},
        "fall_y": -2,
        "completion": {"mode": mode, "required_players": 1},
        "time_limit_seconds": 0,
        "weight": weight,
    }
    size = tuple(max(pos[i] for pos in blocks) + 2 for i in range(3))
    assert all(a <= b for a, b in zip(size, (55, 35, 55)))
    assert all(min(pos) >= 0 for pos in blocks)

    # Conservative gap checks, not a simulation of a player's movement.
    for (x, y, z, w), (nx, ny, nz, nw) in pairwise(pads):
        dx = max(0, nx - x - w, x - nx - nw)
        dz = nz - z - w
        assert 0 <= ny - y <= 1 and dz >= 1
        assert hypot(dx, dz) <= (2 if ny > y else 3)
    for x, y, z, width in pads:
        for dx, dz in product(range(width), repeat=2):
            assert (x + dx, y, z + dz) in blocks
            if width == 5 and dx in (0, 4):
                continue  # The two outer edges can support arch pillars.
            assert all((x + dx, y + dy, z + dz) not in blocks for dy in range(1, 5))
    return course, size, blocks


def structure(size, blocks):
    """Write only the vanilla template schema. No block properties or entity records."""
    def string(value):
        raw = value.encode("ascii")
        return pack(">H", len(raw)) + raw

    def tag(kind, key, payload):
        return bytes([kind]) + string(key) + payload

    def vector(key, pos):
        return tag(9, key, pack(">Biiii", 3, 3, *pos))

    def compounds(key, entries):
        return tag(9, key, pack(">Bi", 10, len(entries)) + b"".join(entries))

    palette = ["air"] + sorted(set(blocks.values()))
    states = {name: tag(3, "state", pack(">i", i)) for i, name in enumerate(palette)}
    # Include air to clear the jump paths even if the original room isn't empty.
    cells = []
    for y, z, x in product(range(size[1]), range(size[2]), range(size[0])):
        pos = (x, y, z)
        cells.append(vector("pos", pos) + states[blocks.get(pos, "air")] + b"\0")
    data = tag(10, "", tag(3, "DataVersion", pack(">i", 3465))
               + vector("size", size)
               + compounds("palette", [tag(8, "Name", string("minecraft:" + n)) + b"\0" for n in palette])
               + compounds("blocks", cells) + compounds("entities", []) + b"\0")
    stream = io.BytesIO()
    with gzip.GzipFile(fileobj=stream, mode="wb", mtime=0) as target:
        target.write(data)
    return stream.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Check bundled examples without writing files")
    args = parser.parse_args()

    def emit(path, content):
        if path.suffix == ".json":
            content = (json.dumps(content, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        if args.check:
            decode = gzip.decompress if path.suffix == ".nbt" else json.loads
            if decode(path.read_bytes()) != decode(content):
                raise SystemExit(f"Outdated example: {path}")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content)

    for difficulty in COURSES:
        course, size, blocks = build(difficulty)
        emit(DEFAULTS / "courses" / (course["id"] + ".json"), course)
        emit(DEFAULTS / "structures" / course["structure"], structure(size, blocks))
        print(f"{course['id']}: {size}, {len(blocks)} solid blocks")
    emit(DEFAULTS / "assignments.json", {
        "assignments": [{"floor": 1, "wave": 2, "selection": "fixed", "courses": ["easy_01"]}]
    })


if __name__ == "__main__":
    main()
