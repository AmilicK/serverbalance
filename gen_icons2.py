import zlib, struct, os
from decode_png import read_png

def write_png(path, px, w, h):
    raw = b''
    for row in px:
        raw += b'\x00'
        for (r, g, b, a) in row:
            raw += struct.pack('BBBB', r, g, b, a)
    def chunk(typ, data):
        c = typ + data
        return struct.pack('>I', len(data)) + c + struct.pack('>I', zlib.crc32(c) & 0xffffffff)
    sig = b'\x89PNG\r\n\x1a\n'
    ihdr = struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0)
    idat = zlib.compress(raw, 9)
    d = os.path.dirname(path)
    if d:
        os.makedirs(d, exist_ok=True)
    with open(path, 'wb') as f:
        f.write(sig + chunk(b'IHDR', ihdr) + chunk(b'IDAT', idat) + chunk(b'IEND', b''))

def upscale(px, w, h, k):
    out = [[(0, 0, 0, 0)] * (w * k) for _ in range(h * k)]
    for y in range(h):
        for x in range(w):
            c = px[y][x]
            for dy in range(k):
                for dx in range(k):
                    out[y * k + dy][x * k + dx] = c
    return out

RES = 'src/main/resources/assets/serverbalance/textures/mob_effect'
PREV = 'D:/mcmods/dist/preview'

# ================= TOTEM SICKNESS: real vanilla totem, green eyes -> red =================
tw, th, tpx, _ = read_png('D:/mcmods/mc-src/assets/minecraft/textures/item/totem_of_undying.png')
GREEN = {
    (65, 230, 127): (255, 74, 74),   # bright green glow -> bright red
    (0, 187, 70): (198, 24, 24),     # green -> dark red
}
totem = [[(0, 0, 0, 0) for _ in range(18)] for _ in range(18)]
ox, oy = 1, 1
for y in range(th):
    for x in range(tw):
        c = tpx[y][x]
        if c is None or c == (0, 0, 0):
            continue  # transparent background
        rgb = (c[0], c[1], c[2])
        rgb = GREEN.get(rgb, rgb)
        totem[oy + y][ox + x] = (rgb[0], rgb[1], rgb[2], 255)
write_png(f'{RES}/totem_sickness.png', totem, 18, 18)
write_png(f'{PREV}/totem_sickness_icon.png', upscale(totem, 18, 18, 10), 180, 180)

# ================= TOXICITY: hand-crafted sickly skull =================
# o=outline b=bone w=highlight k=socket
GRID = [
    "..................",
    "..................",
    ".......oooo.......",
    "......owwwwo......",
    ".....owwwwwwo.....",
    "....obbbbbbbbo....",
    "....okkbbbbkko....",
    "....okkbbbbkko....",
    "....obbbkkbbbo....",
    ".....obbbbbbo.....",
    ".....obkbkbbo.....",
    ".....obkbkbbo.....",
    "......obbbbo......",
    ".......oooo.......",
    "..................",
    "..................",
    "..................",
    "..................",
]
COL = {
    '.': (0, 0, 0, 0),
    'o': (92, 122, 44, 255),
    'b': (158, 194, 94, 255),
    'w': (201, 226, 132, 255),
    'k': (26, 36, 15, 255),
}
for i, row in enumerate(GRID):
    assert len(row) == 18, f'row {i} len {len(row)}'
tox = [[COL[ch] for ch in row] for row in GRID]
write_png(f'{RES}/toxicity.png', tox, 18, 18)
write_png(f'{PREV}/toxicity_icon.png', upscale(tox, 18, 18, 10), 180, 180)

print('written:')
for f in ('totem_sickness', 'toxicity'):
    print(' ', f'{RES}/{f}.png', os.path.getsize(f'{RES}/{f}.png'), 'bytes')
    print('  preview', f'{PREV}/{f}_icon.png', os.path.getsize(f'{PREV}/{f}_icon.png'), 'bytes')