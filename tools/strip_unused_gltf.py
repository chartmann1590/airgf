"""Drop unusable morph targets / baked clips from a GLB and repack it.

Sora arrived as a 93.6 MB Sketchfab export: 148 morph targets per body
mesh with their names stripped (so no viseme can ever be mapped to them
honestly) plus a 22 s showcase clip the app doesn't play. That dead data
was most of the file. The rig, skinning, materials and textures -- the
parts the app actually animates -- are untouched.

Usage: strip_unused_gltf.py in.glb out.glb
"""
import copy
import json
import struct
import sys

src, dst = sys.argv[1], sys.argv[2]
data = open(src, "rb").read()
assert data[:4] == b"glTF"
jlen = struct.unpack("<I", data[12:16])[0]
gltf = json.loads(data[20:20 + jlen])
off = 20 + jlen
blen = struct.unpack("<I", data[off:off + 4])[0]
binary = data[off + 8:off + 8 + blen]

removed_targets = 0
for mesh in gltf.get("meshes", []):
    mesh.pop("weights", None)
    for prim in mesh["primitives"]:
        removed_targets += len(prim.pop("targets", []))
for node in gltf.get("nodes", []):
    node.pop("weights", None)
removed_anims = len(gltf.pop("animations", []))

used_accessors, seen = [], set()

def use(i):
    if i is not None and i not in seen:
        seen.add(i)
        used_accessors.append(i)

for mesh in gltf.get("meshes", []):
    for prim in mesh["primitives"]:
        for i in prim["attributes"].values():
            use(i)
        use(prim.get("indices"))
for skin in gltf.get("skins", []):
    use(skin.get("inverseBindMatrices"))
acc_map = {old: new for new, old in enumerate(used_accessors)}
for mesh in gltf.get("meshes", []):
    for prim in mesh["primitives"]:
        prim["attributes"] = {k: acc_map[v] for k, v in prim["attributes"].items()}
        if "indices" in prim:
            prim["indices"] = acc_map[prim["indices"]]
for skin in gltf.get("skins", []):
    if "inverseBindMatrices" in skin:
        skin["inverseBindMatrices"] = acc_map[skin["inverseBindMatrices"]]
accessors = [copy.deepcopy(gltf["accessors"][i]) for i in used_accessors]

# Repack at accessor granularity. Sketchfab puts base attributes and all
# morph deltas in ONE bufferView, so keeping whole views keeps the dead data.
COMP = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}
NUM = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT2": 4, "MAT3": 9, "MAT4": 16}
out_bin, out_views = bytearray(), []

def add_chunk(chunk, target=None):
    while len(out_bin) % 4:
        out_bin.append(0)
    view = {"buffer": 0, "byteOffset": len(out_bin), "byteLength": len(chunk)}
    if target:
        view["target"] = target
    out_bin.extend(chunk)
    out_views.append(view)
    return len(out_views) - 1

for a in accessors:
    if "bufferView" not in a:
        continue
    v = gltf["bufferViews"][a["bufferView"]]
    elem = COMP[a["componentType"]] * NUM[a["type"]]
    stride = v.get("byteStride")
    start = v.get("byteOffset", 0) + a.get("byteOffset", 0)
    if stride and stride != elem:
        chunk = b"".join(binary[start + i * stride:start + i * stride + elem]
                         for i in range(a["count"]))
    else:
        chunk = binary[start:start + elem * a["count"]]
    assert len(chunk) == elem * a["count"]
    a["bufferView"] = add_chunk(chunk, target=v.get("target"))
    a.pop("byteOffset", None)
    a.pop("sparse", None)
for im in gltf.get("images", []):
    if "bufferView" in im:
        v = gltf["bufferViews"][im["bufferView"]]
        start = v.get("byteOffset", 0)
        im["bufferView"] = add_chunk(binary[start:start + v["byteLength"]])

gltf["accessors"] = accessors
gltf["bufferViews"] = out_views
gltf["buffers"] = [{"byteLength": len(out_bin)}]
j = json.dumps(gltf, separators=(",", ":")).encode()
j += b" " * ((4 - len(j) % 4) % 4)
while len(out_bin) % 4:
    out_bin.append(0)
total = 12 + 8 + len(j) + 8 + len(out_bin)
with open(dst, "wb") as f:
    f.write(struct.pack("<III", 0x46546C67, 2, total))
    f.write(struct.pack("<II", len(j), 0x4E4F534A))
    f.write(j)
    f.write(struct.pack("<II", len(out_bin), 0x004E4942))
    f.write(out_bin)
print(f"{src}: {len(data)} -> {total} bytes "
      f"(dropped {removed_targets} morph targets, {removed_anims} clips)")
