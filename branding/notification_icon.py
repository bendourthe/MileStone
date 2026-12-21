"""Build the status-bar notification icon from the full logo: the whole mark in one color, with fewer details.

Every element of the logo (stone, palm trees, house, plane, ribbon, stars) is separated by the dark navy background
color, so anything far enough from navy becomes white and the navy outlines become transparent gaps. A median filter
removes the smallest details. Android tints the icon, so only its alpha channel matters. Owner choice 2026-12-19:
option A (light simplification) of a four-strength comparison.

Run from the repository root (needs Pillow and numpy); it writes app/src/main/res/drawable-<density>/ic_notification.png:

    python branding/notification_icon.py
"""

from __future__ import annotations

from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

LOGO = Path("branding/MileStone-icon.jpg")
RES = Path("app/src/main/res")
SIZES = {"mdpi": 24, "hdpi": 36, "xhdpi": 48, "xxhdpi": 72, "xxxhdpi": 96}
NAVY_DISTANCE = 60  # color distance from the background navy above which a pixel is part of the mark
MEDIAN = 3  # median filter size at the 512 px working size; larger removes more detail


def mark() -> Image.Image:
    rgb = np.asarray(Image.open(LOGO).convert("RGB")).astype(float)
    corners = np.concatenate([rgb[:40, :40].reshape(-1, 3), rgb[-40:, -40:].reshape(-1, 3)])
    navy = np.median(corners, axis=0)
    distance = np.sqrt(((rgb - navy) ** 2).sum(axis=-1))
    full = Image.fromarray(((distance > NAVY_DISTANCE) * 255).astype(np.uint8))
    small = full.resize((full.width // 4, full.height // 4), Image.LANCZOS)
    small = small.filter(ImageFilter.MedianFilter(MEDIAN)).point(lambda v: 255 if v > 127 else 0)
    smooth = small.resize(full.size, Image.LANCZOS).filter(ImageFilter.GaussianBlur(2))
    smooth = smooth.point(lambda v: 255 if v > 127 else 0)
    box = smooth.getbbox()
    if box is None:
        raise SystemExit(f"no mark found in {LOGO}")
    side = max(box[2] - box[0], box[3] - box[1])
    pad = int(side * 0.02)
    square = Image.new("L", (side + 2 * pad, side + 2 * pad), 0)
    square.paste(smooth.crop(box), (pad + (side - (box[2] - box[0])) // 2, pad + (side - (box[3] - box[1])) // 2))
    return square


def main() -> None:
    alpha = mark()
    for density, size in SIZES.items():
        icon = Image.new("RGBA", (size, size), (255, 255, 255, 0))
        icon.putalpha(alpha.resize((size, size), Image.LANCZOS))
        folder = RES / f"drawable-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        icon.save(folder / "ic_notification.png", optimize=True)
        print(f"wrote {folder / 'ic_notification.png'} ({size}x{size})")


if __name__ == "__main__":
    main()
