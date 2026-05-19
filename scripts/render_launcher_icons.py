"""
Render PNG launcher icons at every mipmap density. Uses a real bold sans-serif
font for the "P" glyph so the result looks like a designed mark rather than a
hand-drawn vector. Outputs land in app/src/main/res/mipmap-*.
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

BG = (0x15, 0x17, 0x1C, 0xFF)
BRASS = (0xC9, 0x99, 0x4A, 0xFF)

DENSITIES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

RES_DIR = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res"

# Try a sequence of well-known bold sans-serif fonts; first hit wins.
FONT_CANDIDATES = [
    r"C:\Windows\Fonts\arialbd.ttf",
    r"C:\Windows\Fonts\arialbi.ttf",
    r"C:\Windows\Fonts\seguibl.ttf",   # Segoe UI Black
    r"C:\Windows\Fonts\segoeuib.ttf",  # Segoe UI Bold
    r"C:\Windows\Fonts\calibrib.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
]


def find_font() -> str:
    for path in FONT_CANDIDATES:
        if Path(path).exists():
            return path
    raise SystemExit("No bold sans-serif font found. Install Arial Bold or DejaVuSans-Bold.")


FONT_PATH = find_font()


def render(size: int, round_icon: bool) -> Image.Image:
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    if round_icon:
        d.ellipse((0, 0, size - 1, size - 1), fill=BG)
    else:
        r = int(size * 0.22)
        d.rounded_rectangle((0, 0, size - 1, size - 1), radius=r, fill=BG)

    # Pick the largest font size whose "P" bounding box fits inside the safe zone
    # (inner ~66% of the icon). This keeps the glyph clear of Android's adaptive
    # icon mask on both circle and squircle launchers.
    safe_zone = int(size * 0.62)
    font_px = size  # start high and shrink
    font = ImageFont.truetype(FONT_PATH, font_px)
    while font_px > 4:
        bbox = font.getbbox("P")
        w = bbox[2] - bbox[0]
        h = bbox[3] - bbox[1]
        if max(w, h) <= safe_zone:
            break
        font_px -= 2
        font = ImageFont.truetype(FONT_PATH, font_px)

    bbox = font.getbbox("P")
    glyph_w = bbox[2] - bbox[0]
    glyph_h = bbox[3] - bbox[1]
    # Center the glyph using its visual bounding box, not the font's baseline metrics
    # — looks cleaner for a single-letter mark.
    x = (size - glyph_w) / 2 - bbox[0]
    y = (size - glyph_h) / 2 - bbox[1]
    d.text((x, y), "P", font=font, fill=BRASS)

    return img


for folder, size in DENSITIES.items():
    out_dir = RES_DIR / folder
    out_dir.mkdir(parents=True, exist_ok=True)
    render(size, round_icon=False).save(out_dir / "ic_launcher.png")
    render(size, round_icon=True).save(out_dir / "ic_launcher_round.png")
    print(f"  wrote {folder}/ic_launcher{{,_round}}.png  ({size}x{size})")

# Also update the foreground vector so adaptive icon (v26+) matches the bitmap.
# We can't embed a font in a Vector Drawable, so we use a hand-traced "P" path
# tuned to align with the centered font glyph. This is approximate but close
# enough that the two paths look like the same mark.
vector_fg = """<?xml version="1.0" encoding="utf-8"?>
<!-- PocketRAG launcher mark: a brass "P" centered inside the 72x72 safe zone. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!--
        The "P" is drawn as the union of a vertical stem and a bowl with an inner cut.
        Coordinates chosen so the visual centre lands at (54,54) inside the safe zone.
    -->
    <path
        android:fillColor="#C9994A"
        android:fillType="evenOdd"
        android:pathData="M36,28 L36,80 L46,80 L46,62 L60,62 A17,17 0 0 0 60,28 Z M46,38 L60,38 A7,7 0 0 1 60,52 L46,52 Z" />
</vector>
"""
fg_path = RES_DIR / "drawable" / "ic_launcher_foreground.xml"
fg_path.parent.mkdir(parents=True, exist_ok=True)
fg_path.write_text(vector_fg, encoding="utf-8")
print(f"  wrote {fg_path.relative_to(RES_DIR.parent.parent.parent)}")

print("done.")
