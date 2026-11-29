#!/usr/bin/env python3
"""
Prépare les textures du jeu à partir de photos Poly Haven (licence CC0) et de détails procéduraux.

Sorties (core/src/main/resources/tex/) pour chaque matériau :
  <nom>_d.jpg  couleur (RGB)
  <nom>_n.jpg  relief + brillance : R,G = normale XY (convention OpenGL), B = intensité spéculaire
  <nom>_e.jpg  émissif (uniquement pour les matériaux lumineux)

Usage : python3 tools/bake_textures.py   (télécharge les sources manquantes dans tools/.cache)
"""
import os
import re
import urllib.request

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
CACHE = os.path.join(HERE, ".cache")
OUT = os.path.join(HERE, "..", "core", "src", "main", "resources", "tex")
FONT_KT = os.path.join(HERE, "..", "core", "src", "main", "kotlin", "io", "quarantaine", "gfx", "Font.kt")
S = 512


# ----------------------------------------------------------------------------- sources

def fetch(asset, kind):
    os.makedirs(CACHE, exist_ok=True)
    name = f"{asset}_{kind}_1k.jpg"
    path = os.path.join(CACHE, name)
    if not os.path.exists(path):
        url = f"https://dl.polyhaven.org/file/ph-assets/Textures/jpg/1k/{asset}/{name}"
        urllib.request.urlretrieve(url, path)
    return path


def photo(asset, kind="diff", repeat=1):
    """Charge une carte Poly Haven, réduite et répétée [repeat] fois (sources sans raccord)."""
    im = Image.open(fetch(asset, kind)).convert("RGB")
    size = S // repeat
    im = im.resize((size, size), Image.LANCZOS)
    a = np.asarray(im, dtype=np.float32) / 255.0
    return np.tile(a, (repeat, repeat, 1))


def photo_normal(asset, repeat=1):
    a = photo(asset, "nor_gl", repeat)
    n = a * 2.0 - 1.0
    return n / np.linalg.norm(n, axis=2, keepdims=True).clip(1e-4)


def photo_gloss(asset, repeat=1):
    r = photo(asset, "rough", repeat)[..., 0]
    return (1.0 - r).clip(0, 1)


# ----------------------------------------------------------------------------- outils

rng = np.random.default_rng(7)
YY, XX = np.mgrid[0:S, 0:S].astype(np.float32)


def vnoise(cells, seed):
    """Bruit de valeur périodique lissé (S x S)."""
    g = np.random.default_rng(seed).random((cells, cells)).astype(np.float32)
    fx = XX / S * cells
    fy = YY / S * cells
    x0 = np.floor(fx).astype(int); y0 = np.floor(fy).astype(int)
    tx = fx - x0; ty = fy - y0
    tx = tx * tx * (3 - 2 * tx); ty = ty * ty * (3 - 2 * ty)
    x1 = (x0 + 1) % cells; y1 = (y0 + 1) % cells
    x0 %= cells; y0 %= cells
    a = g[y0, x0]; b = g[y0, x1]; c = g[y1, x0]; d = g[y1, x1]
    return (a + (b - a) * tx) * (1 - ty) + (c + (d - c) * tx) * ty


def fbm(cells, seed, octaves=5):
    s = np.zeros((S, S), np.float32); amp = 0.5; norm = 0
    for o in range(octaves):
        s += vnoise(cells * 2 ** o, seed + o * 17) * amp
        norm += amp; amp *= 0.5
    return s / norm


def flat_normal():
    n = np.zeros((S, S, 3), np.float32); n[..., 2] = 1
    return n


def normal_from_height(h, strength):
    dx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5
    dy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5
    n = np.dstack([-dx * strength, dy * strength, np.ones_like(h)])
    return n / np.linalg.norm(n, axis=2, keepdims=True)


def blend_normals(a, b):
    """Mélange « whiteout » de deux cartes de normales."""
    n = np.dstack([a[..., 0] + b[..., 0], a[..., 1] + b[..., 1], a[..., 2] * b[..., 2]])
    return n / np.linalg.norm(n, axis=2, keepdims=True).clip(1e-4)


def box(h, x0, y0, x1, y1, height, bevel=4):
    """Panneau en relief à bords chanfreinés dans une carte de hauteur."""
    xm = np.minimum(XX - x0, x1 - 1 - XX); ym = np.minimum(YY - y0, y1 - 1 - YY)
    d = np.minimum(xm, ym)
    inside = (XX >= x0) & (XX < x1) & (YY >= y0) & (YY < y1)
    v = np.clip(d / max(bevel, 1), 0, 1) * height
    h[inside] = np.maximum(h[inside], v[inside]) if height > 0 else np.minimum(h[inside], v[inside])


