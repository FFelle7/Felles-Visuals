"""Builds the Vanguard Shield: its mesh and its pixel texture.

    python tools/vanguard_shield.py                 writes the game assets
    python tools/vanguard_shield.py preview out.png also renders rear, 3/4, side and front views

Coordinates are the player's torso space in blocks: x across, y down from the neck, z away from the back, with z = 0
just clear of the back surface. Every number that shapes the shield is in the block below.
"""
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/fellesvisuals"
MESH_FILE = ROOT / "models/vanguard_shield.mesh"
TEXTURE_FILE = ROOT / "textures/cosmetics/vanguard_shield.png"

# ---- proportions -----------------------------------------------------------------------------------------------
HALF_WIDTH = 0.310          # the torso is 0.25 either side
CURVE = 0.040               # how far the middle stands off compared with the edges
SLAB = 0.040                # body thickness
RIM_RAISE = 0.024           # how far the rim stands above the face
RIM_WIDTH = 0.054
BEVEL = 0.014
PLATE_RAISE = 0.012         # the riveted plates on the rim
PLATE_GAP = 0.014           # the dark seam between two plates
RIVET_SIZE = 0.0105
# The right half of the outline, from the middle of the top to the point; the left half is its mirror image.
HALF_OUTLINE = ((0.0, 0.000), (0.058, 0.012), (0.072, 0.040), (0.140, 0.048), (0.236, 0.040), (0.302, 0.068),
                (0.312, 0.160), (0.306, 0.290), (0.284, 0.415), (0.236, 0.525), (0.160, 0.630), (0.080, 0.705),
                (0.0, 0.752))
STAR_CENTRE, STAR_OUT, STAR_IN = (0.0, 0.262), 0.098, 0.040

# ---- texture: a 256 px atlas of 64 px material squares ---------------------------------------------------------
SPAN = 0.78                 # blocks covered by one square: about 82 px a block
FACE, RIM, EDGE, PLATE, BLADE, STAR, SPINE, GROOVE, BACK, LEATHER, RIVET, GLOW = range(12)
COLOURS = {
    FACE: (70, 76, 84), RIM: (128, 135, 144), EDGE: (226, 231, 238), PLATE: (178, 185, 194), BLADE: (206, 212, 221),
    STAR: (240, 244, 249), SPINE: (188, 195, 204), GROOVE: (32, 36, 40), BACK: (72, 75, 80),
    LEATHER: (55, 40, 28), RIVET: (238, 242, 247), GLOW: (96, 255, 150),
}

triangles = []   # (material, shade, [(x, y, z, u, v)] * 3, normal)


def bend(x):
    """The convex curve: the middle stands furthest off the back."""
    return CURVE * max(0.0, 1.0 - (x / HALF_WIDTH) ** 2)


def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def unit(a):
    length = math.sqrt(dot(a, a)) or 1.0
    return (a[0] / length, a[1] / length, a[2] / length)


def uv(material, x, y, z):
    column, row = material % 4, material // 4
    u = ((x + z * 0.7 + SPAN / 2) / SPAN) % 1.0
    v = ((y + z * 0.7 + 0.03) / SPAN) % 1.0
    return (column + 0.004 + u * 0.992) / 4, (row + 0.004 + v * 0.992) / 4


def tri(p0, p1, p2, material, shade, facing, bent=True):
    """A triangle whose front faces `facing`. Points are (x, y, z before the bend)."""
    if bent:
        p0, p1, p2 = [(p[0], p[1], p[2] + bend(p[0])) for p in (p0, p1, p2)]
    normal = cross(sub(p1, p0), sub(p2, p0))
    if dot(normal, normal) < 1e-14:
        return
    if dot(normal, facing) < 0:
        p1, p2 = p2, p1
        normal = (-normal[0], -normal[1], -normal[2])
    shades = shade if isinstance(shade, (tuple, list)) else (shade,) * 3
    if material == GLOW:
        shades = tuple(-abs(s) for s in shades)   # a negative shade tells the game to draw it at full brightness
    triangles.append((material, shades, [(*p, *uv(material, *p)) for p in (p0, p1, p2)], unit(normal)))


