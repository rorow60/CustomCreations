#!/usr/bin/env python3
"""
CustomCreations converter: .bbmodel -> Java resource pack + Bedrock pack + Geyser v2 mappings.

Usage: python3 tools/convert.py   (run from the project root)
Output:
  build/java-pack/        Java resource pack (zipped to src/main/resources/pack/customcreations-java.zip)
  build/bedrock-pack/     Bedrock resource pack (zipped to .../customcreations-bedrock.mcpack)
  build/geyser/customcreations_items.json
"""
import base64, io, json, math, os, shutil, sys, zipfile, uuid
from PIL import Image
import numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NS = "customcreations"
BUILD = os.path.join(ROOT, "build")
RES = os.path.join(ROOT, "src", "main", "resources")

# Java renders a 16px model at 0.625 blocks on a head slot -> scale 1.6 gives 1:1.
HEAD_SCALE = 1.6
# On an armor stand, the head model centre sits 1.6875 blocks above the feet,
# so model y=0 is 1.6875 - 0.5 = 1.1875 blocks above the stand's feet.
STAND_OFFSET = 1.1875
BEDROCK_Y_OFFSET = STAND_OFFSET * 16.0  # px, applied to Bedrock head geometry

# id, file, kind, base item, display name
MODELS = [
    dict(id="forgotten_hero_sword", file="sword-of-the-forgotten-hero.bbmodel", kind="weapon",
         base="minecraft:netherite_sword", name="Sword of the Forgotten Hero"),
    dict(id="dreaded_blade", file="weapon-dreaded-blade-animated.bbmodel", kind="weapon",
         base="minecraft:netherite_sword", name="Dreaded Blade"),
    dict(id="christmas_tree", file="christmas-tree-season-2-contest.bbmodel", kind="furniture",
         base="minecraft:paper", name="Christmas Tree"),
    dict(id="christmas_presents", file="christmas-presents-season-2-contest.bbmodel", kind="furniture",
         base="minecraft:paper", name="Christmas Presents"),
    dict(id="berry_bush", file="berry-bush.bbmodel", kind="furniture",
         base="minecraft:paper", name="Berry Bush"),
    dict(id="apple_oak_tree", file="apple-oak-tree.bbmodel", kind="furniture",
         base="minecraft:paper", name="Apple Oak Tree"),
    dict(id="penguin_pet", file="penguin-pet.bbmodel", kind="pet",
         base="minecraft:paper", name="Penguin Pet"),
]

# ---------------------------------------------------------------- math helpers
def rot_matrix(rx, ry, rz):
    """Blockbench / Java 26.x order: rotate X first, then Y, then Z  => R = Rz*Ry*Rx"""
    a, b, c = map(math.radians, (rx, ry, rz))
    Rx = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    Ry = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    Rz = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return Rz @ Ry @ Rx

def fmt(v):
    v = round(float(v), 4)
    return int(v) if v == int(v) else v

# ---------------------------------------------------------------- bbmodel loading
class Cube:
    pass

def load(path):
    d = json.load(open(path))
    fmt_name = d["meta"].get("model_format", "free")
    # internal blockbench coords: java_block formats are 0..16 (centre 8), others are centred on 0
    shift = 8.0 if fmt_name in ("java_block", "java_item") else 0.0
    res = d.get("resolution", {"width": 16, "height": 16})
    cubes = []
    for e in d["elements"]:
        if e.get("type", "cube") != "cube":
            continue
        c = Cube()
        c.name = e.get("name", "cube")
        c.frm = np.array(e["from"], float) - np.array([shift, 0, shift])
        c.to = np.array(e["to"], float) - np.array([shift, 0, shift])
        inf = e.get("inflate", 0) or 0
        c.frm -= inf; c.to += inf
        origin = np.array(e.get("origin", [0, 0, 0]), float) - np.array([shift, 0, shift])
        rot = e.get("rotation", [0, 0, 0])
        center = (c.frm + c.to) / 2.0
        R = rot_matrix(*rot)
        # rotation about `origin` -> same rigid motion expressed as rotation about the cube centre
        newc = R @ (center - origin) + origin
        half = (c.to - c.frm) / 2.0
        c.center = newc
        c.half = half
        c.rot = rot
        c.R = R
        c.faces = e.get("faces", {})
        c.shade = e.get("shade", True)
        c.light = e.get("light_emission", 0)
        cubes.append(c)
    textures = []
    for t in d.get("textures", []):
        src = t.get("source", "")
        img = Image.open(io.BytesIO(base64.b64decode(src.split(",", 1)[1]))).convert("RGBA")
        textures.append(dict(name=t.get("name", "tex"), img=img, frame_time=t.get("frame_time", 1)))
    return dict(name=d.get("name", ""), fmt=fmt_name, res=(res["width"], res["height"]),
                cubes=cubes, textures=textures, display=d.get("display", {}))

