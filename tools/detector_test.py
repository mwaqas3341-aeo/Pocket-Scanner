"""Offline benchmark for QuadDetector (app/src/main/java/com/pocketscan/app/scan/QuadDetector.kt).

Dev-only, not shipped in the APK. Pure numpy + Pillow:

    pip install numpy pillow
    python3 tools/detector_test.py          # prints the accuracy table, writes detector_result.png

`detect()` is a line-by-line port of the *shipped* Kotlin detector — keep the two in sync if you
touch the algorithm, otherwise the table below stops meaning anything.
"""

import math, numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H = 900, 1200
WORK_SIZE = 600
MIN_AREA_RATIO = 0.15


# ---------------------------------------------------------------- the detector
def detect(img: Image.Image):
    """Exact port: downscale -> gray -> sobel -> mean+std threshold -> extreme points."""
    src_w, src_h = img.size
    w = min(WORK_SIZE, src_w)
    h = max(40, round(src_h * w / src_w))
    small = img.convert("L").resize((w, h), Image.BILINEAR)
    gray = np.asarray(small, dtype=np.float32)

    mag = np.zeros_like(gray)
    mag[1:-1, 1:-1] = np.hypot(
        -gray[0:-2, 0:-2] - 2 * gray[1:-1, 0:-2] - gray[2:, 0:-2]
        + gray[0:-2, 2:] + 2 * gray[1:-1, 2:] + gray[2:, 2:],
        -gray[0:-2, 0:-2] - 2 * gray[0:-2, 1:-1] - gray[0:-2, 2:]
        + gray[2:, 0:-2] + 2 * gray[2:, 1:-1] + gray[2:, 2:],
    )
    interior = mag[1:-1, 1:-1]
    mean, std = interior.mean(), interior.std()
    thresh = mean + std

    ys, xs = np.nonzero(mag >= thresh)
    if len(xs) == 0:
        return None, "no strong edges"

    plus, minus = xs + ys, xs - ys
    tl_i, br_i = np.argmin(plus), np.argmax(plus)
    tr_i, bl_i = np.argmax(minus), np.argmin(minus)
    quad = [(xs[tl_i], ys[tl_i]), (xs[tr_i], ys[tr_i]),
            (xs[br_i], ys[br_i]), (xs[bl_i], ys[bl_i])]

    area = abs(sum(quad[i][0] * quad[(i + 1) % 4][1] - quad[(i + 1) % 4][0] * quad[i][1]
                   for i in range(4))) / 2
    if area < w * h * MIN_AREA_RATIO:
        return None, f"area too small ({area / (w * h):.2f})"

    min_edge = min(math.hypot(quad[1][0] - quad[0][0], quad[1][1] - quad[0][1]),
                   math.hypot(quad[2][0] - quad[3][0], quad[2][1] - quad[3][1]))
    if min_edge < w * 0.25:
        return None, f"sliver ({min_edge:.0f}px edge)"

    # scale back to full image
    sx, sy = src_w / w, src_h / h
    return [(x * sx, y * sy) for x, y in quad], "ok"


# ------------------------------------------------------------------- test data
def page_image(pw=700, ph=950, fill=(252, 251, 248), ink=(40, 40, 45)):
    img = Image.new("RGB", (pw, ph), fill)
    d = ImageDraw.Draw(img)
    y = 90
    for i in range(18):
        width = pw - 160 if i % 5 else (pw - 160) * 0.55
        d.rectangle([80, y, 80 + width, y + 12], fill=ink)
        y += 44
    return img


def coeffs_for(dst, src):
    m = []
    for (x, y), (u, v) in zip(dst, src):
        m.append([x, y, 1, 0, 0, 0, -u * x, -u * y])
        m.append([0, 0, 0, x, y, 1, -v * x, -v * y])
    A = np.array(m, dtype=float)
    B = np.array(src, dtype=float).reshape(8)
    return np.linalg.solve(A, B)