def quad(a, b, c, d, material, shade, facing, bent=True):
    shades = shade if isinstance(shade, (tuple, list)) else (shade,) * 4
    tri(a, b, c, material, (shades[0], shades[1], shades[2]), facing, bent)
    tri(a, c, d, material, (shades[0], shades[2], shades[3]), facing, bent)


# ---- outlines --------------------------------------------------------------------------------------------------

def outline():
    """Clockwise on screen from the middle of the top: down the right side to the point and back up the left."""
    half = []
    for a, b in zip(HALF_OUTLINE, HALF_OUTLINE[1:]):
        steps = max(1, int(math.ceil(math.hypot(b[0] - a[0], b[1] - a[1]) / 0.045)))
        half += [(a[0] + (b[0] - a[0]) * i / steps, a[1] + (b[1] - a[1]) * i / steps) for i in range(steps)]
    half.append(HALF_OUTLINE[-1])
    return half + [(-x, y) for x, y in reversed(half[1:-1])]


def area(points):
    return sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(points, points[1:] + points[:1])) / 2


def inset(points, distance):
    """The same number of points moved inward by `distance` (mitred, with sharp corners held back)."""
    sign = 1.0 if area(points) > 0 else -1.0
    n = len(points)
    result = []
    for i, p in enumerate(points):
        a, b = points[i - 1], points[(i + 1) % n]
        normals = []
        for q, r in ((a, p), (p, b)):
            dx, dy = r[0] - q[0], r[1] - q[1]
            length = math.hypot(dx, dy) or 1.0
            normals.append((-dy / length * sign, dx / length * sign))
        mx, my = normals[0][0] + normals[1][0], normals[0][1] + normals[1][1]
        length = math.hypot(mx, my) or 1.0
        mx, my = mx / length, my / length
        cos = max(0.55, mx * normals[1][0] + my * normals[1][1])
        result.append((p[0] + mx * distance / cos, p[1] + my * distance / cos))
    return result


def loop_strip(a, za, b, zb, material, shade_a, shade_b, outward):
    """Quads between two outlines with the same number of points; `outward` says which way the faces look."""
    n = len(a)
    for i in range(n):
        j = (i + 1) % n
        ex, ey = a[j][0] - a[i][0], a[j][1] - a[i][1]
        sign = 1.0 if area(a) > 0 else -1.0
        side = unit((ey * sign, -ex * sign, 0))
        facing = (side[0] * outward[0], side[1] * outward[0], outward[1])
        quad((*a[i], za), (*a[j], za), (*b[j], zb), (*b[i], zb), material, (shade_a, shade_a, shade_b, shade_b), facing)


def scan(points, x):
    """Where a vertical line at x enters and leaves the outline."""
    ys = []
    for a, b in zip(points, points[1:] + points[:1]):
        if (a[0] - x) * (b[0] - x) <= 0 and a[0] != b[0]:
            ys.append(a[1] + (b[1] - a[1]) * (x - a[0]) / (b[0] - a[0]))
    return (min(ys), max(ys)) if ys else (0.0, 0.0)


def fill(points, z, material, shade, facing, columns=30):
    left, right = min(p[0] for p in points), max(p[0] for p in points)
    xs = sorted({left + (right - left) * i / columns for i in range(columns + 1)} | {0.0})
    xs = [min(right - 1e-5, max(left + 1e-5, x)) for x in xs]
    for x0, x1 in zip(xs, xs[1:]):
        t0, b0 = scan(points, x0)
        t1, b1 = scan(points, x1)
        rows = 8
        for r in range(rows):
            f0, f1 = r / rows, (r + 1) / rows
            quad((x0, t0 + (b0 - t0) * f0, z), (x1, t1 + (b1 - t1) * f0, z),
                 (x1, t1 + (b1 - t1) * f1, z), (x0, t0 + (b0 - t0) * f1, z), material, shade, facing)