def first_frame(img, res):
    """Animated textures are vertical strips: keep the first frame (square-ish, matches model aspect)."""
    w, h = img.size
    frame_h = int(round(w * res[1] / res[0]))
    if h > frame_h and h % frame_h == 0:
        return img.crop((0, 0, w, frame_h)), h // frame_h
    return img, 1

# ---------------------------------------------------------------- Java output
FACES = ["north", "east", "south", "west", "up", "down"]

def java_model(m, mid, kind):
    rw, rh = m["res"]
    used = sorted({f["texture"] for c in m["cubes"] for f in c.faces.values() if f.get("texture") is not None})
    tex_map = {t: f"tex{t}" for t in used}
    textures = {v: f"{NS}:item/{mid}/{v}" for v in tex_map.values()}
    textures["particle"] = textures[tex_map[used[0]]] if used else ""
    elements = []
    for c in m["cubes"]:
        ctr = c.center + np.array([8, 0, 8])
        el = {"name": c.name,
              "from": [fmt(x) for x in (ctr - c.half)],
              "to": [fmt(x) for x in (ctr + c.half)]}
        if any(abs(r) > 1e-6 for r in c.rot):
            el["rotation"] = {"x": fmt(c.rot[0]), "y": fmt(c.rot[1]), "z": fmt(c.rot[2]),
                              "origin": [fmt(x) for x in ctr]}
        if c.shade is False:
            el["shade"] = False
        if c.light:
            el["light_emission"] = int(min(15, c.light))
        faces = {}
        for fn in FACES:
            f = c.faces.get(fn)
            if not f or f.get("texture") is None:
                continue
            u = f["uv"]
            face = {"uv": [fmt(u[0] * 16 / rw), fmt(u[1] * 16 / rh), fmt(u[2] * 16 / rw), fmt(u[3] * 16 / rh)],
                    "texture": "#" + tex_map[f["texture"]]}
            if f.get("rotation"):
                face["rotation"] = int(f["rotation"]) % 360
            faces[fn] = face
        el["faces"] = faces
        elements.append(el)
    model = {"textures": textures, "elements": elements}
    # ---- display transforms
    disp = {}
    if m["display"]:
        disp = m["display"]
    if kind != "weapon" or not disp:
        sc = 0.45
        disp = {
            "gui": {"rotation": [30, 225, 0], "scale": [sc, sc, sc], "translation": [0, -2, 0]},
            "ground": {"scale": [0.5, 0.5, 0.5], "translation": [0, 2, 0]},
            "fixed": {"scale": [0.5, 0.5, 0.5]},
            "thirdperson_righthand": {"scale": [0.3, 0.3, 0.3], "translation": [0, 3, 1]},
            "firstperson_righthand": {"scale": [0.35, 0.35, 0.35], "rotation": [0, -45, 0], "translation": [0, 4, 0]},
        }
    if kind != "weapon":
        disp["head"] = {"scale": [HEAD_SCALE] * 3}
    model["display"] = disp
    return model, tex_map, used

