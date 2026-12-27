"""Generate a Create schematic (.nbt) for testing carriage actors and occlusion.
Run: python tools/generate_carriage_test_schematic.py
The file is written to schematics/create_oddities_actor_test_carriage.nbt.
"""
from __future__ import annotations
import gzip
import struct
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / "schematics"
OUT_FILE = OUT_DIR / "create_oddities_actor_test_carriage.nbt"


@dataclass
class NBTList:
    elem_type: int
    items: list


TAG_INT = 3
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10


def _string(s: str) -> bytes:
    b = s.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def _payload(tag_type: int, value) -> bytes:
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


def TI(v): return (TAG_INT, v)
def TS(v): return (TAG_STRING, v)
def TL(elem_type, items): return (TAG_LIST, NBTList(elem_type, items))
def TC(d): return (TAG_COMPOUND, d)


def write_nbt(root: dict) -> bytes:
    raw = b"\x0a" + _string("") + _payload(TAG_COMPOUND, root)
    buf = bytearray()
    with gzip.GzipFile(filename="", mode="wb", fileobj=__import__("io").BytesIO(), mtime=0) as _:
        pass
    import io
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
# Carriage layout. X = train forward/back length, Y = up, Z = width.
# Y=0 is intentionally empty: it is the bogey/rail level.
# ---------------------------------------------------------------------------
SIZE = (19, 7, 9)
blocks: dict[tuple[int, int, int], str] = {}


def put(x, y, z, block_id):
    key = (x, y, z)
    if key in blocks:
        raise ValueError(f"duplicate block at {key}: {blocks[key]} / {block_id}")
    if not (0 <= x < SIZE[0] and 0 <= y < SIZE[1] and 0 <= z < SIZE[2]):
        raise ValueError(f"out of bounds {key} {block_id}")
    blocks[key] = block_id


# ---- Deck/floor: y=1, x=1..17, z=1..7 ----
for x in range(1, 18):
    for z in range(1, 8):
        border = x in (1, 17) or z in (1, 7)
        if border:
            block = "create:brass_casing"
        elif (x + z) % 2 == 0:
            block = "create:andesite_casing"
        else:
            block = "minecraft:oak_planks"
        put(x, 1, z, block)

# ---- Rear flatbed side rails: y=2, z=1 and z=7, alternating cutout/transparent ----
for x in range(1, 13):
    rail = "minecraft:glass" if x % 2 == 0 else "minecraft:iron_bars"
    put(x, 2, 1, rail)
    put(x, 2, 7, rail)

# ---- Cab shell: x=13..17, y=2..5 ----
for y in (2, 3, 4):
    for x in range(13, 18):
        for z in (1, 7):
            corner = x in (13, 17)
            if corner or y == 2:
                block = "create:brass_casing"
            else:
                block = "minecraft:glass"
            put(x, y, z, block)
    for z in range(2, 7):
        # back wall (x=13) and front wall (x=17)
        if y == 2:
            block = "create:brass_casing"
        else:
            block = "minecraft:glass"
        put(13, y, z, block)
        put(17, y, z, block)

# Cab roof: brass frame + glass centre; y=5
for x in range(13, 18):
    for z in range(1, 8):
        if x in (13, 17) or z in (1, 7):
            put(x, 5, z, "create:brass_casing")
        else:
            put(x, 5, z, "minecraft:glass")

# Cab interior (on deck y=2, behind glass walls/roof)
put(15, 2, 4, "create:controls")
put(14, 2, 4, "create:contraption_controls")

# Two blaze burners on the glass cab roof (y=6)
put(14, 6, 2, "create:blaze_burner")
put(16, 6, 6, "create:blaze_burner")

# ---- Open flatbed test matrix: y=2, rows z=2/4/6, columns x=2/4/6/8/10/12 ----
flatbed = [
    # z=2: rotation / cutting actors + vanilla block-entity renderers
    (2, 2, 2, "create:mechanical_drill"),
    (4, 2, 2, "create:mechanical_roller"),
    (6, 2, 2, "minecraft:chest"),
    (8, 2, 2, "minecraft:furnace"),
    (10, 2, 2, "minecraft:campfire"),
    (12, 2, 2, "create:blaze_burner"),
    # z=4: saw/harvester + vanilla entities + unobstructed controls
    (2, 2, 4, "create:mechanical_saw"),
    (4, 2, 4, "create:mechanical_harvester"),
    (6, 2, 4, "minecraft:barrel"),
    (8, 2, 4, "minecraft:enchanting_table"),
    (10, 2, 4, "minecraft:lantern"),
    (12, 2, 4, "create:controls"),
    # z=6: deployer/interface + vanilla entities + extra contraption controls
    (2, 2, 6, "create:deployer"),
    (4, 2, 6, "create:portable_storage_interface"),
    (6, 2, 6, "minecraft:crafting_table"),
    (8, 2, 6, "minecraft:brewing_stand"),
    (10, 2, 6, "minecraft:bell"),
    (12, 2, 6, "create:contraption_controls"),
]
for x, y, z, bid in flatbed:
    put(x, y, z, bid)

# Deterministic palette, first-seen order sorted by position.
palette = []
palette_index = {}
block_entries = []
for (x, y, z), bid in sorted(blocks.items(), key=lambda kv: (kv[0][1], kv[0][0], kv[0][2])):
    if bid not in palette_index:
        palette_index[bid] = len(palette)
        palette.append({"Name": (TAG_STRING, bid), "Properties": (TAG_COMPOUND, {})})
    block_entries.append({
        "pos": (TAG_LIST, NBTList(TAG_INT, [x, y, z])),
        "state": (TAG_INT, palette_index[bid]),
    })

root = {
    "size": (TAG_LIST, NBTList(TAG_INT, list(SIZE))),
    "palette": (TAG_LIST, NBTList(TAG_COMPOUND, palette)),
    "blocks": (TAG_LIST, NBTList(TAG_COMPOUND, block_entries)),
    "entities": (TAG_LIST, NBTList(TAG_COMPOUND, [])),
    "DataVersion": (TAG_INT, 3955),
}

# Validate generated payload by reading it back.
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
assert len(seen) == len(blocks)

OUT_DIR.mkdir(parents=True, exist_ok=True)
OUT_FILE.write_bytes(raw_gz)
counts = Counter(blocks.values())
print(f"wrote {OUT_FILE} ({len(raw_gz)} bytes gz, {len(raw)} bytes raw)")
print(f"size={SIZE}, palette={len(palette)}, blocks={len(blocks)}")
for bid, count in sorted(counts.items()):
    print(f"  {count:3d}  {bid}")