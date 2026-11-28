"""生成 Primes 的图标和 banner：深色圆角底 + 日出弧光 + 白色字母 P。"""
from PIL import Image, ImageDraw, ImageFont, ImageFilter

FONT_BOLD = r"C:\Windows\Fonts\segoeuib.ttf"
FONT_SEMI = r"C:\Windows\Fonts\seguisb.ttf"

BG_TOP = (26, 35, 48)
BG_BOTTOM = (8, 12, 18)
ORANGE = (255, 138, 61)
AMBER = (255, 190, 120)


def rounded_mask(size, radius, ss):
    m = Image.new("L", (size * ss, size * ss), 0)
    d = ImageDraw.Draw(m)
    d.rounded_rectangle([0, 0, size * ss - 1, size * ss - 1], radius=radius * ss, fill=255)
    return m.resize((size, size), Image.LANCZOS)


def vertical_gradient(size, top, bottom):
    w, h = size
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / max(1, h - 1)
        c = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        d.line([(0, y), (w, y)], fill=c)
    return img


def sun_arc(size, ss=4):
    """日出：地平线上露出半轮橙色太阳，外加柔光。"""
    w, h = size
    layer = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    cx = w * ss // 2
    horizon = int(h * ss * 0.78)
    r = int(w * ss * 0.19)

    # 外发光
    glow = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    dg = ImageDraw.Draw(glow)
    dg.ellipse([cx - int(r * 1.9), horizon - int(r * 1.9), cx + int(r * 1.9), horizon + int(r * 1.9)],
               fill=(255, 140, 60, 90))
    glow = glow.filter(ImageFilter.GaussianBlur(int(w * ss * 0.06)))
    layer.alpha_composite(glow)

    # 太阳本体：上半圆，内亮外深
    sun = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    ds = ImageDraw.Draw(sun)
    for i in range(r, 0, -2):
        t2 = i / r
        c = (int(255), int(120 + 90 * (1 - t2)), int(60 + 110 * (1 - t2)), 255)
        ds.ellipse([cx - i, horizon - i, cx + i, horizon + i], fill=c)
    # 只保留地平线以上
    mask = Image.new("L", (w * ss, h * ss), 0)
    ImageDraw.Draw(mask).rectangle([0, 0, w * ss, horizon], fill=255)
    layer.paste(sun, (0, 0), Image.composite(sun.split()[3], Image.new("L", sun.size, 0), mask))
    return layer.resize((w, h), Image.LANCZOS)


def draw_letter(img, text, font_path, fsize, center, fill=(246, 248, 251, 255), shadow=True):
    d = ImageDraw.Draw(img)
    font = ImageFont.truetype(font_path, fsize)
    box = d.textbbox((0, 0), text, font=font)
    tw, th = box[2] - box[0], box[3] - box[1]
    x = center[0] - tw / 2 - box[0]
    y = center[1] - th / 2 - box[1]
    if shadow:
        sh = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ds = ImageDraw.Draw(sh)
        ds.text((x, y + fsize * 0.03), text, font=font, fill=(0, 0, 0, 150))
        sh = sh.filter(ImageFilter.GaussianBlur(fsize * 0.02))
        img.alpha_composite(sh)
    d.text((x, y), text, font=font, fill=fill)


def icon_image(size=512):
    base = vertical_gradient((size, size), BG_TOP, BG_BOTTOM).convert("RGBA")
    base.alpha_composite(sun_arc((size, size)))
    d = ImageDraw.Draw(base)
    y = int(size * 0.78)
    d.line([(size * 0.22, y), (size * 0.78, y)], fill=(255, 255, 255, 60), width=max(2, size // 240))
    draw_letter(base, "P", FONT_BOLD, int(size * 0.54), (size / 2, size * 0.40))
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(base, (0, 0), rounded_mask(size, int(size * 0.22), 4))
    return out


def make_icon(path, size=512):
    icon_image(size).save(path)
    print("icon ->", path)


def make_banner(path, w=640, h=360):
    base = vertical_gradient((w, h), BG_TOP, BG_BOTTOM).convert("RGBA")

    # 左侧图标块
    isz = int(h * 0.62)
    icon = icon_image(isz)
    base.alpha_composite(icon, (int(w * 0.06), int((h - isz) / 2)))

    d = ImageDraw.Draw(base)
    font = ImageFont.truetype(FONT_BOLD, int(h * 0.20))
    d.text((int(w * 0.06) + isz + int(w * 0.05), int(h * 0.34)), "Primelis - TV", font=font, fill=(246, 248, 251, 255))
    small = ImageFont.truetype(FONT_SEMI, int(h * 0.072))
    d.text((int(w * 0.06) + isz + int(w * 0.055), int(h * 0.56)), "YOUR FIRST SCREEN", font=small, fill=(255, 255, 255, 130))
    base.convert("RGB").save(path)
    print("banner ->", path)


if __name__ == "__main__":
    out = r"D:\charles\program\ai\util\modeswitch\res\drawable"
    make_icon(out + r"\icon.png")
    make_banner(out + r"\banner.png")
