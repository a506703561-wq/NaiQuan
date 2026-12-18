"""Taper the arena's unlit ray props into translucent, forward-glowing guard cues."""
from pathlib import Path
import json
import struct

arena = Path(__file__).resolve().parents[1]/"app/src/main/assets/arena"


def guard_trace(tint):
    source = (arena/f"ray{tint}.glb").read_bytes()
    head_size = struct.unpack_from("<I", source, 12)[0]
    gltf = json.loads(source[20:20+head_size])
    blob = bytearray(source[28+head_size:])
    primitive = gltf["meshes"][0]["primitives"][0]
    material = gltf["materials"][primitive["material"]]
    # The opaque ring remains clear even where the arc crosses the target.
    material.update(alphaMode="BLEND", doubleSided=False)
    attrs = primitive["attributes"]
    positions = gltf["accessors"][attrs["POSITION"]]
    colors = gltf["accessors"][attrs["COLOR_0"]]

    def offset(accessor):
        return (gltf["bufferViews"][accessor["bufferView"]]["byteOffset"]
                + accessor.get("byteOffset", 0))

    start, color = offset(positions), offset(colors)
    verts = []
    for i in range(positions["count"]):
        x, y, z = struct.unpack_from("<fff", blob, start + i*12)
        u = z + .5
        width = .46 + .73*u
        vertex = (width*x, width*y, z)
        struct.pack_into("<fff", blob, start + i*12, *vertex)
        struct.pack_into("<f", blob, color + i*16 + 12, .17 + .59*u)
        verts.append(vertex)
    positions.update(min=list(map(min, zip(*verts))), max=list(map(max, zip(*verts))))
    base = json.dumps(gltf, separators=(",", ":")).encode()
    base += b" " * (-len(base) % 4)
    return (struct.pack("<4sIII4s", b"glTF", 2, 28 + len(base) + len(blob), len(base), b"JSON")
            + base + struct.pack("<I4s", len(blob), b"BIN\0") + blob)


if __name__ == "__main__":
    for color in ("aqua", "pearl"):
        (arena/f"trace{color}.glb").write_bytes(guard_trace(color))
