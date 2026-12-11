#!/usr/bin/env python3
"""Original procedural launcher icon (rain-slicked midnight steel + crimson/ivory octagonal crest)
for Shadow of the Tomb Raider Android across all mipmap densities. Pure Python (zero external assets).
usage: make_icon.py <res dir>"""
import math, os, struct, sys, zlib

def write_png(path, w, h, rgba):
    def chunk(tag, data):
        return struct.pack('>I', len(data)) + tag + data + struct.pack('>I', zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = bytearray()
    row = w * 4
    for y in range(h):
        raw.append(0)
        raw.extend(rgba[y * row:(y + 1) * row])
    png = b'\x89PNG\r\n\x1a\n'
    png += chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0))
    png += chunk(b'IDAT', zlib.compress(bytes(raw), 9))
    png += chunk(b'IEND', b'')
    os.makedirs(os.path.dirname(path) or '.', exist_ok=True)
    with open(path, 'wb') as f:
        f.write(png)

def render(size):
    out = bytearray(size * size * 4)
    s = size / 512.0
    for y in range(size):
        for x in range(size):
            px, py = (x + 0.5) / s, (y + 0.5) / s
            bx = max(16 + 108 - px, px - (496 - 108), 0.0)
            by = max(16 + 108 - py, py - (496 - 108), 0.0)
            if bx * bx + by * by > 108 * 108:
                continue

            # Dark stormy slate background with subtle crimson radial vignette
            dx, dy = px - 256.0, py - 256.0
            dist = math.hypot(dx, dy)
            t = max(0.0, min(1.0, py / 512.0))
            glow = max(0.0, 1.0 - dist / 260.0) ** 1.8
            r = int(16 + 12 * t + 56 * glow)
            g = int(14 + 10 * t + 10 * glow)
            b = int(18 + 14 * t + 12 * glow)
            a = 255

            # Diagonal rain streaks in background
            rain = ((int(px * 0.9 + py * 0.35) % 41) == 0) and ((int(py) % 29) < 12)
            if rain and dist > 165:
                r = min(255, r + 24)
                g = min(255, g + 26)
                b = min(255, b + 34)

            # Octagonal segmented umbrella-inspired geometric crest (original procedural geometry)
            ax, ay = abs(dx), abs(dy)
            oct_r = max(ax, ay, (ax + ay) * 0.70710678)
            if 28.0 < oct_r < 178.0:
                ang = (math.atan2(dy, dx) + math.pi + math.pi / 8.0) % (2.0 * math.pi)
                seg = int(ang / (math.pi / 4.0)) % 8
                # Subtle dark seam between segments
                seg_frac = (ang % (math.pi / 4.0)) / (math.pi / 4.0)
                seam = (seg_frac < 0.045 or seg_frac > 0.955) and oct_r > 42.0
                if seam or oct_r > 168.0 or oct_r < 38.0:
                    r, g, b = 22, 18, 20
                else:
                    shade = 0.78 + 0.22 * (1.0 - abs(oct_r - 108.0) / 80.0)
                    if seg % 2 == 0:
                        r = int(208 * shade)
                        g = int(30 * shade)
                        b = int(34 * shade)
                    else:
                        r = int(228 * shade)
                        g = int(224 * shade)
                        b = int(218 * shade)
            elif oct_r <= 28.0:
                # Metallic center hub
                shade = 0.65 + 0.35 * (1.0 - dist / 28.0)
                r = int(42 * shade)
                g = int(44 * shade)
                b = int(48 * shade)

            # Metallic rim ring around outer border
            if 178.0 <= oct_r <= 188.0:
                r, g, b = 96, 94, 98

            idx = (y * size + x) * 4
            out[idx:idx + 4] = bytes((min(255, r), min(255, g), min(255, b), a))
    return out

def main():
    res = sys.argv[1]
    sizes = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
    for k, sz in sizes.items():
        write_png(f'{res}/mipmap-{k}/ic_launcher.png', sz, sz, render(sz))
    write_png('docs/icon_512.png', 512, 512, render(512))

if __name__ == '__main__':
    main()