def groove(h, col, y0=None, y1=None, x0=None, x1=None, depth=0.6, width=3, darken=0.45):
    """Rainure horizontale (y0/y1) ou verticale (x0/x1) : creuse la hauteur et assombrit la couleur."""
    if y0 is not None:
        m = (YY >= y0) & (YY < y0 + width)
    else:
        m = (XX >= x0) & (XX < x0 + width)
    h[m] -= depth
    col[m] *= darken


def stripes(col, h, y0, y1, period=48, wear_seed=3):
    """Bandes de danger jaunes et noires, peinture usée laissant voir le métal."""
    band = (YY >= y0) & (YY < y1)
    diag = ((XX + YY) // (period // 2)) % 2 == 0
    paint = np.where(diag[..., None], np.array([0.86, 0.66, 0.08]), np.array([0.06, 0.06, 0.06]))
    wear = fbm(8, wear_seed) > 0.62
    m = band & ~wear
    col[m] = col[m] * 0.25 + paint[m] * 0.75
    h[band] += 0.15


def rect(img, x0, y0, x1, y1, c):
    img[y0:y1, x0:x1] = c


def load_font():
    src = open(FONT_KT, encoding="utf-8").read()
    return {m.group(1): m.group(2) for m in re.finditer(r"'(.)' to \"([0-9A-F]{16})\"", src)}


FONT = load_font()


def text(img, s, x, y, scale, c):
    for ch in s:
        rows = FONT.get(ch, FONT["?"])
        for r in range(8):
            bits = int(rows[r * 2:r * 2 + 2], 16)
            for cx in range(5):
                if bits & (0x10 >> cx):
                    img[y + r * scale:y + (r + 1) * scale, x + cx * scale:x + (cx + 1) * scale] = c
        x += 6 * scale


def save(name, col, nrm, gloss, emis=None):
    os.makedirs(OUT, exist_ok=True)
    c8 = (np.clip(col, 0, 1) * 255 + 0.5).astype(np.uint8)
    Image.fromarray(c8).save(os.path.join(OUT, f"{name}_d.jpg"), quality=88, optimize=True)
    n = nrm / np.linalg.norm(nrm, axis=2, keepdims=True).clip(1e-4)
    packed = np.dstack([n[..., 0] * 0.5 + 0.5, n[..., 1] * 0.5 + 0.5, np.clip(gloss, 0, 1)])
    Image.fromarray((packed * 255 + 0.5).astype(np.uint8)).save(os.path.join(OUT, f"{name}_n.jpg"), quality=92, optimize=True)
    if emis is not None:
        e8 = (np.clip(emis, 0, 1) * 255 + 0.5).astype(np.uint8)
        Image.fromarray(e8).save(os.path.join(OUT, f"{name}_e.jpg"), quality=90, optimize=True)
    print("ok", name)


def grade(col, tint=(1, 1, 1), gain=1.0, sat=1.0):
    g = col.mean(axis=2, keepdims=True)
    c = g + (col - g) * sat
    return np.clip(c * np.array(tint, np.float32) * gain, 0, 1)


# ----------------------------------------------------------------------------- matériaux

def tech():
    col = grade(photo("metal_plate", repeat=2), (0.86, 0.92, 1.0), 1.05, 0.6)
    h = np.zeros((S, S), np.float32)
    emis = np.zeros((S, S, 3), np.float32)
    box(h, 8, 8, S - 8, 168, 0.8, 10)
    box(h, 8, S - 168, S - 8, S - 8, 0.8, 10)
    rect(col, 0, 176, S, S - 176, col[176:S - 176] * 0.35)
    h[176:S - 176] -= 0.6
    for i in range(6):
        x = 32 + i * 80
        rect(col, x, 236, x + 40, 276, np.array([0.05, 0.08, 0.1]))
        if i % 2 == 0:
            rect(emis, x + 4, 240, x + 36, 272, np.array([0.25, 0.8, 1.0]))
    for (x, y) in [(20, 20), (S - 28, 20), (20, 148), (S - 28, 148), (20, S - 156), (S - 28, S - 156), (20, S - 28), (S - 28, S - 28)]:
        box(h, x, y, x + 8, y + 8, 0.9, 3)
    nrm = blend_normals(photo_normal("metal_plate", 2), normal_from_height(h, 2.5))
    gloss = photo_gloss("metal_plate", 2) * 0.8
    save("tech", col, nrm, gloss, emis)


def rock():
    col = grade(photo("cliff_side"), (1.08, 0.96, 0.74), 0.95, 0.75)
    nrm = photo_normal("cliff_side")
    save("rock", col, nrm, photo_gloss("cliff_side") * 0.25)


def metal_base(asset="metal_plate_02", repeat=2, tint=(0.9, 0.93, 1.0), gain=1.15):
    return grade(photo(asset, repeat=repeat), tint, gain, 0.5), photo_normal(asset, repeat), photo_gloss(asset, repeat)


def computer():
    col, pn, gloss = metal_base(gain=0.55)
    h = np.zeros((S, S), np.float32)
    emis = np.zeros((S, S, 3), np.float32)
    box(h, 40, 40, S - 40, 290, -0.8, 6)
    rect(col, 52, 52, S - 52, 278, np.array([0.02, 0.04, 0.03]))
    r = np.random.default_rng(11)
    for line in range(9):
        n = r.integers(60, 340)
        y = 70 + line * 22
        for x in range(72, 72 + n, 8):
            if r.random() > 0.2:
                rect(emis, x, y, x + 6, y + 8, np.array([0.25, 0.95, 0.5]) * 0.9)
    xs = np.arange(72, S - 72)
    ys = (250 + np.sin(xs * 0.06) * 14).astype(int)
    for x, y in zip(xs, ys):
        emis[y:y + 3, x] = np.array([0.3, 0.85, 1.0])
    gloss[52:278, 52:S - 52] = 0.9
    cols = [np.array([1, 0.2, 0.15]), np.array([1, 0.8, 0.1]), np.array([0.2, 1, 0.3])]
    for i in range(8):
        x = 60 + i * 50
        box(h, x, 320, x + 30, 350, 0.6, 4)
        rect(emis, x + 4, 324, x + 26, 346, cols[i % 3] * 0.8)
    box(h, 40, 390, S - 40, 470, -0.5, 4)
    for x in range(56, S - 56, 16):
        box(h, x, 400, x + 12, 460, 0.7, 3)
    nrm = blend_normals(pn, normal_from_height(h, 2.5))
    save("computer", col, nrm, gloss, emis)


def pipes():
    base = grade(photo("rusty_metal_02", repeat=2), (1, 1, 1), 1.0, 0.9)
    pn = photo_normal("rusty_metal_02", 2)
    col = np.full((S, S, 3), 0.05, np.float32)
    h = np.zeros((S, S), np.float32)
    gloss = np.full((S, S), 0.1, np.float32)
    for x0, w, tint in [(16, 128, (1.0, 0.62, 0.38)), (176, 144, (0.75, 0.78, 0.82)), (352, 128, (1.0, 0.62, 0.38))]:
        u = (XX[:, x0:x0 + w] - x0 + 0.5) / w
        prof = np.sqrt(np.clip(np.sin(u * np.pi), 0, 1))
        h[:, x0:x0 + w] = prof * 3
        shade = 0.35 + 0.75 * prof
        col[:, x0:x0 + w] = base[:, x0:x0 + w] * np.array(tint) * shade[..., None]
        gloss[:, x0:x0 + w] = 0.55
        for fy in (60, 320):
            h[fy:fy + 36, x0 - 6:x0 + w + 6] += 0.6
            col[fy:fy + 36, x0 - 6:x0 + w + 6] *= 1.15
    nrm = blend_normals(pn, normal_from_height(h, 3.0))
    save("pipes", col, nrm, gloss)


def hazard():
    col, pn, gloss = metal_base()
    h = np.zeros((S, S), np.float32)
    box(h, 0, 0, S, 168, 0.6, 8); box(h, 0, S - 168, S, S, 0.6, 8)
    stripes(col, h, 176, S - 176, 64)
    nrm = blend_normals(pn, normal_from_height(h, 2.5))
    save("hazard", col, nrm, gloss * 0.7)


def flesh_layer(col, h, gloss, emis, coverage, seed=51):
    n = fbm(4, seed)
    v = fbm(8, seed + 6)
    mask = np.clip((n - (1 - coverage)) * 8, 0, 1)
    fl = np.dstack([0.42 + 0.3 * n, 0.06 + 0.08 * n, 0.09 + 0.1 * n])
    vein = np.abs(v - 0.5) < 0.025
    fl[vein] = np.array([0.18, 0.02, 0.1])
    col[:] = col * (1 - mask[..., None]) + fl * mask[..., None]
    h += mask * (n * 3 + fbm(16, seed + 9) * 1.5) - vein * 0.5 * mask
    gloss[:] = gloss * (1 - mask) + 0.75 * mask
    r = np.random.default_rng(seed)
    for i in range(int(5 * coverage) + 1):
        cx, cy = r.uniform(20, S - 20, 2); rad = r.uniform(6, 14)
        d = np.sqrt((XX - cx) ** 2 + (YY - cy) ** 2)
        m = (d < rad) & (mask > 0.5)
        k = np.clip(1 - d / rad, 0, 1)
        h += np.where(m, k * 2, 0)
        col[m] = np.array([0.75, 0.8, 0.3]) * 0.6
        emis[m] = (np.array([0.35, 0.45, 0.08]) * k[..., None])[m]


def flesh():
    col = np.zeros((S, S, 3), np.float32); h = np.zeros((S, S), np.float32)
    gloss = np.zeros((S, S), np.float32); emis = np.zeros((S, S, 3), np.float32)
    flesh_layer(col, h, gloss, emis, 1.0)
    save("flesh", col, normal_from_height(h, 6.0), gloss, emis)


def crate(side):
    if side:
        col = grade(photo("container_side"), (0.62, 0.75, 0.45), 0.9, 0.7)
        pn = photo_normal("container_side"); gloss = photo_gloss("container_side") * 0.6
    else:
        col = np.rot90(grade(photo("container_side"), (0.62, 0.75, 0.45), 0.9, 0.7)).copy()
        pn0 = np.rot90(photo_normal("container_side")).copy()
        pn = np.dstack([-pn0[..., 1], pn0[..., 0], pn0[..., 2]])
        gloss = np.rot90(photo_gloss("container_side")).copy() * 0.6
    h = np.zeros((S, S), np.float32)
    b = 36
    h[:b, :] += 1; h[-b:, :] += 1; h[:, :b] += 1; h[:, -b:] += 1
    for m in [(slice(0, b), slice(None)), (slice(S - b, S), slice(None)), (slice(None), slice(0, b)), (slice(None), slice(S - b, S))]:
        col[m] = col[m] * 0.75 + np.array([0.12, 0.14, 0.1]) * 0.25
    if side:
        text(col, "Q7-IO", 150, 220, 9, np.array([0.85, 0.85, 0.75]))
    nrm = blend_normals(pn, normal_from_height(h, 3.0))
    save("crate" if side else "crate_top", col, nrm, gloss)


def exit_tex():
    col = grade(photo("metal_plate", repeat=2), (0.86, 0.92, 1.0), 0.75, 0.6)
    h = np.zeros((S, S), np.float32); emis = np.zeros((S, S, 3), np.float32)
    box(h, 32, 48, S - 32, 260, -0.7, 6)
    rect(col, 40, 56, S - 40, 252, np.array([0.02, 0.03, 0.02]))
    text(emis, "SORTIE", 76, 110, 10, np.array([0.3, 1.0, 0.4]))
    for i in range(70):
        rect(emis, 216 - i, 330 + i, 296 + i, 333 + i, np.array([0.3, 1.0, 0.4]))
    rect(emis, 226, 280, 286, 330, np.array([0.3, 1.0, 0.4]))
    nrm = blend_normals(photo_normal("metal_plate", 2), normal_from_height(h, 2.5))
    gloss = photo_gloss("metal_plate", 2) * 0.8
    gloss[56:252, 40:S - 40] = 0.9
    save("exit", col, nrm, gloss, emis)


def door(name, light):
    col = grade(photo("painted_metal_shutter"), (0.78, 0.84, 0.95), 0.85, 0.35)
    pn = photo_normal("painted_metal_shutter"); gloss = photo_gloss("painted_metal_shutter") * 0.7
    h = np.zeros((S, S), np.float32); emis = np.zeros((S, S, 3), np.float32)
    stripes(col, h, S - 64, S, 64)
    h[:, S // 2 - 3:S // 2 + 3] -= 1.0
    col[:, S // 2 - 3:S // 2 + 3] *= 0.3
    box(h, 16, 224, S - 16, 288, 0.7, 6)
    rect(col, 16, 224, S - 16, 288, col[224:288, 16:S - 16] * 0.5)
    if light is None:
        rect(emis, S // 2 - 40, 244, S // 2 + 40, 268, np.array([0.3, 0.85, 1.0]))
    else:
        c = np.array(light)
        rect(emis, 24, 238, S - 24, 274, c * 0.9)
        rect(emis, 0, 0, 10, S, c * 0.6); rect(emis, S - 10, 0, S, S, c * 0.6)
    nrm = blend_normals(pn, normal_from_height(h, 3.0))
    save(name, col, nrm, gloss, emis)


def floor_tile():
    col = grade(photo("concrete_floor_worn_001"), (0.95, 0.96, 1.0), 0.95, 0.6)
    h = np.zeros((S, S), np.float32)
    for k in range(0, S, S // 2):
        groove(h, col, y0=k, width=4, depth=1.0, darken=0.35)
        groove(h, col, x0=k, width=4, depth=1.0, darken=0.35)
    nrm = blend_normals(photo_normal("concrete_floor_worn_001"), normal_from_height(h, 2.0))
    save("floor_tile", col, nrm, photo_gloss("concrete_floor_worn_001") * 0.55)


def grate():
    col = grade(photo("metal_grate_rusty", repeat=2), (1, 1, 1), 1.0, 0.8)
    save("floor_grate", col, photo_normal("metal_grate_rusty", 2), photo_gloss("metal_grate_rusty", 2) * 0.6)


def plate():
    col, pn, gloss = metal_base(tint=(0.92, 0.94, 1.0), gain=1.0)
    h = np.zeros((S, S), np.float32)
    for cy in range(0, S, 32):
        for cx in range(0, S, 32):
            ox = cx + (16 if (cy // 32) % 2 else 0)
            for i in range(10):
                x = (ox + 6 + i) % S; y = cy + 20 - i
                h[y:y + 3, x:x + 3] += 1
    nrm = blend_normals(pn, normal_from_height(h, 1.5))
    save("floor_plate", col, nrm, gloss)


def step():
    col, pn, gloss = metal_base()
    h = np.zeros((S, S), np.float32)
    stripes(col, h, 0, 80, 48)
    h[80:84] -= 1; col[80:84] *= 0.3
    nrm = blend_normals(pn, normal_from_height(h, 2.5))
    save("step", col, nrm, gloss * 0.7)


def ceil(light):
    col = grade(photo("concrete_panels"), (0.92, 0.94, 1.0), 0.6, 0.4)
    h = np.zeros((S, S), np.float32)
    emis = np.zeros((S, S, 3), np.float32) if light else None
    if light:
        box(h, 96, 96, S - 96, S - 96, -1.0, 8)
        rect(col, 104, 104, S - 104, S - 104, np.array([0.9, 0.92, 0.95]))
        rect(emis, 112, 112, S - 112, S - 112, np.array([0.95, 0.97, 1.0]))
        for x in range(112, S - 112, 40):
            rect(emis, x, 112, x + 3, S - 112, np.array([0.6, 0.62, 0.66]))
    else:
        for y in range(300, 440, 24):
            box(h, 300, y, 470, y + 12, -0.8, 2)
            rect(col, 302, y + 2, 468, y + 10, np.array([0.03, 0.03, 0.035]))
    nrm = blend_normals(photo_normal("concrete_panels"), normal_from_height(h, 2.5))
    save("ceil_light" if light else "ceil", col, nrm, photo_gloss("concrete_panels") * 0.3, emis)


def lava():
    n = fbm(4, 101); m = fbm(8, 107)
    t = np.clip(n * 1.3 - 0.15 + (m - 0.5) * 0.3, 0, 1)
    crust = np.dstack([0.12 + 0.1 * (1 - t), 0.05 + 0.03 * (1 - t), 0.03 + 0 * t])
    hot = np.dstack([np.full_like(t, 1.0), 0.25 + 0.6 * t, 0.03 + 0.3 * t ** 2])
    k = np.clip((t - 0.35) * 2.2, 0, 1)
    col = crust * (1 - k[..., None]) + hot * 0.4 * k[..., None]
    emis = hot * (k ** 1.5)[..., None]
    h = (1 - k) * 2 + fbm(16, 109)
    save("lava", col, normal_from_height(h, 4.0), (1 - k) * 0.2 + 0.1, emis)


def ground():
    col = grade(photo("dry_ground_rocks"), (1.1, 0.98, 0.7), 0.95, 0.8)
    sulf = fbm(4, 113)
    mask = np.clip((sulf - 0.55) * 4, 0, 1)[..., None]
    col = col * (1 - mask * 0.35) + np.array([0.78, 0.68, 0.3]) * mask * 0.35
    save("ground", col, photo_normal("dry_ground_rocks"), photo_gloss("dry_ground_rocks") * 0.25)


def floor_flesh():
    col = grade(photo("concrete_floor_worn_001"), (0.95, 0.96, 1.0), 0.95, 0.6)
    h = np.zeros((S, S), np.float32)
    gloss = photo_gloss("concrete_floor_worn_001") * 0.55
    emis = np.zeros((S, S, 3), np.float32)
    flesh_layer(col, h, gloss, emis, 0.55)
    nrm = blend_normals(photo_normal("concrete_floor_worn_001"), normal_from_height(h, 6.0))
    save("floor_flesh", col, nrm, gloss, emis)


def white():
    save("white", np.ones((S, S, 3), np.float32) * 0.92, flat_normal(), np.full((S, S), 0.35))


def skin():
    n = fbm(8, 121); w = fbm(32, 125, 3)
    col = np.dstack([0.72 + 0.22 * n, 0.70 + 0.2 * n, 0.70 + 0.2 * n])
    spots = fbm(16, 127) > 0.66
    col[spots] *= 0.7
    h = n * 3 + w * 1.2 + spots * 0.6
    wr = np.abs(np.sin((YY + n * 60) * 0.12)) < 0.12
    h -= wr * 0.4
    save("skin", col, normal_from_height(h, 5.0), 0.55 + 0.35 * n)


def metal():
    col, pn, gloss = metal_base("metal_plate_02", 2, (0.85, 0.87, 0.9), 1.25)
    col = grade(col, (1, 1, 1), 1.0, 0.1)
    save("metal", col, pn, np.clip(gloss * 1.2 + 0.2, 0, 1))


def zombie_skin():
    """Peau de zombie : livide, marbrée, veines sombres, ecchymoses, plaies sanglantes luisantes."""
    n = fbm(6, 201); m = fbm(12, 205); v = fbm(10, 209)
    col = np.dstack([0.58 + 0.12 * n, 0.6 + 0.1 * n, 0.52 + 0.08 * n])
    bruise = np.clip((fbm(4, 213) - 0.6) * 4, 0, 1)
    col = col * (1 - bruise[..., None] * 0.5) + np.array([0.35, 0.22, 0.32]) * bruise[..., None] * 0.5
    vein = np.abs(v - 0.5) < 0.012
    col[vein] = col[vein] * 0.55 + np.array([0.12, 0.2, 0.18]) * 0.45
    wound = np.clip((fbm(5, 217) - 0.68) * 6, 0, 1)
    col = col * (1 - wound[..., None]) + np.array([0.32, 0.03, 0.03]) * wound[..., None]
    # Coulures de sang verticales
    drip = (vnoise(64, 221) > 0.86) & (fbm(8, 223) > 0.55)
    col[drip] = col[drip] * 0.4 + np.array([0.3, 0.02, 0.02]) * 0.6
    h = n * 2 + m * 1.2 + vein * 0.6 - wound * 1.5
    gloss = 0.3 + 0.6 * wound + 0.2 * drip
    save("zskin", col, normal_from_height(h, 5.0), gloss)


def cloth():
    """Tissu usé et taché (base photo), teinté par pièce de vêtement en jeu."""
    col = grade(photo("denim_fabric", repeat=2), (1, 1, 1), 1.25, 0.0)
    stain = np.clip((fbm(4, 231) - 0.55) * 4, 0, 1)
    dirt = np.clip((fbm(8, 233) - 0.5) * 3, 0, 1)
    col = col * (1 - dirt[..., None] * 0.35)
    col = col * (1 - stain[..., None] * 0.75) + np.array([0.28, 0.02, 0.02]) * stain[..., None] * 0.75
    save("cloth", col, photo_normal("denim_fabric", 2), photo_gloss("denim_fabric", 2) * 0.3 + stain * 0.4)


if __name__ == "__main__":
    zombie_skin(); cloth()
    tech(); rock(); computer(); pipes(); hazard(); flesh(); crate(True); crate(False); exit_tex()
    door("door", None); door("door_red", (1.0, 0.15, 0.1)); door("door_blue", (0.2, 0.45, 1.0)); door("door_yellow", (1.0, 0.85, 0.15))
    floor_tile(); grate(); plate(); step(); ceil(False); ceil(True); lava(); ground(); floor_flesh(); white(); skin(); metal()
