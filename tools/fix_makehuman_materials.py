"""Fix MakeHuman export materials in place, without changing file size.

The exporter wrote skin colours as sRGB numbers into baseColorFactor,
which glTF defines as linear, so Filament rendered every light skin tone
near-white. It also set metallicFactor 0.4 on skin, hair and cloth.
Convert the flat colours to linear and drop the metalness. The JSON chunk
keeps its original length (space padded), so expectedSizeBytes still match.

Usage: fix_makehuman_materials.py model.glb [...]
"""
import json, struct, sys
for path in sys.argv[1:]:
    data = bytearray(open(path, "rb").read())
    jlen = struct.unpack("<I", data[12:16])[0]
    gltf = json.loads(data[20:20 + jlen])
    for m in gltf.get("materials", []):
        p = m.get("pbrMetallicRoughness", {})
        if p.get("metallicFactor"):
            p["metallicFactor"] = 0.0
        c = p.get("baseColorFactor")
        if c and not p.get("baseColorTexture") and c[:3] != [1.0, 1.0, 1.0]:
            p["baseColorFactor"] = [round(x ** 2.2, 6) for x in c[:3]] + c[3:]
            print(path, m.get("name"), c, "->", p["baseColorFactor"])
    j = json.dumps(gltf, separators=(",", ":")).encode()
    assert len(j) <= jlen, (len(j), jlen)
    j += b" " * (jlen - len(j))
    data[20:20 + jlen] = j
    open(path, "wb").write(data)