# ---- raised relief ---------------------------------------------------------------------------------------------

def ear_clip(points):
    indices = list(range(len(points)))
    if area(points) < 0:
        indices.reverse()
    result = []

    def inside(p, a, b, c):
        def s(q, r):
            return (p[0] - r[0]) * (q[1] - r[1]) - (q[0] - r[0]) * (p[1] - r[1])
        d = (s(a, b), s(b, c), s(c, a))
        return not (min(d) < -1e-12 and max(d) > 1e-12)

    guard = 0
    while len(indices) > 3 and guard < 2000:
        guard += 1
        for k in range(len(indices)):
            i, j, l = indices[k - 1], indices[k], indices[(k + 1) % len(indices)]
            a, b, c = points[i], points[j], points[l]
            if (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]) <= 0:
                continue
            if any(inside(points[m], a, b, c) for m in indices if m not in (i, j, l)):
                continue
            result.append((a, b, c))
            indices.pop(k)
            break
        else:
            break
    if len(indices) == 3:
        result.append(tuple(points[i] for i in indices))
    return result


def extrude(points, z0, z1, material, shade=1.0, bevel=0.004, side_material=None):
    """A plate raised from z0 to z1 with chamfered sides: the shield's sculpted relief."""
    top = inset(points, bevel)
    loop_strip(points, z0, top, z1, side_material if side_material is not None else material, shade * 0.55, shade * 0.95,
               (0.8, 0.6))
    for a, b, c in ear_clip(top):
        tri((*a, z1), (*b, z1), (*c, z1), material, shade, (0, 0, 1))


def mirrored(points):
    return [(-x, y) for x, y in reversed(points)]


def ribbon(points, width):
    """A polyline given a width, as a polygon."""
    left, right = [], []
    for i, p in enumerate(points):
        a, b = points[max(i - 1, 0)], points[min(i + 1, len(points) - 1)]
        dx, dy = b[0] - a[0], b[1] - a[1]
        length = math.hypot(dx, dy) or 1.0
        nx, ny = -dy / length * width / 2, dx / length * width / 2
        left.append((p[0] + nx, p[1] + ny))
        right.append((p[0] - nx, p[1] - ny))
    return left + right[::-1]


def along(points, s):
    """The point s segments along a closed outline."""
    i = int(math.floor(s))
    f = s - i
    a, b = points[i % len(points)], points[(i + 1) % len(points)]
    return (a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f)


def rivet(x, y, z, size=RIVET_SIZE):
    base = [(x, y - size, z), (x + size, y, z), (x, y + size, z), (x - size, y, z)]
    apex = (x, y, z + size * 1.1)
    for i in range(4):
        p, q = base[i], base[(i + 1) % 4]
        tri(p, q, apex, RIVET, (0.62, 0.62, 1.0), ((p[0] + q[0]) / 2 - x, (p[1] + q[1]) / 2 - y, 0.01))


