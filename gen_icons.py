import zlib, struct, os

def write_png(path, px, w, h):
    # px: list of rows, each row list of (r,g,b,a)
    raw = b''
    for row in px:
        raw += b'\x00'  # filter none
        for (r, g, b, a) in row:
            raw += struct.pack('BBBB', r, g, b, a)
    def chunk(typ, data):
        c = typ + data
        return struct.pack('>I', len(data)) + c + struct.pack('>I', zlib.crc32(c) & 0xffffffff)
    sig = b'\x89PNG\r\n\x1a\n'
    ihdr = struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0)  # 8-bit RGBA
    idat = zlib.compress(raw, 9)
    with open(path, 'wb') as f:
        f.write(sig + chunk(b'IHDR', ihdr) + chunk(b'IDAT', idat) + chunk(b'IEND', b''))

W = H = 18
def blank():
    return [[(0,0,0,0) for _ in range(W)] for _ in range(H)]

def rect(px, x0, y0, x1, y1, col):
    for y in range(max(0,y0), min(H,y1+1)):
        for x in range(max(0,x0), min(W,x1+1)):
            px[y][x] = col

def ellipse(px, cx, cy, rx, ry, col):
    for y in range(H):
        for x in range(W):
            if ((x-cx)/rx)**2 + ((y-cy)/ry)**2 <= 1.0:
                px[y][x] = col

# ---------------- TOTEM SICKNESS (gold totem, red eyes) ----------------
GOLD=(214,170,55,255); LGOLD=(240,208,98,255); DARK=(92,66,20,255)
RED=(215,35,35,255); FACE=(60,42,12,255)
t = blank()
# body capsule
rect(t, 5, 2, 12, 16, GOLD)
rect(t, 5, 2, 12, 2, LGOLD)
rect(t, 6, 3, 11, 8, LGOLD)      # lighter head/face plate
# outline sides
rect(t, 4, 3, 4, 15, DARK); rect(t, 13, 3, 13, 15, DARK)
rect(t, 5, 1, 12, 1, DARK); rect(t, 5, 17, 12, 17, DARK)
# red eyes (solid 2x2 each) with a tiny dark center
rect(t, 6, 5, 7, 6, RED)
rect(t, 10, 5, 11, 6, RED)
rect(t, 7, 6, 7, 6, FACE); rect(t, 10, 6, 10, 6, FACE)
# mouth
rect(t, 7, 9, 10, 9, FACE)
rect(t, 7, 10, 10, 10, DARK)
# chest mark
rect(t, 7, 12, 10, 13, DARK)
rect(t, 8, 12, 9, 13, GOLD)
write_png('src/main/resources/assets/serverbalance/textures/mob_effect/totem_sickness.png', t, W, H)

# ---------------- TOXICITY (green skull) ----------------
BONE=(150,214,120,255); BGREEN=(96,168,70,255); HOLE=(28,44,20,255)
s = blank()
# cranium
ellipse(s, 9, 7, 6, 6, BONE)
rect(s, 4, 9, 13, 12, BONE)      # jaw block
# jaw taper
rect(s, 6, 13, 11, 14, BONE)
# eye sockets
ellipse(s, 6, 7, 1, 1, HOLE); ellipse(s, 11, 7, 1, 1, HOLE)
rect(s, 6, 6, 6, 7, HOLE); rect(s, 11, 6, 11, 7, HOLE)
# nose
rect(s, 8, 9, 9, 10, HOLE)
# teeth lines
for x in (6,8,10):
    rect(s, x, 12, x, 13, HOLE)
# shading
rect(s, 3, 6, 3, 9, BGREEN); rect(s, 14, 6, 14, 9, BGREEN)
write_png('src/main/resources/assets/serverbalance/textures/mob_effect/toxicity.png', s, W, H)

print('generated totem_sickness.png and toxicity.png (18x18 RGBA)')
for f in ('totem_sickness','toxicity'):
    p=f'src/main/resources/assets/serverbalance/textures/mob_effect/{f}.png'
    print(p, os.path.getsize(p), 'bytes')
# ---------------- scaled previews for chat ----------------
def upscale(px, w, h, k):
    out = [[(0,0,0,0)]*(w*k) for _ in range(h*k)]
    for y in range(h):
        for x in range(w):
            c = px[y][x]
            for dy in range(k):
                for dx in range(k):
                    out[y*k+dy][x*k+dx] = c
    return out

import os
os.makedirs('/d/mcmods/dist/preview', exist_ok=True)
write_png('/d/mcmods/dist/preview/totem_sickness_icon.png', upscale(t, W, H, 10), W*10, H*10)
write_png('/d/mcmods/dist/preview/toxicity_icon.png', upscale(s, W, H, 10), W*10, H*10)
print('previews written')
