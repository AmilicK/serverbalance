import zlib, struct, sys

def read_png(path):
    data = open(path, 'rb').read()
    assert data[:8] == b'\x89PNG\r\n\x1a\n', 'not png'
    pos = 8
    idat = b''
    plte = None
    w = h = bd = ct = None
    while pos < len(data):
        ln = struct.unpack('>I', data[pos:pos+4])[0]
        typ = data[pos+4:pos+8]
        chunk = data[pos+8:pos+8+ln]
        if typ == b'IHDR':
            w, h, bd, ct, comp, filt, inter = struct.unpack('>IIBBBBB', chunk)
        elif typ == b'PLTE':
            plte = [tuple(chunk[i:i+3]) for i in range(0, len(chunk), 3)]
        elif typ == b'IDAT':
            idat += chunk
        elif typ == b'IEND':
            break
        pos += 12 + ln
    raw = zlib.decompress(idat)
    bpp = {0:1, 2:3, 3:1, 4:2, 6:4}[ct]
    stride = w * bpp
    out = []
    prev = bytearray(stride)
    i = 0
    for y in range(h):
        f = raw[i]; i += 1
        line = bytearray(raw[i:i+stride]); i += stride
        if f == 1:
            for x in range(bpp, stride):
                line[x] = (line[x] + line[x-bpp]) & 0xFF
        elif f == 2:
            for x in range(stride):
                line[x] = (line[x] + prev[x]) & 0xFF
        elif f == 3:
            for x in range(stride):
                a = line[x-bpp] if x >= bpp else 0
                line[x] = (line[x] + ((a + prev[x]) >> 1)) & 0xFF
        elif f == 4:
            for x in range(stride):
                a = line[x-bpp] if x >= bpp else 0
                b = prev[x]
                c = prev[x-bpp] if x >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p-a), abs(p-b), abs(p-c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[x] = (line[x] + pr) & 0xFF
        out.append(line)
        prev = line
    px = [[None]*w for _ in range(h)]
    for y in range(h):
        line = out[y]
        for x in range(w):
            if ct == 3:
                idx = line[x]
                px[y][x] = plte[idx] if idx < len(plte) else (0, 0, 0)
            elif ct == 6:
                px[y][x] = tuple(line[x*bpp:x*bpp+4])
            elif ct == 2:
                px[y][x] = tuple(line[x*bpp:x*bpp+3])
            elif ct == 4:
                px[y][x] = (line[x*2], line[x*2], line[x*2], line[x*2+1])
            elif ct == 0:
                px[y][x] = (line[x], line[x], line[x], 255)
    return w, h, px, plte

def ascii_art(w, h, px, title):
    print('==== %s (%dx%d) ====' % (title, w, h))
    uniq = {}
    for y in range(h):
        for x in range(w):
            c = px[y][x]
            if c is not None and c not in uniq:
                uniq[c] = chr(ord('A') + len(uniq)) if len(uniq) < 26 else '?'
    for y in range(h):
        row = ''
        for x in range(w):
            c = px[y][x]
            if c is None:
                row += ' '
            elif len(c) == 4 and c[3] == 0:
                row += ' '
            else:
                row += uniq.get(c, '?')
        print('%2d %s' % (y, row))
    print('legend:')
    for c, l in sorted(uniq.items(), key=lambda kv: kv[1]):
        print('  %s = %s' % (l, c))

if __name__ == '__main__':
    for p in sys.argv[1:]:
        w, h, px, plte = read_png(p)
        ascii_art(w, h, px, p.split('/')[-1])