def plates(outer, inner, z):
    """The rim's armour: separate riveted plates with a dark seam between them."""
    lengths = [math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(outer, outer[1:] + outer[:1])]
    total = sum(lengths)

    def index_at(distance):
        distance %= total
        for i, length in enumerate(lengths):
            if distance <= length:
                return i + distance / (length or 1.0)
            distance -= length
        return 0.0

    def height_at(y_target):
        # How far along the right-hand side the outline first reaches this height.
        travelled = 0.0
        for i, length in enumerate(lengths):
            if outer[i][1] <= y_target <= outer[(i + 1) % len(outer)][1]:
                f = (y_target - outer[i][1]) / ((outer[(i + 1) % len(outer)][1] - outer[i][1]) or 1.0)
                return travelled + length * f
            travelled += length
        return travelled

    # Seams: either side of the top, at the shoulders, half way down, low down and at the point.
    right = [0.070, height_at(0.095), height_at(0.300), height_at(0.520), total / 2]
    seams = sorted(set([d for d in right] + [total - d for d in right]))
    for start, end in zip(seams, seams[1:] + [seams[0] + total]):
        a, b = start + PLATE_GAP / 2, end - PLATE_GAP / 2
        if b - a < 0.04:
            continue
        s0, s1 = index_at(a), index_at(b)
        if s1 < s0:
            s1 += len(outer)
        stops = [s0] + [float(i) for i in range(int(math.floor(s0)) + 1, int(math.ceil(s1)))] + [s1]
        polygon = [along(outer, s) for s in stops] + [along(inner, s) for s in reversed(stops)]
        extrude(polygon, z, z + PLATE_RAISE, PLATE, 1.0, 0.006, EDGE)
        for share in (0.20, 0.80):
            s = index_at(a + (b - a) * share)
            p, q = along(outer, s), along(inner, s)
            rivet((p[0] + q[0]) / 2, (p[1] + q[1]) / 2, z + PLATE_RAISE)


def build():
    face_z = SLAB
    rim_z = SLAB + RIM_RAISE
    edge = outline()
    lip = inset(edge, 0.010)
    rim_in = inset(edge, RIM_WIDTH)
    face_edge = inset(edge, RIM_WIDTH + BEVEL)

    # The slab, its chamfered outer edge, the rim and the slope down to the recessed face.
    fill(edge, 0.0, BACK, 0.75, (0, 0, -1), columns=22)
    loop_strip(edge, 0.0, edge, rim_z - 0.012, RIM, 0.55, 0.75, (1.0, 0.0))
    loop_strip(edge, rim_z - 0.012, lip, rim_z, EDGE, 0.80, 0.95, (0.7, 0.7))
    loop_strip(lip, rim_z, rim_in, rim_z, RIM, 0.85, 0.80, (0.0, 1.0))
    loop_strip(rim_in, rim_z, face_edge, face_z, EDGE, 0.78, 0.40, (-0.6, 0.8))
    fill(face_edge, face_z, FACE, 0.95, (0, 0, 1))
    plates(inset(edge, 0.007), inset(edge, RIM_WIDTH - 0.004), rim_z)

    # ---- the glowing inlays, each sunk in a dark socket
    inlays = (((0.056, 0.152), (0.128, 0.136), (0.196, 0.142), (0.226, 0.174)),
              ((0.232, 0.190), (0.232, 0.218)),
              ((0.212, 0.374), (0.188, 0.458), (0.130, 0.548), (0.078, 0.604)),
              ((0.118, 0.378), (0.104, 0.446), (0.064, 0.504)))
    for sign in (1, -1):
        for index, line in enumerate(inlays):
            points = [(sign * x, y) for x, y in line]
            extrude(ribbon(points, 0.034 if index != 1 else 0.028), face_z, face_z + 0.004, GROOVE, 0.9, 0.003)
            extrude(ribbon(points, 0.017 if index != 1 else 0.013), face_z + 0.004, face_z + 0.009, GLOW, 1.0, 0.003)

    # ---- the winged crossbar running out from the star
    upper = [(0.060, 0.232), (0.150, 0.220), (0.262, 0.204), (0.214, 0.246), (0.268, 0.258), (0.196, 0.280),
             (0.120, 0.286), (0.062, 0.294)]
    lower = [(0.044, 0.300), (0.130, 0.306), (0.214, 0.330), (0.150, 0.334), (0.172, 0.360), (0.100, 0.344),
             (0.034, 0.324)]
    for flip in (False, True):
        extrude(mirrored(upper) if flip else upper, face_z, face_z + 0.020, BLADE, 1.0, 0.007, SPINE)
        extrude(mirrored(lower) if flip else lower, face_z, face_z + 0.015, SPINE, 0.92, 0.005, SPINE)
        sign = -1 if flip else 1
        rivet(sign * 0.150, 0.252, face_z + 0.020, 0.0085)

    # ---- the spine to the point and the bar up to the boss
    spine = [(-0.032, 0.310), (0.032, 0.310), (0.027, 0.555), (0.015, 0.690), (0.0, 0.722), (-0.015, 0.690),
             (-0.027, 0.555)]
    extrude(spine, face_z, face_z + 0.022, SPINE, 1.0, 0.011)
    extrude([(-0.006, 0.350), (0.006, 0.350), (0.004, 0.668), (-0.004, 0.668)], face_z + 0.022, face_z + 0.028,
            EDGE, 1.0, 0.002)
    for y in (0.430, 0.560):
        rivet(0.0, y, face_z + 0.028, 0.0095)
    neck = [(-0.022, 0.080), (0.022, 0.080), (0.032, 0.188), (-0.032, 0.188)]
    extrude(neck, face_z, face_z + 0.020, SPINE, 1.0, 0.008)

    # ---- the boss that stands at the top
    boss = [(0.050 * math.cos(math.pi / 2 + i * math.pi / 3), 0.050 + 0.050 * math.sin(math.pi / 2 + i * math.pi / 3))
            for i in range(6)]
    extrude(boss, face_z, rim_z + 0.020, PLATE, 1.0, 0.012, EDGE)
    rivet(0.0, 0.050, rim_z + 0.020, 0.019)

    # ---- the star: each point folded along a ridge, so it catches light from either side
    cx, cy = STAR_CENTRE

    def star(out, inner):
        return [(cx + (out if i % 2 == 0 else inner) * math.cos(-math.pi / 2 + i * math.pi / 5),
                 cy + (out if i % 2 == 0 else inner) * math.sin(-math.pi / 2 + i * math.pi / 5)) for i in range(10)]

    base_z = face_z + 0.022
    extrude(star(STAR_OUT + 0.014, STAR_IN + 0.009), face_z, base_z, GROOVE, 0.9, 0.003)
    points = star(STAR_OUT, STAR_IN)
    apex = (cx, cy, base_z + 0.034)
    for i in range(10):
        a, b = points[i], points[(i + 1) % 10]
        tri((*a, base_z + 0.010), (*b, base_z + 0.010), apex, STAR, 1.0 if i % 2 == 0 else 0.62, (0, 0, 1))
        quad((*a, base_z), (*b, base_z), (*b, base_z + 0.010), (*a, base_z + 0.010), STAR, 0.5,
             ((a[0] + b[0]) / 2 - cx, (a[1] + b[1]) / 2 - cy, 0.2))


