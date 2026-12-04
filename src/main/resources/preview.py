"""Read lens metadata and the camera's embedded preview without developing the RAW."""
import base64
import io
import sys
from pathlib import Path

import rawpy
import tifffile
from PIL import Image

def number(value):
    if isinstance(value, tuple):
        return value[0] / value[1] if value[1] else 0
    return float(value or 0)

def inspect(path, target, limit=1800):
    with tifffile.TiffFile(path) as tiff:
        tags = {t.code: t.value for t in tiff.pages[0].tags.values()
                if t.code in (271, 272, 274, 34665, 37386, 41989, 42036, 50708)}
        exif = tags.get(34665, {})
        actual = number(tags.get(37386) or exif.get("FocalLength"))
        equivalent = number(tags.get(41989) or exif.get("FocalLengthIn35mmFilm") or exif.get("FocalLengthIn35mmFormat"))
        model = str(tags.get(272, "")) + " " + str(tags.get(50708, ""))
        orientation = int(tags.get(274, 1))
    lens = 0
    if any(name in model.lower() for name in ("24030pn60g", "24031pn0dc", "14 ultra")):
        if actual:
            for focal, mm in [(2.0, 12), (8.72, 23), (12.28, 75), (19.4, 120)]:
                if abs(actual - focal) < 0.4:
                    lens = mm
                    break
        if not lens and equivalent in (12, 23, 75, 120):
            lens = int(equivalent)
    print(lens, flush=True)
    text_values = (tags.get(271), tags.get(272), tags.get(50708), tags.get(42036) or exif.get("LensModel"))
    encoded = [base64.b64encode(str(value or "").encode("utf-8")).decode("ascii") for value in text_values]
    print("\t".join(["DCPMETA", *encoded, str(actual), str(equivalent)]), flush=True)
    detail = limit == 0
    try:
        with rawpy.imread(str(path)) as raw:
            thumb = raw.extract_thumb()
            img = Image.open(io.BytesIO(thumb.data)) if thumb.format == rawpy.ThumbFormat.JPEG else Image.fromarray(thumb.data)
            if detail and min(img.size) < min(raw.sizes.width, raw.sizes.height) * 0.95:
                Image.fromarray(raw.postprocess(use_camera_wb=True)).save(target)
                print("RAW")
                return
            transform = {2: 0, 3: 3, 4: 1, 5: 5, 6: 4, 7: 6, 8: 2}.get(orientation)
            if transform is not None:
                img = img.transpose(Image.Transpose(transform))
            if detail:
                img.convert("RGB").save(target)
                print("EMBEDDED")
                return
            img.thumbnail((limit, limit))
            img.convert("RGB").save(target, quality=90)
    except (rawpy.LibRawNoThumbnailError, rawpy.LibRawUnsupportedThumbnailError):
        with rawpy.imread(str(path)) as raw:
            img = Image.fromarray(raw.postprocess(half_size=not detail, use_camera_wb=True))
            if detail:
                img.save(target)
                print("RAW")
                return
            img.thumbnail((limit, limit))
            img.save(target, quality=86)

if __name__ == "__main__":
    inspect(Path(sys.argv[1]), Path(sys.argv[2]), int(sys.argv[3]) if len(sys.argv) > 3 else 1800)


