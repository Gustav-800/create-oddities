"""Generate a multi-carriage Create blueprint for railway render performance tests.

Run: python tools/generate_train_test_schematic.py
The file is written to schematics/create_oddities_actor_test_train.nbt.

The blueprint uses the vanilla StructureTemplate NBT format that Create 6.0.10
loads for blueprints (size / palette / blocks / entities / DataVersion).
"""
from __future__ import annotations
import gzip
import io
import struct
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / "schematics"
OUT_FILE = OUT_DIR / "create_oddities_actor_test_train.nbt"

TAG_BYTE = 1
TAG_INT = 3
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10


@dataclass
class NBTList:
    elem_type: int
    items: list


def _string(s: str) -> bytes:
    b = s.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def _payload(tag_type: int, value) -> bytes:
    if tag_type == TAG_BYTE:
        return bytes([int(value) & 0xFF])
    if tag_type == TAG_INT:
        return struct.pack(">i", int(value))
    if tag_type == TAG_STRING:
        return _string(value)
    if tag_type == TAG_LIST:
        out = [struct.pack(">Bi", value.elem_type, len(value.items))]
        for item in value.items:
            out.append(_payload(value.elem_type, item))
        return b"".join(out)
    if tag_type == TAG_COMPOUND:
        out = []
        for key, (child_type, child_value) in value.items():
            out.append(struct.pack(">B", child_type) + _string(key) + _payload(child_type, child_value))
        out.append(b"\x00")
        return b"".join(out)
    raise ValueError(tag_type)


def TB(v): return (TAG_BYTE, v)
def TI(v): return (TAG_INT, v)
def TS(v): return (TAG_STRING, v)
def TL(elem_type, items): return (TAG_LIST, NBTList(elem_type, items))
def TC(d): return (TAG_COMPOUND, d)


def write_nbt(root: dict) -> bytes:
    raw = b"\x0a" + _string("") + _payload(TAG_COMPOUND, root)
    bio = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=bio, mtime=0) as gz:
        gz.write(raw)
    return bio.getvalue()


def parse_nbt(raw: bytes):
    i = 0
    def u8():
        nonlocal i
        v = raw[i]; i += 1; return v
    def i16():
        nonlocal i
        v = struct.unpack(">h", raw[i:i+2])[0]; i += 2; return v
    def i32():
        nonlocal i
        v = struct.unpack(">i", raw[i:i+4])[0]; i += 4; return v
    def i64():
        nonlocal i
        v = struct.unpack(">q", raw[i:i+8])[0]; i += 8; return v
    def f32():
        nonlocal i
        v = struct.unpack(">f", raw[i:i+4])[0]; i += 4; return v
    def f64():
        nonlocal i
        v = struct.unpack(">d", raw[i:i+8])[0]; i += 8; return v
    def string():
        nonlocal i
        n = struct.unpack(">H", raw[i:i+2])[0]; i += 2
        s = raw[i:i+n].decode("utf-8"); i += n; return s
    def payload(t):
        if t == 1: return u8()
        if t == 2: return i16()
        if t == 3: return i32()
        if t == 4: return i64()
        if t == 5: return f32()
        if t == 6: return f64()
        if t == 7:
            n = i32(); v = raw[i:i+n]; i += n; return v
        if t == 8: return string()
        if t == 9:
            et = u8(); n = i32(); return [payload(et) for _ in range(n)]
        if t == 10:
            d = {}
            while True:
                tt = u8()
                if tt == 0: break
                name = string(); d[name] = payload(tt)
            return d
        if t == 11:
            n = i32(); v = list(struct.unpack(f">{n}i", raw[i:i+4*n])); i += 4*n; return v
        if t == 12:
            n = i32(); v = list(struct.unpack(f">{n}q", raw[i:i+8*n])); i += 8*n; return v
        raise ValueError(t)
    root_type = u8()
    root_name = string()
    root = payload(root_type)
    if i != len(raw):
        raise ValueError(f"trailing bytes {len(raw)-i}")
    return root


