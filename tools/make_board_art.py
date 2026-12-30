"""받은 그림에서 앱에 넣을 기물과 나무판을 만든다.

기물은 배경이 투명한 그림에서 하나씩 오려 크기를 맞추고, 판은 나뭇결만 남긴다.
판의 선은 어느 화면에서나 또렷하도록 앱이 직접 그린다(BoardView.kt).
사용법: python tools/make_board_art.py <han.webp> <cho.webp> <board.webp>
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image
from scipy import ndimage

OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/drawable-nodpi"
OUT.mkdir(parents=True, exist_ok=True)
SIZE = 224
# 그림에서 각 기물이 처음 나오는 순서(위에서 아래, 왼쪽에서 오른쪽)
ORDER = {"king": 0, "guard": 1, "chariot": 3, "cannon": 4, "horse": 7, "elephant": 8, "soldier": 11}


def save(img, name, quality=90):
    img.save(OUT / f"{name}.webp", quality=quality, method=6)
    print(name, img.size, (OUT / f"{name}.webp").stat().st_size, "바이트")


def cut(path):
    rgba = np.array(Image.open(path).convert("RGBA"))
    label, _ = ndimage.label(rgba[..., 3] > 100)
    boxes = [s for s in ndimage.find_objects(label) if s[0].stop - s[0].start > 150]
    boxes.sort(key=lambda s: (round(s[0].start / 40), s[1].start))
    assert len(boxes) == 16, len(boxes)
    for name, i in ORDER.items():
        rows, cols = boxes[i]
        cy, cx = (rows.start + rows.stop) / 2, (cols.start + cols.stop) / 2
        half = max(rows.stop - rows.start, cols.stop - cols.start) / 2 + 2
        yield name, Image.fromarray(rgba).resize((SIZE, SIZE), Image.LANCZOS, (cx - half, cy - half, cx + half, cy + half))


def blank(img):
    """글자를 지운 빈 기물. 글자 없는 자리의 색으로 앞면의 완만한 색 변화를 맞춰 메운다."""
    a = np.array(img).astype(float)
    y, x = np.mgrid[-1:1:SIZE * 1j, -1:1:SIZE * 1j]
    face = (np.maximum(np.maximum(abs(x), abs(y)), (abs(x) + abs(y)) / 1.4142) < 0.79)
    base = np.median(a[face][:, :3], axis=0)
    glyph = face & (abs(a[..., :3] - base).sum(2) > 45)
    glyph = ndimage.binary_dilation(glyph, iterations=5) & face
    terms = np.stack([np.ones_like(x), x, y, x * x, y * y, x * y], -1)
    known = face & ~glyph
    soft = ndimage.gaussian_filter(glyph.astype(float), 2)[..., None]
    fit = np.stack([terms @ np.linalg.lstsq(terms[known], a[..., c][known], rcond=None)[0] for c in range(3)], -1)
    a[..., :3] = np.where(glyph[..., None], fit, a[..., :3]) * soft + a[..., :3] * (1 - soft)
    a[..., :3] = np.where(glyph[..., None], fit, a[..., :3])
    return Image.fromarray(a.clip(0, 255).astype(np.uint8))


def white(body):
    """푸른 기를 뺀 흰 기물. 밝고 어두운 모양은 그대로 둔다."""
    a = np.array(body).astype(float)
    light = a[..., :3].mean(2, keepdims=True)
    face = np.median(light[80:144, 80:144])
    a[..., :3] = (light / face) ** 1.15 * np.array([250, 248, 244])
    return a


def redden(img, body):
    """붉은 바탕에 새긴 크림색 글자를 떠서 흰 기물에 진홍색으로 옮긴다."""
    a = np.array(img).astype(float)
    # 붉은 바탕은 초록빛이 거의 없고 글자는 많다.
    ink = np.clip((a[..., 1] - 45) / 90, 0, 1)
    y, x = np.mgrid[-1:1:SIZE * 1j, -1:1:SIZE * 1j]
    # 가장자리의 반사광은 글자가 아니다.
    ink *= np.maximum(np.maximum(abs(x), abs(y)), (abs(x) + abs(y)) / 1.4142) < 0.74
    # 새긴 깊이가 보이도록 원래 글자의 밝기 차이를 조금 남긴다.
    deep = a[..., :3].mean(2)
    shade = np.clip(1 + (deep - np.percentile(deep[ink > 0.9], 60)) / 255 * 0.55, 0.78, 1.06)
    red = np.array(RED) * shade[..., None]
    out = body.copy()
    out[..., :3] = red * ink[..., None] + body[..., :3] * (1 - ink[..., None])
    return Image.fromarray(out.clip(0, 255).astype(np.uint8))


# 정통 진홍색 #D1121C
RED = (0xD1, 0x12, 0x1C)


def fill(a, mask):
    """가로줄마다, 가려진 곳을 양옆을 뒤집어 온 무늬로 부드럽게 잇는다."""
    out = a.copy()
    h, w = mask.shape
    for y in range(h):
        edge = np.flatnonzero(np.diff(np.concatenate([[0], mask[y].astype(int), [0]])))
        for s, e in edge.reshape(-1, 2):
            at = np.arange(s, e)
            left, right = 2 * s - 1 - at, 2 * e - at
            t = ((at - s + 0.5) / (e - s))[:, None]
            l_ok, r_ok = left.min() >= 0, right.max() < w
            l = a[y, left] if l_ok else a[y, right]
            r = a[y, right] if r_ok else a[y, left]
            out[y, s:e] = l * (1 - t) + r * t
    return out


def wood(path):
    # 나뭇결이 세로라서 위아래로 늘여도 티가 나지 않는다. 무늬가 찍힌 맨 아래는 쓰지 않는다.
    a = np.array(Image.open(path).convert("RGB")).astype(float)[:1800]
    def lines():
        return ndimage.binary_dilation(a.sum(2) < 405, iterations=5)

    rows = np.zeros(a.shape[:2], bool)
    rows[lines().mean(axis=1) > 0.7] = True
    a = fill(a.transpose(1, 0, 2), rows.T).transpose(1, 0, 2)
    # 가까이 붙은 선은 한 덩어리로 보아, 옆의 선을 무늬로 가져오지 않게 한다.
    a = fill(a, ndimage.binary_closing(np.pad(lines(), 40), np.ones((9, 45)))[40:-40, 40:-40])
    # 대각선이 모이는 궁은 자국이 남으므로 판 가운데의 깨끗한 결을 옮겨 덮는다.
    for top, height in (90, 440), (1470, 330):
        area = np.zeros(a.shape[:2])
        area[top + 20:top + height - (20 if top < 1000 else 0), 755:1215] = 1
        soft = ndimage.gaussian_filter(area, 9, mode="nearest")[top:top + height, 700:1270, None]
        a[top:top + height, 700:1270] = a[700:700 + height, 700:1270] * soft + a[top:top + height, 700:1270] * (1 - soft)
    save(Image.fromarray(a.clip(0, 255).astype(np.uint8)).resize((1080, 1206), Image.LANCZOS), "board_wood", 86)


def glow():
    """기물 둘레로 번지는 빛. 앱이 색을 입혀 쓴다."""
    n = 160
    y, x = np.mgrid[-1:1:n * 1j, -1:1:n * 1j]
    d = np.maximum(np.maximum(abs(x), abs(y)), (abs(x) + abs(y)) / 1.4142)
    d = ndimage.gaussian_filter(d, 3)
    v = np.clip((1 - d) / (1 - GLOW_EDGE), 0, 1) ** 1.6
    img = np.full((n, n, 4), 255, np.uint8)
    img[..., 3] = (v * 255).astype(np.uint8)
    save(Image.fromarray(img), "glow", 95)


# 빛 그림에서 기물의 가장자리가 놓이는 반지름(그림 반지름을 1로 볼 때)
GLOW_EDGE = 0.70

if __name__ == "__main__":
    han, cho, board = sys.argv[1:4]
    for name, img in cut(cho):
        save(img, f"piece_cho_{name}")
        if name == "horse":
            clean = blank(img)
            save(clean, "piece_cho_blank")
    body = white(clean)
    save(Image.fromarray(body.clip(0, 255).astype(np.uint8)), "piece_han_blank")
    for name, img in cut(han):
        save(redden(img, body), f"piece_han_{name}")
    wood(board)
    glow()
