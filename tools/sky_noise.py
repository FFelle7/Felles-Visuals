"""Bakes the cloud noise the palette skies are built from: a seamless RGBA tile.

    python tools/sky_noise.py

R  billows   cauliflower-shaped cloud masses (value noise swelled by inverted Worley cells)
G  detail    finer crumbs that erode the billows' edges
B  strands   warped ridges: dust lanes and gas filaments
A  drift     broad smooth variation, for warping, patchiness and colour changes
"""
from pathlib import Path

import numpy as np
from PIL import Image

SIZE = 1024
OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/fellesvisuals/textures/sky/noise.png"
rng = np.random.default_rng(20261219)

grid = (np.arange(SIZE) + 0.5) / SIZE
X, Y = np.meshgrid(grid, grid)


def value(x, y, period):
    """Smooth value noise that wraps every `period` cells."""
    table = rng.random((period, period))
    gx, gy = x * period, y * period
    ix, iy = np.floor(gx).astype(int), np.floor(gy).astype(int)
    fx, fy = gx - ix, gy - iy
    fx = fx * fx * fx * (fx * (fx * 6 - 15) + 10)
    fy = fy * fy * fy * (fy * (fy * 6 - 15) + 10)
    ix0, iy0, ix1, iy1 = ix % period, iy % period, (ix + 1) % period, (iy + 1) % period
    top = table[iy0, ix0] * (1 - fx) + table[iy0, ix1] * fx
    bottom = table[iy1, ix0] * (1 - fx) + table[iy1, ix1] * fx
    return top * (1 - fy) + bottom * fy


def fbm(x, y, period, octaves, gain=0.55):
    total, amplitude, norm = 0.0, 1.0, 0.0
    for i in range(octaves):
        total = total + amplitude * value(x, y, period << i)
        norm += amplitude
        amplitude *= gain
    return total / norm


def puffs(x, y, period):
    """1 at the middle of a Worley cell, 0 at its rim: one round puff per cell, wrapping every `period` cells."""
    px, py = rng.random((period, period)), rng.random((period, period))
    gx, gy = x * period, y * period
    ix, iy = np.floor(gx).astype(int), np.floor(gy).astype(int)
    nearest = np.full(x.shape, 9.0)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            cx, cy = ix + dx, iy + dy
            wx, wy = cx % period, cy % period
            d = (cx + px[wy, wx] - gx) ** 2 + (cy + py[wy, wx] - gy) ** 2
            nearest = np.minimum(nearest, d)
    return 1.0 - np.clip(np.sqrt(nearest), 0, 1)


def normalise(a, low=0.5, high=99.5):
    lo, hi = np.percentile(a, (low, high))
    return np.clip((a - lo) / (hi - lo), 0, 1)


def main():
    # A small shared warp keeps the puff cells from reading as a grid.
    wx = X + (fbm(X, Y, 16, 4) - 0.5) * 0.018
    wy = Y + (fbm(X, Y, 16, 4) - 0.5) * 0.018

    swell = puffs(wx, wy, 6) * 0.42 + puffs(wx, wy, 13) * 0.30 + puffs(wx, wy, 29) * 0.18 + puffs(wx, wy, 61) * 0.10
    body = fbm(wx, wy, 5, 7)
    billows = normalise(normalise(body) * 0.55 + normalise(swell) * 0.70)

    fine = puffs(wx, wy, 23) * 0.45 + puffs(wx, wy, 47) * 0.33 + puffs(wx, wy, 97) * 0.22
    detail = normalise(normalise(fine) * 0.85 + fbm(wx, wy, 32, 4) * 0.35)

    sx = X + (fbm(X, Y, 6, 5) - 0.5) * 0.16
    sy = Y + (fbm(X, Y, 6, 5) - 0.5) * 0.16
    ridge = 0.0
    for period, weight in ((6, 0.5), (13, 0.3), (27, 0.2)):
        ridge = ridge + weight * (1.0 - np.abs(value(sx, sy, period) * 2 - 1)) ** 3
    strands = normalise(ridge * (0.6 + 0.8 * fbm(sx, sy, 24, 4)))

    drift = normalise(fbm(X, Y, 3, 5))

    image = np.stack([billows, detail, strands, drift], axis=-1)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray((image * 255 + 0.5).astype(np.uint8), "RGBA").save(OUT, optimize=True)
    print(f"{OUT.name}: {OUT.stat().st_size / 1024:.0f} KB, channel means {image.mean(axis=(0, 1)).round(2)}")


if __name__ == "__main__":
    main()