# ---------------------------------------------------------------------------
# Layout. X = train length, Y = up, Z = width.
# Y=0 is intentionally empty: it is the track / bogey layer.
# 3 carriages of 19 x 7 x 9 with 2 air blocks between carriages (pitch = 21).
# ---------------------------------------------------------------------------
CARRIAGE_LEN = 19
CARRIAGE_HEIGHT = 7
CARRIAGE_WIDTH = 9
GAP = 2
CARRIAGE_COUNT = 3
PITCH = CARRIAGE_LEN + GAP
TOTAL_LEN = CARRIAGE_COUNT * CARRIAGE_LEN + (CARRIAGE_COUNT - 1) * GAP  # 61
SIZE = (TOTAL_LEN, CARRIAGE_HEIGHT, CARRIAGE_WIDTH)

# DyeColor ids in 1.21.1
DYE_IDS = {
    "white": 0, "orange": 1, "magenta": 2, "light_blue": 3, "yellow": 4,
    "lime": 5, "pink": 6, "gray": 7, "light_gray": 8, "cyan": 9, "purple": 10,
    "blue": 11, "brown": 12, "green": 13, "red": 14, "black": 15,
}
# Three stacks on each cab roof (local x=13, 15, 17 / y=6 / z=4).
STACK_COLORS = [
    ["white", "red", "yellow"],   # carriage 0 (x + 0)
    ["blue", "black", "soul"],    # carriage 1 (x + 21)
    ["white", "red", "yellow"],   # carriage 2 (x + 42)
]
STACK_STATE = {
    "axis": "x",
    "enabled": "true",
    "part": "single",
    "powered": "false",
    "style": "steel",
    "waterlogged": "false",
}

blocks: dict[tuple[int, int, int], tuple[str, tuple[tuple[str, str], ...], dict | None]] = {}


def put(x, y, z, block_id, props=None, nbt=None):
    key = (x, y, z)
    if key in blocks:
        raise ValueError(f"duplicate block at {key}: {blocks[key][0]} / {block_id}")
    if not (0 <= x < SIZE[0] and 0 <= y < SIZE[1] and 0 <= z < SIZE[2]):
        raise ValueError(f"out of bounds {key} {block_id}")
    p = tuple(sorted((props or {}).items()))
    blocks[key] = (block_id, p, nbt)


def stack_nbt(color: str):
    if color == "soul":
        return {"id": TS("railways:smokestack"), "isSoul": TB(1)}
    return {"id": TS("railways:smokestack"), "color": TI(DYE_IDS[color]), "isSoul": TB(0)}


def carriage_layout(ox: int, colors: list[str]):
    # ---- Floor: local y=1, x=1..17, z=1..7 ----
    for lx in range(1, 18):
        for z in range(1, 8):
            border = lx in (1, 17) or z in (1, 7)
            if border:
                block = "create:brass_casing"
            elif (lx + z) % 2 == 0:
                block = "create:andesite_casing"
            else:
                block = "minecraft:oak_planks"
            put(ox + lx, 1, z, block)

    # ---- Open flatbed side rails: local y=2, z=1 / z=7 ----
    for lx in range(1, 13):
        rail = "minecraft:glass" if lx % 2 == 0 else "minecraft:iron_bars"
        put(ox + lx, 2, 1, rail)
        put(ox + lx, 2, 7, rail)

    # ---- Cab shell: local x=13..17, y=2..4 ----
    for y in (2, 3, 4):
        for lx in range(13, 18):
            for z in (1, 7):
                corner = lx in (13, 17)
                block = "create:brass_casing" if (corner or y == 2) else "minecraft:glass"
                put(ox + lx, y, z, block)
        for z in range(2, 7):
            block = "create:brass_casing" if y == 2 else "minecraft:glass"
            put(ox + 13, y, z, block)
            put(ox + 17, y, z, block)

    # ---- Cab roof: local y=5 ----
    for lx in range(13, 18):
        for z in range(1, 8):
            if lx in (13, 17) or z in (1, 7):
                put(ox + lx, 5, z, "create:brass_casing")
            else:
                put(ox + lx, 5, z, "minecraft:glass")

    # ---- Cab interior ----
    put(ox + 15, 2, 4, "create:controls")
    put(ox + 14, 2, 4, "create:contraption_controls")

    # ---- Two blaze burners on the cab roof (local y=6) ----
    put(ox + 14, 6, 2, "create:blaze_burner")
    put(ox + 16, 6, 6, "create:blaze_burner")

    # ---- Open flatbed test matrix (local y=2, rows z=2/4/6, cols x=2/4/6/8/10/12) ----
    flatbed = [
        # z=2
        (2, 2, 2, "create:mechanical_drill"),
        (4, 2, 2, "create:mechanical_roller"),
        (6, 2, 2, "minecraft:chest"),
        (8, 2, 2, "minecraft:furnace"),
        (10, 2, 2, "minecraft:campfire"),
        (12, 2, 2, "create:blaze_burner"),
        # z=4
        (2, 2, 4, "create:mechanical_saw"),
        (4, 2, 4, "create:mechanical_harvester"),
        (6, 2, 4, "minecraft:barrel"),
        (8, 2, 4, "minecraft:enchanting_table"),
        (10, 2, 4, "minecraft:lantern"),
        (12, 2, 4, "create:controls"),
        # z=6
        (2, 2, 6, "create:deployer"),
        (4, 2, 6, "create:portable_storage_interface"),
        (6, 2, 6, "minecraft:crafting_table"),
        (8, 2, 6, "minecraft:brewing_stand"),
        (10, 2, 6, "minecraft:bell"),
        (12, 2, 6, "create:contraption_controls"),
    ]
    for lx, y, z, bid in flatbed:
        put(ox + lx, y, z, bid)

    # ---- Railways smokestacks on the cab roof: local x=13/15/17, y=6, z=4 ----
    for lx, color in zip((13, 15, 17), colors):
        put(ox + lx, 6, 4, "railways:smokestack_long", STACK_STATE, stack_nbt(color))


