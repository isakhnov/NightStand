"""Builds the World view's two map images (equirectangular, 2400x1200):
  app/src/main/assets/world/day.jpg    - land/ocean in daylight colours
  app/src/main/assets/world/night.jpg  - the same at night, with city lights
The app blends them per pixel by the real sun's altitude, once a minute.

Land/ocean: global-land-mask (MIT, Todd Karin), built from NOAA's public-domain GLOBE elevation data.
City lights: a hand list of major metro areas, scattered and glowed. Stylised, not satellite imagery.

    pip install global-land-mask numpy pillow
    python tools/build_world_maps.py
"""
import os
import numpy as np
from PIL import Image, ImageFilter
from global_land_mask import globe

W, H = 2400, 1200
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "world")
LIGHTS = [(40.7,-74),(34,-118.2),(41.9,-87.6),(29.7,-95.4),(33.7,-84.4),(25.8,-80.2),(47.6,-122.3),(37.7,-122.4),(19.4,-99.1),
          (43.7,-79.4),(45.5,-73.6),(-23.5,-46.6),(-22.9,-43.2),(-34.6,-58.4),(4.7,-74.1),(-12,-77),(51.5,-0.1),(48.9,2.35),(52.5,13.4),
          (40.4,-3.7),(41.9,12.5),(55.8,37.6),(59.3,18.1),(50.1,8.7),(45.5,9.2),(52.2,21),(41,29),(30,31.2),(6.5,3.4),(-26.2,28),(-1.3,36.8),
          (25.2,55.3),(24.7,46.7),(35.7,51.4),(28.6,77.2),(19.1,72.9),(13,77.6),(23.8,90.4),(13.8,100.5),(1.35,103.8),(-6.2,106.8),
          (14.6,121),(22.3,114.2),(31.2,121.5),(39.9,116.4),(23.1,113.3),(30.6,104),(37.6,127),(35.7,139.7),(34.7,135.5),(-33.9,151.2),
          (-37.8,145),(-27.5,153),(-31.9,115.9),(-36.8,174.8),(64.1,-21.9),(60.2,24.9),(53.3,-6.3),(38.7,-9.1),(32.1,34.8),(33.9,35.5),
          (49.3,-123.1),(39.7,-105),(33.4,-112),(32.8,-96.8),(42.4,-71.1),(38.9,-77),(36.2,-115.1),(10.5,-66.9),(-33.4,-70.6),(-15.8,-47.9),
          (44.4,26.1),(47.5,19),(50.1,14.4),(48.2,16.4),(53.6,10),(45.8,15.98),(37.98,23.7),(36.8,10.2),(33.6,-7.6),(9,38.7),(5.6,-0.2),
          (-4.3,15.3),(15.6,32.5),(21.5,39.2),(31.5,74.3),(24.9,67),(17.4,78.5),(22.6,88.4),(16.8,96.2),(21,105.8),(10.8,106.7),(3.1,101.7),
          (25,121.5),(43.1,131.9),(43.8,87.6),(56,92.9),(55,82.9),(56.8,60.6),(59.9,30.3),(-41.3,174.8),(61.2,-149.9),(21.3,-157.9)]

def noise(seed, scale):
    r = np.random.default_rng(seed); n = np.zeros((H, W))
    for k in range(4):
        s = scale * 2 ** k; a = r.random((max(2, H // s), max(2, W // s)))
        n += np.array(Image.fromarray((a * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC)) / 255 / 2 ** k
    return n / 1.875

def blur(a, r):
    return np.array(Image.fromarray(np.clip(a * 255, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(r)), float) / 255

def main():
    lon = np.linspace(-180, 180, W, endpoint=False) + 180 / W
    lat = np.linspace(90, -90, H, endpoint=False) - 90 / H
    LON, LAT = np.meshgrid(lon, lat)
    land = blur(globe.is_land(LAT, LON).astype(float), 0.8)
    n = noise(3, 40); a = np.abs(LAT)
    green = np.array([46, 92, 52]); dry = np.array([150, 128, 84]); tundra = np.array([110, 112, 96]); ice = np.array([226, 232, 238])
    desert = np.clip(1 - np.abs(a - 24) / 12, 0, 1) * np.clip(n * 1.8 - 0.35, 0, 1)
    col = green * (1 - desert[..., None]) + dry * desert[..., None]
    t = np.clip((a - 52) / 14, 0, 1)[..., None]; col = col * (1 - t) + tundra * t
    t = np.clip((a - 68) / 6, 0, 1)[..., None]; col = col * (1 - t) + ice * t
    col = col * (0.82 + 0.36 * n[..., None])
    deep = np.array([10, 34, 66]); shallow = np.array([24, 70, 110])
    ocean = deep + (shallow - deep) * np.clip(blur(land, 8) * 2.2, 0, 1)[..., None]
    ocean = ocean * (0.92 + 0.1 * noise(7, 80)[..., None])
    day = ocean * (1 - land[..., None]) + col * land[..., None]

    li = np.zeros((H, W)); rng = np.random.default_rng(11)
    for la, lo in LIGHTS:
        for _ in range(34):
            y = int((90 - (la + rng.normal(0, 1.4))) / 180 * H); x = int(((lo + rng.normal(0, 2.0) + 180) % 360) / 360 * W)
            if 0 <= y < H: li[y, x] += rng.random() * 1.6
        y = int((90 - la) / 180 * H); x = int((lo + 180) / 360 * W)
        if 0 <= y < H: li[y, x % W] += 4
    lights = np.clip(blur(np.clip(li * 0.25, 0, 1), 1.0) * 2.4 + blur(np.clip(li * 0.25, 0, 1), 5) * 1.6, 0, 1) * land
    night = day * 0.17 + np.array([3, 8, 20]) + lights[..., None] * np.array([255, 196, 110])

    os.makedirs(OUT, exist_ok=True)
    Image.fromarray(np.clip(day, 0, 255).astype(np.uint8)).save(os.path.join(OUT, "day.jpg"), quality=86, optimize=True)
    Image.fromarray(np.clip(night, 0, 255).astype(np.uint8)).save(os.path.join(OUT, "night.jpg"), quality=86, optimize=True)
    print("wrote", OUT)

if __name__ == "__main__":
    main()
