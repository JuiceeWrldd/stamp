"""Genera medios de prueba sin dependencias: una foto PNG y varios GIF animados."""
import math
import struct
import sys
import zlib
import os

out = sys.argv[1]
os.makedirs(out, exist_ok=True)


# ---------------- PNG ----------------
def png(path, w, h, pixel):
    raw = bytearray()
    for y in range(h):
        raw.append(0)
        for x in range(w):
            raw += bytes(pixel(x, y))

    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
    open(path, "wb").write(data)


def photo(x, y):
    # cielo + pasto + un muñeco naranja en el centro
    w, h = 900, 1200
    if y < h * 0.7:
        r, g, b = 120 + y // 12, 170 + y // 20, 235
    else:
        r, g, b = 60, 150 + (x * 7 + y * 3) % 30, 70
    cx = w / 2
    if (x - cx) ** 2 + (y - 360) ** 2 < 130 ** 2:  # cabeza
        r, g, b = 250, 180, 120
        if (x - cx + 45) ** 2 + (y - 340) ** 2 < 15 ** 2 or (x - cx - 45) ** 2 + (y - 340) ** 2 < 15 ** 2:
            r, g, b = 30, 30, 30
    elif abs(x - cx) < 150 and 480 < y < 900:  # cuerpo
        r, g, b = 220, 60, 80
    elif abs(x - cx) < 60 and 900 <= y < 1100 and abs(x - cx) > 12:  # piernas
        r, g, b = 40, 60, 150
    return (min(r, 255), min(g, 255), min(b, 255))


png(os.path.join(out, "stamp_foto.png"), 900, 1200, photo)


# ---------------- GIF ----------------
def lzw(indices, min_code):
    clear = 1 << min_code
    eoi = clear + 1
    out_bits = []
    bitbuf, nbits = 0, 0
    data = bytearray()

    def emit(code, size):
        nonlocal bitbuf, nbits
        bitbuf |= code << nbits
        nbits += size
        while nbits >= 8:
            data.append(bitbuf & 0xFF)
            bitbuf >>= 8
            nbits -= 8

    size = min_code + 1
    table = {}
    nxt = eoi + 1
    emit(clear, size)
    prefix = None
    for px in indices:
        if prefix is None:
            prefix = (px,)
            continue
        cand = prefix + (px,)
        if cand in table or len(cand) == 1:
            prefix = cand
            continue
        emit(table[prefix] if len(prefix) > 1 else prefix[0], size)
        if nxt < 4096:
            table[cand] = nxt
            nxt += 1
            if nxt > (1 << size) and size < 12:
                size += 1
        else:
            emit(clear, size)
            table = {}
            nxt = eoi + 1
            size = min_code + 1
        prefix = (px,)
    if prefix is not None:
        emit(table[prefix] if len(prefix) > 1 else prefix[0], size)
    emit(eoi, size)
    if nbits:
        data.append(bitbuf & 0xFF)
    blocks = bytearray([min_code])
    for i in range(0, len(data), 255):
        part = data[i:i + 255]
        blocks.append(len(part))
        blocks += part
    blocks.append(0)
    return bytes(blocks)


PALETTE = [(0, 0, 0), (255, 255, 255), (255, 64, 129), (64, 196, 255), (105, 240, 174), (255, 235, 59), (124, 77, 255), (255, 152, 0)]
PALETTE += [(i, i, i) for i in range(256 - len(PALETTE))]


def gif(path, w, h, frames, loop=True, global_pal=True, interlace=False):
    """frames: lista de dict(x,y,w,h,pixels(list idx),delay(cs),disposal,transparent(idx|None),local_pal)"""
    b = bytearray(b"GIF89a")
    b += struct.pack("<HHBBB", w, h, 0xF7 if global_pal else 0x70, 0, 0)
    if global_pal:
        for c in PALETTE:
            b += bytes(c)
    if loop:
        b += b"\x21\xFF\x0BNETSCAPE2.0\x03\x01\x00\x00\x00"
    for f in frames:
        t = f.get("transparent")
        packed = (f.get("disposal", 1) << 2) | (1 if t is not None else 0)
        b += b"\x21\xF9\x04" + struct.pack("<BHB", packed, f["delay"], t or 0) + b"\x00"
        flags = 0
        if f.get("local_pal"):
            flags |= 0x87
        if interlace:
            flags |= 0x40
        b += b"\x2C" + struct.pack("<HHHHB", f["x"], f["y"], f["w"], f["h"], flags)
        if f.get("local_pal"):
            for c in f["local_pal"]:
                b += bytes(c)
        px = f["pixels"]
        if interlace:
            rows = [px[r * f["w"]:(r + 1) * f["w"]] for r in range(f["h"])]
            order = list(range(0, f["h"], 8)) + list(range(4, f["h"], 8)) + list(range(2, f["h"], 4)) + list(range(1, f["h"], 2))
            px = [p for r in order for p in rows[r]]
        b += lzw(px, 8)
    b += b"\x3B"
    open(path, "wb").write(b)


W = H = 240


def ball_frame(i, n, bg):
    px = []
    cx = 40 + (W - 80) * (0.5 + 0.5 * math.sin(2 * math.pi * i / n))
    for y in range(H):
        for x in range(W):
            if (x - cx) ** 2 + (y - 120) ** 2 < 35 ** 2:
                px.append(2 + (i // 3) % 5)
            else:
                px.append(bg)
    return px


# 1) Pelota que rebota, con fondo transparente y "restaurar al fondo" (disposal 2)
n = 24
gif(os.path.join(out, "stamp_pelota_transparente.gif"), W, H,
    [dict(x=0, y=0, w=W, h=H, pixels=ball_frame(i, n, 0), delay=6, disposal=2, transparent=0) for i in range(n)])

# 2) Cuadros parciales: primero un fondo completo y luego solo rectángulos que cambian (disposal 1)
frames = [dict(x=0, y=0, w=W, h=H, pixels=[4 if (x // 30 + y // 30) % 2 else 6 for y in range(H) for x in range(W)], delay=10, disposal=1)]
for i in range(15):
    s = 40
    fx, fy = (i * 37) % (W - s), (i * 53) % (H - s)
    frames.append(dict(x=fx, y=fy, w=s, h=s, pixels=[2 + i % 6] * (s * s), delay=10, disposal=1))
gif(os.path.join(out, "stamp_parcial.gif"), W, H, frames)

# 3) Sin paleta global (solo paletas locales), entrelazado y con retardo 0 (que los navegadores tratan como 100 ms)
frames = []
for i in range(8):
    pal = [((i * 30 + k * 40) % 256, (k * 70) % 256, (255 - i * 30) % 256) for k in range(256)]
    frames.append(dict(x=0, y=0, w=W, h=H, pixels=[(x // 20 + y // 20 + i) % 8 for y in range(H) for x in range(W)],
                       delay=0, disposal=1, local_pal=pal))
gif(os.path.join(out, "stamp_local_entrelazado.gif"), W, H, frames, global_pal=False, interlace=True)

# 4) GIF de un solo cuadro (debe abrirse como imagen fija)
gif(os.path.join(out, "stamp_un_cuadro.gif"), W, H, [dict(x=0, y=0, w=W, h=H, pixels=ball_frame(0, 1, 1), delay=0, disposal=0)], loop=False)

for f in sorted(os.listdir(out)):
    print(f, os.path.getsize(os.path.join(out, f)))