def scene(bg_kind, corners, shadow=False):
    page = page_image()
    pw, ph = page.size
    src = [(0, 0), (pw, 0), (pw, ph), (0, ph)]
    c = coeffs_for(corners, src)

    if bg_kind == "dark_wood":
        base = np.random.normal(78, 12, (H, W, 3))
        base[:, :, 0] += 18
        base[:, :, 2] -= 22
    elif bg_kind == "light_desk":
        base = np.random.normal(232, 4, (H, W, 3))
    else:  # busy
        base = np.random.normal(150, 30, (H, W, 3))
        base[:, :, 2] += 25
    bg = Image.fromarray(np.clip(base, 0, 255).astype(np.uint8))

    warped = page.convert("RGBA").transform((W, H), Image.PERSPECTIVE, c, Image.BICUBIC)
    mask = Image.new("L", page.size, 255).transform((W, H), Image.PERSPECTIVE, c, Image.BICUBIC)
    bg.paste(warped, (0, 0), mask)

    if shadow:
        sh = Image.new("L", (W, H), 0)
        ImageDraw.Draw(sh).polygon([(c[0] + 60, c[1] + 90), (c[2] + 130, c[3] + 60),
                                    (c[6] + 150, c[7] + 40), (c[4] + 80, c[5] + 120)],
                                   fill=110)
        sh = sh.filter(ImageFilter.GaussianBlur(35))
        dark = Image.new("RGB", (W, H), (0, 0, 0))
        bg = Image.composite(dark, bg, sh.point(lambda v: int(v * 0.75)))
    return bg.filter(ImageFilter.GaussianBlur(0.6))


CASES = {
    "A. page on dark wood (easy)": ("dark_wood",
        [(150, 130), (760, 175), (735, 1075), (120, 1030)], False),
    "B. page on light desk (low contrast)": ("light_desk",
        [(170, 150), (740, 190), (720, 1060), (140, 1020)], False),
    "C. busy background + shadow": ("busy",
        [(160, 140), (750, 180), (725, 1070), (130, 1030)], True),
}

if __name__ == "__main__":
    tiles = []
    for name, (bg, corners, shadow) in CASES.items():
        img = scene(bg, corners, shadow)
        found, why = detect(img)
        if found:
            err = [math.dist(found[i], corners[i]) for i in range(4)]
            print(f"{name:38s} detected  mean corner error = {sum(err)/4:6.1f}px  max {max(err):.0f}px")
        else:
            print(f"{name:38s} FALLBACK ({why})")

        vis = img.copy()
        d = ImageDraw.Draw(vis)
        d.polygon(corners, outline=(0, 220, 0), width=4)          # ground truth = green
        if found:
            d.polygon(found, outline=(255, 40, 40), width=4)      # detected = red
            for p in found:
                d.ellipse([p[0] - 9, p[1] - 9, p[0] + 9, p[1] + 9], fill=(255, 40, 40))
            if abs(found[2][1] - found[0][1]) > 0.38 * (found[2][0] - found[1][0]):
                pass
        tiles.append(vis.resize((420, 560)))

    sheet = Image.new("RGB", (420 * 3, 560), "white")
    for i, t in enumerate(tiles):
        sheet.paste(t, (420 * i, 0))
    sheet.save("/home/user/quadtest/detector_result.png")
    print("\nsaved detector_result.png  (green = true page, red = what the app detects)")


# ================================================================ v2: scored candidates
def _sample(gray, x, y):
    h, w = gray.shape
    xi = min(max(int(round(x)), 0), w - 1)
    yi = min(max(int(round(y)), 0), h - 1)
    return gray[yi, xi]


def _edge_contrast(gray, quad, offset):
    """Mean brightness inside the border minus just outside it, sampled along all 4 edges."""
    h, w = gray.shape
    diffs = []
    for i in range(4):
        (x1, y1), (x2, y2) = quad[i], quad[(i + 1) % 4]
        cx, cy = (x1 + x2) / 2, (y1 + y2) / 2
        nx, ny = x2 - x1, y2 - y1
        L = math.hypot(nx, ny) or 1
        nx, ny = ny / L, -nx / L  # outward normal for a TL,TR,BR,BL quad (y grows downward)
        for t in range(1, 12):
            f = t / 12
            px, py = x1 + (x2 - x1) * f, y1 + (y2 - y1) * f
            inside = _sample(gray, px - nx * offset, py - ny * offset)
            outside = _sample(gray, px + nx * offset, py + ny * offset)
            diffs.append(inside - outside)
    return sum(diffs) / len(diffs)


