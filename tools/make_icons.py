#!/usr/bin/env python3
"""Builds every launcher icon from one square picture.

usage: python3 tools/make_icons.py <picture> [scale] [backdrop]

  scale    how much of the icon the picture covers: 1.0 fills it (the mask cuts
           the edges), 0.80 keeps it whole with a border around it
  backdrop "blur" (a softened copy of the picture) or "flat" (one colour)

Writes mipmap-*/ic_launcher.png, ic_launcher_round.png and ic_launcher_foreground.png,
and sets ic_launcher_background to a colour taken from the picture.
"""
import os
import re
import sys

from PIL import Image, ImageDraw, ImageFilter

DENSITIES = {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}
RES = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                   'app', 'src', 'main', 'res')


def border_colour(img):
    w, h = img.size
    px = img.load()
    tot = [0, 0, 0]
    n = 0
    for x in range(0, w, 8):
        for y in (0, 1, 2, h - 3, h - 2, h - 1):
            for a, b in ((x, y), (y, x)):
                p = px[a, b]
                tot[0] += p[0]
                tot[1] += p[1]
                tot[2] += p[2]
                n += 1
    return tuple(c // n for c in tot)


def feathered(size, radius_frac=0.24, feather_frac=0.07):
    """Rounded square with a soft edge, so the picture melts into the backdrop."""
    m = Image.new('L', (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle(
        (0, 0, size - 1, size - 1), radius=int(size * radius_frac), fill=255)
    return m.filter(ImageFilter.GaussianBlur(int(size * feather_frac)))


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    src = Image.open(sys.argv[1]).convert('RGB')
    scale = float(sys.argv[2]) if len(sys.argv) > 2 else 1.0
    backdrop = sys.argv[3] if len(sys.argv) > 3 else 'blur'

    S = 1024
    art = src.resize((S, S), Image.LANCZOS)
    flat = border_colour(art)
    soft = art.resize((S // 6, S // 6), Image.LANCZOS) \
        .filter(ImageFilter.GaussianBlur(16)).resize((S, S), Image.LANCZOS)

    def icon(size):
        bg = soft if backdrop == 'blur' else Image.new('RGB', (S, S), flat)
        canvas = bg.convert('RGBA')
        w = int(S * scale)
        piece = art.resize((w, w), Image.LANCZOS)
        if scale < 1.0:
            piece = piece.convert('RGBA')
            piece.putalpha(feathered(w))
        canvas.paste(piece, ((S - w) // 2, (S - w) // 2), piece)
        return canvas.convert('RGB').resize((size, size), Image.LANCZOS)

    for name, k in DENSITIES.items():
        launcher = int(48 * k)
        fg = int(108 * k)
        folder = os.path.join(RES, 'mipmap-' + name)
        icon(launcher).save(os.path.join(folder, 'ic_launcher.png'))
        circle = icon(launcher).convert('RGBA')
        mask = Image.new('L', circle.size, 0)
        ImageDraw.Draw(mask).ellipse((0, 0, circle.size[0] - 1, circle.size[1] - 1), fill=255)
        circle.putalpha(mask)
        circle.save(os.path.join(folder, 'ic_launcher_round.png'))
        icon(fg).save(os.path.join(folder, 'ic_launcher_foreground.png'))

    colours = os.path.join(RES, 'values', 'colors.xml')
    text = open(colours, encoding='utf-8').read()
    text = re.sub(r'<color name="ic_launcher_background">#[0-9A-Fa-f]{6}</color>',
                  '<color name="ic_launcher_background">#%02X%02X%02X</color>' % flat, text)
    open(colours, 'w', encoding='utf-8').write(text)
    print('icons written: scale %.2f, backdrop %s, background #%02X%02X%02X' % ((scale, backdrop) + flat))


if __name__ == '__main__':
    main()