for ci in range(CARRIAGE_COUNT):
    carriage_layout(ci * PITCH, STACK_COLORS[ci])

# Deterministic palette, first-seen order sorted by position (y, x, z).
palette = []
palette_index = {}
block_entries = []
for (x, y, z), (bid, props, nbt) in sorted(blocks.items(), key=lambda kv: (kv[0][1], kv[0][0], kv[0][2])):
    key = (bid, props)
    if key not in palette_index:
        palette_index[key] = len(palette)
        palette.append({
            "Name": TS(bid),
            "Properties": TC({k: TS(v) for k, v in props}),
        })
    entry = {
        "pos": TL(TAG_INT, [x, y, z]),
        "state": TI(palette_index[key]),
    }
    if nbt is not None:
        entry["nbt"] = TC(nbt)
    block_entries.append(entry)

root = {
    "size": TL(TAG_INT, list(SIZE)),
    "palette": TL(TAG_COMPOUND, palette),
    "blocks": TL(TAG_COMPOUND, block_entries),
    "entities": TL(TAG_COMPOUND, []),
    "DataVersion": TI(3955),
}

# Validate the generated payload by reading it back.
raw_gz = write_nbt(root)
raw = gzip.decompress(raw_gz)
parsed = parse_nbt(raw)
assert parsed["size"] == list(SIZE)
assert parsed["DataVersion"] == 3955
assert len(parsed["blocks"]) == len(blocks)
seen = set()
for entry in parsed["blocks"]:
    pos = tuple(entry["pos"])
    assert 0 <= entry["state"] < len(parsed["palette"])
    assert all(0 <= pos[i] < SIZE[i] for i in range(3))
    assert pos not in seen
    seen.add(pos)
    assert pos[1] != 0  # keep the track / bogey layer free
assert len(seen) == len(blocks)
for st in parsed["palette"]:
    assert st["Name"]  # every palette entry has a name

OUT_DIR.mkdir(parents=True, exist_ok=True)
OUT_FILE.write_bytes(raw_gz)
counts = Counter(v[0] for v in blocks.values())
print(f"wrote {OUT_FILE} ({len(raw_gz)} bytes gz, {len(raw)} bytes raw)")
print(f"size={SIZE}, palette={len(palette)}, blocks={len(blocks)}, entities=0")
print("carriage offsets:", [ci * PITCH for ci in range(CARRIAGE_COUNT)])
print("bogey anchors (blueprint coords, y=0, z=4):")
for ci in range(CARRIAGE_COUNT):
    ox = ci * PITCH
    print(f"  carriage {ci}: ({ox + 3},0,4) and ({ox + 15},0,4)")
print("smokestacks (blueprint coords):")
for ci in range(CARRIAGE_COUNT):
    ox = ci * PITCH
    for lx, color in zip((13, 15, 17), STACK_COLORS[ci]):
        print(f"  ({ox + lx},6,4) {color}")
for bid, count in sorted(counts.items()):
    print(f"  {count:3d}  {bid}")
