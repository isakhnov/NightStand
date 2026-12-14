"""Builds the World view's two map images (equirectangular, 2400x1200) from NASA satellite imagery:
  app/src/main/assets/world/day.jpg    - NASA Blue Marble (land, shaded relief, ocean floor)
  app/src/main/assets/world/night.jpg  - NASA Black Marble / Earth at Night (moonlit land, city lights)
The app blends them per pixel by the real sun's altitude, once a minute.

Both NASA images are public domain (NASA Earth Observatory / Visible Earth). The 4096x2048 copies used
here ship as earth-blue-marble.jpg and earth-night.jpg in the three-globe npm package (example/img):

    npm pack three-globe && tar xzf three-globe-*.tgz package/example/img
    pip install numpy pillow
    python tools/build_world_maps.py package/example/img/earth-blue-marble.jpg package/example/img/earth-night.jpg

The originals are at eoimages.gsfc.nasa.gov (Blue Marble: imagerecords/74000/74518,
Black Marble: imagerecords/79000/79765) and give the same result.
"""
import os
import sys
import numpy as np
from PIL import Image

W, H = 2400, 1200
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "world")


def load(path):
    return np.asarray(Image.open(path).convert("RGB").resize((W, H), Image.LANCZOS), float)


def main(day_src, night_src):
    # day: a touch darker and less saturated than the original, so it doesn't glare by the bed
    day = load(day_src)
    grey = day.mean(axis=2, keepdims=True)
    day = (grey + (day - grey) * 0.92) * 0.92

    # night: the base is moonlit blue with almost no red; the red channel is the city lights
    night = load(night_src)
    lights = np.clip((night[..., 0] - 6) / 80, 0, 1) ** 0.75
    base = night.copy()
    base[..., 0] = np.minimum(base[..., 0], 6)
    base *= 0.5
    warm = np.array([255, 196, 118])
    night = base * (1 - lights[..., None]) + warm * lights[..., None] * 1.05

    os.makedirs(OUT, exist_ok=True)
    Image.fromarray(np.clip(day, 0, 255).astype(np.uint8)).save(os.path.join(OUT, "day.jpg"), quality=86, optimize=True)
    Image.fromarray(np.clip(night, 0, 255).astype(np.uint8)).save(os.path.join(OUT, "night.jpg"), quality=86, optimize=True)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: build_world_maps.py <blue-marble.jpg> <night.jpg>")
    main(sys.argv[1], sys.argv[2])