# ---- the texture -----------------------------------------------------------------------------------------------

def texture():
    rng = random.Random(7)
    atlas = Image.new("RGB", (256, 256), (60, 50, 40))
    for material, base in COLOURS.items():
        size = 64
        tile = Image.new("RGB", (size, size), base)
        pixels = tile.load()
        coarse = [[rng.uniform(-1, 1) for _ in range(10)] for _ in range(10)]

        def blotch(x, y):
            gx, gy = x / size * 8, y / size * 8
            ix, iy = int(gx), int(gy)
            fx, fy = gx - ix, gy - iy
            a = coarse[iy][ix] * (1 - fx) + coarse[iy][ix + 1] * fx
            b = coarse[iy + 1][ix] * (1 - fx) + coarse[iy + 1][ix + 1] * fx
            return a * (1 - fy) + b * fy

        leather = material == LEATHER
        if material == GLOW:
            # An even light with a little flicker in it; no grime on a lamp.
            for y in range(size):
                for x in range(size):
                    factor = 0.94 + rng.uniform(-0.06, 0.06) + blotch(x, y) * 0.08
                    pixels[x, y] = tuple(int(max(0, min(255, c * factor))) for c in base)
            atlas.paste(tile, ((material % 4) * 64, (material // 4) * 64))
            continue
        for y in range(size):
            for x in range(size):
                grain = rng.uniform(-1, 1) * (0.10 if leather else 0.065)
                tone = blotch(x, y)
                factor = 1 + grain + tone * 0.13
                r, g, b = (c * factor for c in base)
                if not leather and tone < -0.28:
                    # Old patina: darker and a little green-brown where grime has sat.
                    depth = min(1.0, (-0.28 - tone) * 2.2)
                    r, g, b = r * (1 - 0.26 * depth), g * (1 - 0.25 * depth), b * (1 - 0.22 * depth)
                pixels[x, y] = tuple(int(max(0, min(255, c))) for c in (r, g, b))
        draw = ImageDraw.Draw(tile)
        if leather:
            for x in (5, 58):
                for y in range(2, size, 6):
                    draw.line([(x, y), (x, y + 2)], fill=(118, 96, 66))
        else:
            light = tuple(min(255, int(c * 1.22) + 8) for c in base)
            dark = tuple(int(c * 0.66) for c in base)
            for _ in range(22 if material in (FACE, RIM, PLATE, BACK) else 9):
                x, y = rng.randrange(size), rng.randrange(size)
                angle = rng.uniform(-0.9, -0.3) if rng.random() < 0.7 else rng.uniform(0.2, 1.2)
                length = rng.randint(2, 6)
                end = (x + math.cos(angle) * length, y + math.sin(angle) * length)
                draw.line([(x, y), end], fill=light)
                draw.line([(x, y + 1), (end[0], end[1] + 1)], fill=dark)
            for _ in range(5 if material in (FACE, PLATE) else 2):
                x, y, r = rng.randrange(4, size - 5), rng.randrange(4, size - 5), rng.choice((1, 2))
                draw.ellipse([x - r, y - r, x + r, y + r], fill=dark)
                draw.line([(x - r, y + r + 1), (x + r, y + r + 1)], fill=light)
        atlas.paste(tile, ((material % 4) * 64, (material // 4) * 64))
    return atlas


# ---- output ----------------------------------------------------------------------------------------------------

def write():
    MESH_FILE.parent.mkdir(parents=True, exist_ok=True)
    TEXTURE_FILE.parent.mkdir(parents=True, exist_ok=True)
    lines = ["# Vanguard Shield, generated by tools/vanguard_shield.py: three lines a triangle, x y z u v nx ny nz shade"]
    for _, shades, points, normal in triangles:
        for (x, y, z, u, v), shade in zip(points, shades):
            lines.append("%.4f %.4f %.4f %.4f %.4f %.3f %.3f %.3f %.2f" % (x, y, z, u, v, *normal, shade))
    MESH_FILE.write_text("\n".join(lines) + "\n", encoding="ascii", newline="\n")
    texture().save(TEXTURE_FILE)
    print(f"{len(triangles)} triangles -> {MESH_FILE.name}, {TEXTURE_FILE.name}")


# ---- a small software renderer, for shaping the shield without the game ---------------------------------------

def box(x0, y0, z0, x1, y1, z1, colour):
    faces = [((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1), (0, 0, 1)),
             ((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0), (0, 0, -1)),
             ((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0), (-1, 0, 0)),
             ((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (1, 0, 0)),
             ((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1), (0, -1, 0))]
    out = []
    for a, b, c, d, n in faces:
        out.append((colour, (a, b, c), n))
        out.append((colour, (a, c, d), n))
    return out


def render(path):
    import numpy as np
    atlas = np.asarray(texture(), dtype=np.float32)
    back = 0.151  # torso back surface plus the gap, so the player sits behind z = 0
    player = (box(-0.25, 0, -back - 0.135, 0.25, 0.75, -0.008, (52, 70, 120))
              + box(-0.5, 0, -back - 0.135, -0.252, 0.75, -0.008, (120, 90, 70))
              + box(0.252, 0, -back - 0.135, 0.5, 0.75, -0.008, (120, 90, 70))
              + box(-0.25, -0.5, -back - 0.26, 0.25, -0.002, 0.11 - back + 0.0, (60, 42, 30))
              + box(-0.25, 0.752, -back - 0.135, 0.25, 1.5, -0.008, (40, 46, 70)))
    width, height, scale = 420, 560, 400
    sheet = Image.new("RGB", (width * 4, height), (150, 175, 210))
    for view, yaw in enumerate((0, 40, 90, 180)):
        a = math.radians(yaw)

        def turn(p):
            return (p[0] * math.cos(a) - (p[2] + 0.1) * math.sin(a), p[1], p[0] * math.sin(a) + (p[2] + 0.1) * math.cos(a))

        lights = [unit((0.2, -1.0, 0.7)), unit((-0.2, -0.3, 0.9))]
        image = np.zeros((height, width, 3), dtype=np.float32) + (150, 175, 210)
        depth = np.full((height, width), -1e9, dtype=np.float32)

        def draw(points, normal, colour=None, uvs=None, shades=(1, 1, 1)):
            n = turn((normal[0], normal[1], normal[2] - 0.1))
            lit = min(1.0, 0.4 + 0.6 * sum(max(0.0, dot(n, l)) for l in lights))
            screen = []
            for p in points:
                q = turn(p)
                screen.append((width / 2 + q[0] * scale, (q[1] - 0.30) * scale + height / 2, q[2]))
            (x0, y0, z0), (x1, y1, z1), (x2, y2, z2) = screen
            area2 = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
            if abs(area2) < 1e-9:
                return
            lo_x, hi_x = max(0, int(min(x0, x1, x2))), min(width - 1, int(max(x0, x1, x2)) + 1)
            lo_y, hi_y = max(0, int(min(y0, y1, y2))), min(height - 1, int(max(y0, y1, y2)) + 1)
            if lo_x > hi_x or lo_y > hi_y:
                return
            xs, ys = np.meshgrid(np.arange(lo_x, hi_x + 1) + 0.5, np.arange(lo_y, hi_y + 1) + 0.5)
            w0 = ((x1 - xs) * (y2 - ys) - (x2 - xs) * (y1 - ys)) / area2
            w1 = ((x2 - xs) * (y0 - ys) - (x0 - xs) * (y2 - ys)) / area2
            w2 = 1 - w0 - w1
            inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
            z = w0 * z0 + w1 * z1 + w2 * z2
            window = depth[lo_y:hi_y + 1, lo_x:hi_x + 1]
            visible = inside & (z > window)
            if not visible.any():
                return
            window[visible] = z[visible]
            shade = np.abs(w0 * shades[0] + w1 * shades[1] + w2 * shades[2])[visible] * (1.0 if shades[0] < 0 else lit)
            if uvs is None:
                image[lo_y:hi_y + 1, lo_x:hi_x + 1][visible] = np.array(colour) * shade[:, None]
            else:
                u = (w0 * uvs[0][0] + w1 * uvs[1][0] + w2 * uvs[2][0])[visible]
                v = (w0 * uvs[0][1] + w1 * uvs[1][1] + w2 * uvs[2][1])[visible]
                texels = atlas[np.clip((v * 256).astype(int), 0, 255), np.clip((u * 256).astype(int), 0, 255)]
                image[lo_y:hi_y + 1, lo_x:hi_x + 1][visible] = texels * shade[:, None]

        for colour, points, normal in player:
            draw(points, normal, colour=colour)
        for _, shades, points, normal in triangles:
            draw([p[:3] for p in points], normal, uvs=[p[3:] for p in points], shades=shades)
        sheet.paste(Image.fromarray(np.clip(image, 0, 255).astype(np.uint8)), (view * width, 0))
    sheet.save(path)
    print("preview ->", path)


if __name__ == "__main__":
    build()
    if len(sys.argv) > 2 and sys.argv[1] == "preview":
        render(sys.argv[2])
    write()