def write_java(models):
    out = os.path.join(BUILD, "java-pack")
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    json.dump({"pack": {"description": "CustomCreations (Blockbench models)",
                        "min_format": [84, 0], "max_format": [97, 1]}},
              open(os.path.join(out, "pack.mcmeta"), "w"), indent=2)
    for mid, m, cfg in models:
        model, tex_map, used = java_model(m, mid, cfg["kind"])
        mp = os.path.join(out, "assets", NS, "models", "item"); os.makedirs(mp, exist_ok=True)
        json.dump(model, open(os.path.join(mp, f"{mid}.json"), "w"), indent=1)
        ip = os.path.join(out, "assets", NS, "items"); os.makedirs(ip, exist_ok=True)
        json.dump({"model": {"type": "minecraft:model", "model": f"{NS}:item/{mid}"}},
                  open(os.path.join(ip, f"{mid}.json"), "w"), indent=1)
        tp = os.path.join(out, "assets", NS, "textures", "item", mid); os.makedirs(tp, exist_ok=True)
        for t in used:
            tex = m["textures"][t]
            png = os.path.join(tp, f"{tex_map[t]}.png")
            tex["img"].save(png)
            _, frames = first_frame(tex["img"], m["res"])
            if frames > 1:
                json.dump({"animation": {"frametime": max(1, int(tex["frame_time"]))}},
                          open(png + ".mcmeta", "w"))
    return out

# ---------------------------------------------------------------- Bedrock output
def stitch(m, used):
    """Bedrock allows one texture per geometry: stack first frames vertically, remap v offsets."""
    imgs = []
    for t in used:
        img, _ = first_frame(m["textures"][t]["img"], m["res"])
        imgs.append(img)
    W = max(i.width for i in imgs)
    H = sum(i.height for i in imgs)
    atlas = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    offs = {}
    y = 0
    rw, rh = m["res"]
    for t, i in zip(used, imgs):
        atlas.paste(i, (0, y))
        offs[t] = y * (rh / i.height)   # offset expressed in model-resolution units
        y += i.height
    total_h_model = sum(rh * 1.0 for _ in used)
    return atlas, offs, total_h_model

def bedrock_geometry(m, mid, used, offs, tex_h_model, y_off):
    rw, rh = m["res"]
    cubes = []
    for c in m["cubes"]:
        ctr = c.center
        size = c.half * 2
        # mirror X (Blockbench/Java -> Bedrock)
        origin = [-(ctr[0] + c.half[0]), ctr[1] - c.half[1] + y_off, ctr[2] - c.half[2]]
        cube = {"origin": [fmt(v) for v in origin], "size": [fmt(v) for v in size]}
        if any(abs(r) > 1e-6 for r in c.rot):
            cube["pivot"] = [fmt(-ctr[0]), fmt(ctr[1] + y_off), fmt(ctr[2])]
            cube["rotation"] = [fmt(-c.rot[0]), fmt(-c.rot[1]), fmt(c.rot[2])]
        uv = {}
        swap = {"east": "west", "west": "east"}
        for fn in FACES:
            f = c.faces.get(fn)
            if not f or f.get("texture") is None:
                continue
            u = f["uv"]
            v0 = u[1] + offs.get(f["texture"], 0)
            v1 = u[3] + offs.get(f["texture"], 0)
            uv[swap.get(fn, fn)] = {"uv": [fmt(u[0]), fmt(v0)], "uv_size": [fmt(u[2] - u[0]), fmt(v1 - v0)]}
        cube["uv"] = uv
        cubes.append(cube)
    return {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {"identifier": f"geometry.{NS}_{mid}", "texture_width": rw,
                            "texture_height": int(round(tex_h_model)),
                            "visible_bounds_width": 6, "visible_bounds_height": 6,
                            "visible_bounds_offset": [0, 2, 0]},
            "bones": [{"name": "head", "pivot": [0, 24, 0], "cubes": cubes}]}]}

