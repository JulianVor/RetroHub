"""The phone's own JPEG decoder against Pillow."""
import shutil
import subprocess
from io import BytesIO

import pytest
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageOps, ImageStat

pytestmark = pytest.mark.skipif(not shutil.which("javac"), reason="needs a JDK")


def scene(w, h):
    im = Image.merge("RGB", [Image.effect_noise((w, h), 50).filter(ImageFilter.GaussianBlur(r)) for r in (3, 6, 12)])
    d = ImageDraw.Draw(im)
    d.rectangle((w//10, h//10, w//2, h//3), fill=(250, 30, 20))
    d.ellipse((w//2, h//2, w*9//10, h*9//10), fill=(20, 90, 240))
    d.polygon([(0, h), (w//3, h//2), (w//2, h)], fill=(255, 255, 255))
    return im


def difference(a, b):
    return max(ImageStat.Stat(ImageChops.difference(a.convert("RGB"), b.convert("RGB"))).mean)


def test_decoder(tmp_path):
    cases, names = [], []

    def add(im, orientation=1, thumb=None, **options):
        exif = Image.Exif()
        exif[0x112] = orientation
        path = tmp_path/f"{len(cases)}.jpg"
        im.save(path, "JPEG", exif=exif, **options)
        cases.append((im, orientation, path))
        names.append(str(path))
    im = scene(1301, 977)  # Not divisible by any block size.
    for subsampling in (0, 1, 2):
        add(im, subsampling=subsampling, quality=90)
    add(im.convert("L"), quality=80)
    add(im, quality=95, optimize=True)
    add(im, quality=30, restart_marker_blocks=7)
    add(im, quality=85, restart_marker_rows=1, subsampling=2)
    for orientation in range(2, 9):
        add(im, orientation, quality=85)
    good = len(cases)
    add(im, progressive=True)
    data = cases[0][2].read_bytes()
    for n, broken in enumerate((data[:len(data)//2], b"", b"\xff\xd8\xff\xd9", data[:700], b"\xff\xd8"+b"\xff\xda\0\x04\0\0"*3, data[:3000]+b"\x55"*30000)):
        path = tmp_path/f"broken{n}.jpg"
        path.write_bytes(broken)
        names.append(str(path))
    subprocess.run(["javac", "-nowarn", "-encoding", "UTF-8", "-d", tmp_path, "mobile/Jpeg.java", "tests/JpegCheck.java"], check=True, capture_output=True)
    run = subprocess.run(["java", "-Xmx200m", "-cp", tmp_path, "JpegCheck", *names], capture_output=True, text=True, timeout=60)
    lines = run.stdout.splitlines()
    assert len(lines) == len(names), run.stderr
    for (im, orientation, path), line in zip(cases[:good], lines):
        w, h, o, thumb, sw, sh, pw, ph, tw, th = map(int, line.split())
        assert (w, h, o, pw, ph) == (1301, 977, orientation, 326, 245)
        reference = Image.open(path).convert("RGB")
        full = Image.frombytes("RGB", (pw, ph), path.with_suffix(".jpg.raw").read_bytes()).crop((0, 0, 325, 244))
        assert difference(full, reference.crop((0, 0, 1300, 976)).resize((325, 244), Image.Resampling.BOX)) < 3, path
        upright = ImageOps.exif_transpose(Image.open(path)).convert("RGB")
        small = Image.frombytes("RGB", (sw, sh), path.with_suffix(".jpg.small").read_bytes())
        assert abs(sw/sh-upright.width/upright.height) < .01 and (sw == 300 or sh == 400)
        assert difference(small, upright.resize((sw, sh), Image.Resampling.BOX)) < 6, path
        turned = Image.frombytes("RGB", (tw, th), path.with_suffix(".jpg.turned").read_bytes())
        assert difference(turned, upright.transpose(Image.Transpose.ROTATE_270).resize((tw, th), Image.Resampling.BOX)) < 6, path
    assert lines[good].endswith(" no")
    assert lines[good+2:good+4] == ["broken"]*2