def _poly_area(q):
    return abs(sum(q[i][0] * q[(i + 1) % 4][1] - q[(i + 1) % 4][0] * q[i][1] for i in range(4))) / 2


def detect_v2(img):
    """Same Sobel field, but try several thresholds and score the candidates:
       a real page has a bright interior and a clear brightness step across its border."""
    src_w, src_h = img.size
    w = min(WORK_SIZE, src_w)
    h = max(40, round(src_h * w / src_w))
    gray = np.asarray(img.convert("L").resize((w, h), Image.BILINEAR), dtype=np.float32)

    mag = np.zeros_like(gray)
    mag[1:-1, 1:-1] = np.hypot(
        -gray[0:-2, 0:-2] - 2 * gray[1:-1, 0:-2] - gray[2:, 0:-2]
        + gray[0:-2, 2:] + 2 * gray[1:-1, 2:] + gray[2:, 2:],
        -gray[0:-2, 0:-2] - 2 * gray[0:-2, 1:-1] - gray[0:-2, 2:]
        + gray[2:, 0:-2] + 2 * gray[2:, 1:-1] + gray[2:, 2:],
    )
    interior = mag[1:-1, 1:-1]
    mean, std = interior.mean(), interior.std()

    best, best_score = None, -1e9
    for k in (0.1, 0.3, 0.6, 1.0, 1.5):
        ys, xs = np.nonzero(mag >= mean + k * std)
        if len(xs) < 50:
            continue
        plus, minus = xs + ys, xs - ys
        q = [(xs[np.argmin(plus)], ys[np.argmin(plus)]), (xs[np.argmax(minus)], ys[np.argmax(minus)]),
             (xs[np.argmax(plus)], ys[np.argmax(plus)]), (xs[np.argmin(minus)], ys[np.argmin(minus)])]
        q = [(float(a), float(b)) for a, b in q]

        area_ratio = _poly_area(q) / (w * h)
        if area_ratio < 0.15:
            continue
        if min(math.dist(q[0], q[1]), math.dist(q[2], q[3])) < w * 0.25:
            continue

        contrast = _edge_contrast(gray, q, offset=max(3.0, w * 0.012))
        # reward a real page: bright inside, clear border step, big area
        score = contrast + 25 * min(area_ratio, 1.0)
        if score > best_score:
            best_score, best = score, (q, contrast, area_ratio)

    if best is None:
        return None, "no candidate"
    q, contrast, area_ratio = best
    sx, sy = src_w / w, src_h / h
    return [(x * sx, y * sy) for x, y in q], f"contrast {contrast:+.1f}, area {area_ratio:.2f}"


def run_v2():
    tiles = []
    for name, (bg, corners, shadow) in CASES.items():
        img = scene(bg, corners, shadow)
        found, why = detect_v2(img)
        if found:
            err = [math.dist(found[i], corners[i]) for i in range(4)]
            print(f"{name:38s} v2 mean error = {sum(err)/4:6.1f}px  max {max(err):5.0f}px   [{why}]")
        else:
            print(f"{name:38s} v2 FALLBACK ({why})")
        vis = img.copy()
        d = ImageDraw.Draw(vis)
        d.polygon(corners, outline=(0, 220, 0), width=4)
        if found:
            d.polygon(found, outline=(30, 90, 255), width=4)
        tiles.append(vis.resize((420, 560)))
    sheet = Image.new("RGB", (420 * 3, 560), "white")
    for i, t in enumerate(tiles):
        sheet.paste(t, (420 * i, 0))
    sheet.save("/home/user/quadtest/detector_v2.png")