# ---------------------------------------------------------------- tiny ray-caster for icons
def render_icon(m, used, size=64, yaw=45, pitch=28, side=False):
    rw, rh = m["res"]
    if not m["cubes"]:
        return Image.new("RGBA", (size, size))
    # world rotation (view): rotate model so camera looks down -Z
    if side:
        V = rot_matrix(0, 90 if False else 0, 0)
        V = rot_matrix(0, 0, 0)
    else:
        V = rot_matrix(pitch, yaw, 0)
    pts = []
    for c in m["cubes"]:
        for sx in (-1, 1):
            for sy in (-1, 1):
                for sz in (-1, 1):
                    pts.append(V @ (c.center + c.R @ (np.array([sx, sy, sz]) * c.half)))
    pts = np.array(pts)
    mn, mx = pts.min(0), pts.max(0)
    ext = max(mx[0] - mn[0], mx[1] - mn[1]) * 1.08
    cx, cy = (mn[0] + mx[0]) / 2, (mn[1] + mx[1]) / 2
    tex = {t: np.array(first_frame(m["textures"][t]["img"], m["res"])[0]) for t in used}
    img = np.zeros((size, size, 4), np.uint8)
    zbuf = np.full((size, size), -1e9)
    order = [("north", np.array([0, 0, -1])), ("south", np.array([0, 0, 1])), ("east", np.array([1, 0, 0])),
             ("west", np.array([-1, 0, 0])), ("up", np.array([0, 1, 0])), ("down", np.array([0, -1, 0]))]
    shade = {"up": 1.0, "north": 0.85, "south": 0.85, "east": 0.7, "west": 0.7, "down": 0.55}
    # per-face rasterisation by sampling (cube space -> screen), far simpler than full ray casting
    for c in m["cubes"]:
        M = V @ c.R
        for fn, nrm in order:
            f = c.faces.get(fn)
            if not f or f.get("texture") is None or f["texture"] not in tex:
                continue
            n_view = M @ nrm
            if n_view[2] <= 0:   # facing away (camera looks toward -z, normal must point to +z)
                continue
            # face basis in cube-local space
            h = c.half
            if fn == "north":   o = np.array([h[0], h[1], -h[2]]);  du = np.array([-2*h[0], 0, 0]); dv = np.array([0, -2*h[1], 0])
            elif fn == "south": o = np.array([-h[0], h[1], h[2]]);  du = np.array([2*h[0], 0, 0]);  dv = np.array([0, -2*h[1], 0])
            elif fn == "east":  o = np.array([h[0], h[1], h[2]]);   du = np.array([0, 0, -2*h[2]]); dv = np.array([0, -2*h[1], 0])
            elif fn == "west":  o = np.array([-h[0], h[1], -h[2]]); du = np.array([0, 0, 2*h[2]]);  dv = np.array([0, -2*h[1], 0])
            elif fn == "up":    o = np.array([-h[0], h[1], -h[2]]); du = np.array([2*h[0], 0, 0]);  dv = np.array([0, 0, 2*h[2]])
            else:               o = np.array([-h[0], -h[1], h[2]]); du = np.array([2*h[0], 0, 0]);  dv = np.array([0, 0, -2*h[2]])
            u0, v0, u1, v1 = f["uv"]
            T = tex[f["texture"]]
            th, tw = T.shape[:2]
            nu = max(2, int(np.linalg.norm(du) / ext * size * 1.6) + 2)
            nv = max(2, int(np.linalg.norm(dv) / ext * size * 1.6) + 2)
            for iu in range(nu):
                s = (iu + 0.5) / nu
                for iv in range(nv):
                    t = (iv + 0.5) / nv
                    p = V @ (c.center + c.R @ (o + du * s + dv * t))
                    px = int((p[0] - cx) / ext * size + size / 2)
                    py = int(size / 2 - (p[1] - cy) / ext * size)
                    if not (0 <= px < size and 0 <= py < size):
                        continue
                    if p[2] < zbuf[py, px]:
                        continue
                    tu = (u0 + (u1 - u0) * s) / rw * tw
                    tv = (v0 + (v1 - v0) * t) / rh * th
                    ix = min(tw - 1, max(0, int(tu))); iy = min(th - 1, max(0, int(tv)))
                    r, g, b, a = T[iy, ix]
                    if a < 40:
                        continue
                    k = shade[fn]
                    img[py, px] = (int(r * k), int(g * k), int(b * k), 255)
                    zbuf[py, px] = p[2]
    out = Image.fromarray(img, "RGBA")
    return out

