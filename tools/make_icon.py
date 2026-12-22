# Draws the Plank logo: a ship's plank over a night sea, an "AD" crate tipping off the end.
# Output: assets/plank.png (256 px, shown in the app header) and assets/plank.ico (16-256 px).
import math, os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
S = 1024  # draw big, scale down

def draw():
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    c = S // 2
    # badge
    d.ellipse([40, 40, S - 40, S - 40], fill=(6, 13, 27, 255))
    for i in range(60):  # soft sky glow
        r = 430 - i * 4
        a = int(2 + i * 0.9)
        d.ellipse([c - r, c - 140 - r, c + r, c - 140 + r], fill=(22, 41, 74, a))
    d.ellipse([40, 40, S - 40, S - 40], outline=(0, 229, 255, 255), width=26)
    # sea
    sea = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sea)
    sd.rectangle([0, 690, S, S], fill=(10, 32, 64, 255))
    for k, y in enumerate((700, 770, 840)):
        pts = [(x, y + 16 * math.sin(x / 55.0 + k)) for x in range(0, S + 10, 8)]
        sd.line(pts, fill=(0, 229, 255, 200 - k * 50), width=16 - k * 3)
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).ellipse([66, 66, S - 66, S - 66], fill=255)
    im.paste(sea, (0, 0), Image.composite(sea, Image.new("RGBA", (S, S)), mask).split()[3])
    d = ImageDraw.Draw(im)
    # ship side (left) and the plank
    d.polygon([(66, 470), (300, 470), (330, 760), (66, 760)], fill=(70, 44, 26, 255))
    d.rectangle([66, 452, 312, 486], fill=(232, 226, 208, 255))
    d.polygon([(250, 470), (690, 498), (690, 548), (250, 520)], fill=(196, 150, 96, 255))
    d.polygon([(250, 470), (690, 498), (690, 512), (250, 484)], fill=(226, 186, 128, 255))
    for x in (360, 470, 580):
        y = 470 + (x - 250) * 28 / 440
        d.line([(x, y + 4), (x, y + 46)], fill=(120, 82, 46, 255), width=8)
    # the AD crate, tipping off the end
    crate = Image.new("RGBA", (300, 300), (0, 0, 0, 0))
    cd = ImageDraw.Draw(crate)
    cd.rounded_rectangle([40, 40, 260, 260], radius=34, fill=(255, 93, 108, 255), outline=(255, 214, 220, 255), width=14)
    try:
        f = ImageFont.truetype("C:/Windows/Fonts/segoeuib.ttf", 120)
    except Exception:
        f = ImageFont.load_default()
    tb = cd.textbbox((0, 0), "AD", font=f)
    cd.text((150 - (tb[2] - tb[0]) / 2 - tb[0], 150 - (tb[3] - tb[1]) / 2 - tb[1]), "AD", font=f, fill=(255, 255, 255, 255))
    crate = crate.rotate(-32, resample=Image.BICUBIC, expand=True)
    im.alpha_composite(crate, (600, 300))
    # motion arcs + splash
    d = ImageDraw.Draw(im)
    d.arc([520, 250, 900, 630], 200, 250, fill=(255, 181, 71, 255), width=14)
    d.arc([560, 300, 860, 600], 205, 245, fill=(255, 181, 71, 160), width=10)
    for ang, ln in ((-60, 70), (-90, 90), (-120, 70)):
        a = math.radians(ang)
        x0, y0 = 780, 700
        d.line([(x0 + 20 * math.cos(a), y0 + 20 * math.sin(a)), (x0 + ln * math.cos(a), y0 + ln * math.sin(a))], fill=(0, 229, 255, 255), width=14)
    return im

def main():
    im = draw()
    os.makedirs(os.path.join(ROOT, "assets"), exist_ok=True)
    im.resize((256, 256), Image.LANCZOS).save(os.path.join(ROOT, "assets", "plank.png"))
    im.resize((256, 256), Image.LANCZOS).save(os.path.join(ROOT, "assets", "plank.ico"), sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    print("ok")

main()