def write_bedrock(models):
    out = os.path.join(BUILD, "bedrock-pack")
    shutil.rmtree(out, ignore_errors=True)
    for sub in ("models/entity", "attachables", "textures/items", f"textures/{NS}"):
        os.makedirs(os.path.join(out, sub))
    manifest = {
        "format_version": 2,
        "header": {"name": "CustomCreations", "description": "Blockbench models for Geyser",
                   "uuid": "6f1c2a3e-4b5d-4e8f-9a0b-1c2d3e4f5a6b", "version": [1, 0, 0],
                   "min_engine_version": [1, 21, 0]},
        "modules": [{"type": "resources", "uuid": "0a9b8c7d-6e5f-4a3b-8c2d-1e0f9a8b7c6d", "version": [1, 0, 0]}]}
    json.dump(manifest, open(os.path.join(out, "manifest.json"), "w"), indent=2)
    item_tex = {}
    for mid, m, cfg in models:
        used = sorted({f["texture"] for c in m["cubes"] for f in c.faces.values() if f.get("texture") is not None})
        icon = render_icon(m, used)
        icon.save(os.path.join(out, "textures/items", f"{NS}_{mid}.png"))
        item_tex[f"{NS}.{mid}"] = {"textures": [f"textures/items/{NS}_{mid}"]}
        if cfg["kind"] == "weapon":
            continue   # held weapons use the 2D icon on Bedrock (see README)
        atlas, offs, th = stitch(m, used)
        atlas.save(os.path.join(out, f"textures/{NS}", f"{mid}.png"))
        geo = bedrock_geometry(m, mid, used, offs, th, BEDROCK_Y_OFFSET)
        json.dump(geo, open(os.path.join(out, "models/entity", f"{mid}.geo.json"), "w"), indent=1)
        att = {"format_version": "1.10.0", "minecraft:attachable": {"description": {
            "identifier": f"{NS}:{mid}",
            "materials": {"default": "entity_alphatest", "enchanted": "entity_alphatest_glint"},
            "textures": {"default": f"textures/{NS}/{mid}", "enchanted": "textures/misc/enchanted_item_glint"},
            "geometry": {"default": f"geometry.{NS}_{mid}"},
            "scripts": {"parent_setup": "variable.helmet_layer_visible = 0.0;"},
            "render_controllers": ["controller.render.item_default"]}}}
        json.dump(att, open(os.path.join(out, "attachables", f"{mid}.attachable.json"), "w"), indent=1)
    json.dump({"resource_pack_name": "customcreations", "texture_name": "atlas.items", "texture_data": item_tex},
              open(os.path.join(out, "textures/item_texture.json"), "w"), indent=2)
    return out

def write_mappings(models):
    items = {}
    for mid, m, cfg in models:
        d = {"type": "definition", "model": f"{NS}:{mid}", "bedrock_identifier": f"{NS}:{mid}",
             "display_name": cfg["name"],
             "bedrock_options": {"icon": f"{NS}.{mid}", "creative_category": "items",
                                 "display_handheld": cfg["kind"] == "weapon"}}
        if cfg["kind"] != "weapon":
            d["components"] = {"minecraft:equippable": {"slot": "head"}, "minecraft:max_stack_size": 1}
        items.setdefault(cfg["base"], []).append(d)
    path = os.path.join(BUILD, "geyser", "customcreations_items.json")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    json.dump({"format_version": 2, "items": items}, open(path, "w"), indent=2)
    return path

def zipdir(src, dst, root_prefix=""):
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as z:
        for base, _, files in os.walk(src):
            for f in sorted(files):
                full = os.path.join(base, f)
                z.write(full, os.path.join(root_prefix, os.path.relpath(full, src)))

def main():
    models = []
    for cfg in MODELS:
        m = load(os.path.join(ROOT, "models", cfg["file"]))
        models.append((cfg["id"], m, cfg))
        print(f"loaded {cfg['id']}: {len(m['cubes'])} cubes, {len(m['textures'])} textures")
    jp = write_java(models)
    bp = write_bedrock(models)
    mp = write_mappings(models)
    pack_dir = os.path.join(RES, "pack")
    os.makedirs(pack_dir, exist_ok=True)
    zipdir(jp, os.path.join(pack_dir, "customcreations-java.zip"))
    zipdir(bp, os.path.join(pack_dir, "customcreations-bedrock.mcpack"))
    shutil.copy(mp, os.path.join(pack_dir, "customcreations_items.json"))
    with open(os.path.join(RES, "creations.yml"), "w") as f:
        f.write("# generated by tools/convert.py\ncreations:\n")
        for cfg in MODELS:
            f.write(f"  {cfg['id']}:\n    name: \"{cfg['name']}\"\n    kind: {cfg['kind']}\n    base: {cfg['base'].split(':')[1].upper()}\n")
    print("done ->", pack_dir)

if __name__ == "__main__":
    main()
