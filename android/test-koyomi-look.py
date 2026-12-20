# ズバリ暦の見た目の試験（テスターの指摘 12/12 の3つ）。画面の写真（PNG）と画面の部品の一覧（uiautomator の xml）を読んで確かめる
#   bar  <png> <density> [色]                 上の帯（設定の色。省略時はラベンダー #6A4C93）の高さを dp で出す
#   count <png> <色>                          その色に近い点の数（ウィジェットに選んだ色が出ているか）
#   moon <png> <ui.xml> <density> <scale> <行の数>   月の形が六曜の文字にかかっていないか（かかっていたら 1 で終わる）
#   oneline <ui.xml> <density> <文字>          その文字のボタンが1行に収まっているか（2行なら 1 で終わる）
# PNG の読み込みは Python だけで書いている（試験の機械に Pillow が無くても動くように）
import re, struct, sys, zlib


def png(path):
    d = open(path, 'rb').read()
    assert d[:8] == b'\x89PNG\r\n\x1a\n', 'PNG ではない'
    i = 8; idat = b''; w = h = ct = 0
    while i < len(d):
        n = struct.unpack('>I', d[i:i + 4])[0]; t = d[i + 4:i + 8]; c = d[i + 8:i + 8 + n]
        if t == b'IHDR':
            w, h, bd, ct, _, _, il = struct.unpack('>IIBBBBB', c)
            assert bd == 8 and il == 0 and ct in (2, 6), f'読めない形の PNG（bit={bd} color={ct} interlace={il}）'
        elif t == b'IDAT': idat += c
        i += 12 + n
    bpp = 4 if ct == 6 else 3
    raw = zlib.decompress(idat); st = w * bpp
    rows = []; prev = bytearray(st); o = 0
    for y in range(h):
        f = raw[o]; line = bytearray(raw[o + 1:o + 1 + st]); o += 1 + st
        for x in range(st):
            a = line[x - bpp] if x >= bpp else 0; b = prev[x]; cc = prev[x - bpp] if x >= bpp else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + b) & 255
            elif f == 3: line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - cc; pa, pb, pc = abs(p - a), abs(p - b), abs(p - cc)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else cc)) & 255
        rows.append(line); prev = line
    return w, h, bpp, rows


def px(img, x, y):
    w, h, bpp, rows = img
    r = rows[y]; return r[x * bpp], r[x * bpp + 1], r[x * bpp + 2]


def near(c, t, lim):
    return (c[0] - t[0]) ** 2 + (c[1] - t[1]) ** 2 + (c[2] - t[2]) ** 2 <= lim * lim


def rgb(v): return ((v >> 16) & 255, (v >> 8) & 255, v & 255)


def bounds(n):
    return list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups()))


mode = sys.argv[1]
if mode == 'bar':
    img = png(sys.argv[2]); dens = float(sys.argv[3]) / 160
    G = rgb(int(sys.argv[4], 16) if len(sys.argv) > 4 else 0x6A4C93)
    # 左端から少し入った所を上から下へ見て、色の帯が続く長さを数える
    best = 0
    for x in (3, 6):
        run = 0; mx = 0
        for y in range(img[1] // 3):
            if near(px(img, x, y), G, 12): run += 1; mx = max(mx, run)
            else: run = 0
        best = max(best, mx)
    print(f'{best / dens:.1f}')
elif mode == 'count':
    img = png(sys.argv[2]); G = rgb(int(sys.argv[3], 16))
    n = sum(1 for y in range(0, img[1], 2) for x in range(0, img[0], 2) if near(px(img, x, y), G, 10))
    print(n)
elif mode == 'moon':
    img = png(sys.argv[2]); xml = open(sys.argv[3], encoding='utf-8').read()
    dens = float(sys.argv[4]) / 160; scale = float(sys.argv[5]); nrows = int(sys.argv[6])
    W = img[0]
    # 月の表（MonthView）＝画面の幅いっぱいの android.view.View のうち一番大きいもの
    cand = [bounds(n) for n in re.findall(r'<node [^>]*class="android.view.View"[^>]*>', xml)]
    cand = [b for b in cand if b[2] - b[0] >= W * 0.9]
    if not cand:
        print('月の表が見つからない。View の部品：', [bounds(n) for n in re.findall(r'<node [^>]*class="android.view.View"[^>]*>', xml)][:6]); sys.exit(1)
    mv = max(cand, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))
    print('月の表の位置', mv)
    x1, y1, x2, y2 = mv
    cw = (x2 - x1) / 7
    hh = 26 * dens * scale
    ch = (y2 - y1 - hh) / nrows
    MOON = [rgb(0xFFD54F), rgb(0x455A64)]
    RK = [rgb(0xC2185B), rgb(0x757575), rgb(0x8D6E63)]
    pad = 3 * dens
    rk_h = pad + 9.5 * dens * scale + 2 * dens   # 六曜の文字の行の下の端（セルの上から）
    # 月の形の色の点を集めて、まとまり（セルごと）に分ける
    pts = {}
    for y in range(int(y1 + hh) + 1, y2):
        for x in range(x1, x2):
            c = px(img, x, y)
            if any(near(c, m, 26) for m in MOON):
                col = int((x - x1) / cw)
                pts.setdefault(col, []).append((x, y))
    # 列の中を、縦に離れたかたまり（行ごと）に分ける
    moons = []
    for col, ps in pts.items():
        ps.sort(key=lambda p: p[1])
        grp = [ps[0]]
        for p in ps[1:]:
            if p[1] - grp[-1][1] > 3 * dens: moons.append((col, grp)); grp = [p]
            else: grp.append(p)
        moons.append((col, grp))
    moons = [(c, g) for c, g in moons if len(g) >= 8 * dens * dens]   # 小さすぎる点（字のにじみ）は月ではない
    ng = 0
    rows = None
    for col, g in moons:
        mx1 = min(p[0] for p in g); mx2 = max(p[0] for p in g); my1 = min(p[1] for p in g); my2 = max(p[1] for p in g)
        # このかたまりのセルの上の端（行の高さは表の高さから）
        cx1 = x1 + col * cw; cx2 = cx1 + cw
        # 行の上の端（表の高さを行の数で割る）
        ty = int(y1 + hh + int((my1 - y1 - hh) / ch) * ch) + 1
        # 六曜の文字の点の範囲（セルの右半分・上の行）
        rx = [x for y in range(ty, int(min(ty + rk_h, y2))) for x in range(int(cx1 + cw / 3), int(cx2) - 1)
              if any(near(px(img, x, y), r, 40) for r in RK)]
        ry = [y for y in range(ty, int(min(ty + rk_h, y2))) for x in range(int(cx1 + cw / 3), int(cx2) - 1)
              if any(near(px(img, x, y), r, 40) for r in RK)]
        if not rx:
            print(f'月 列{col} y{my1}-{my2} x{mx1}-{mx2}：六曜は出ていない'); continue
        over = not (mx2 < min(rx) or mx1 > max(rx) or my2 < min(ry) or my1 > max(ry))
        print(f'月 列{col} y{my1}-{my2} x{mx1}-{mx2}／六曜 x{min(rx)}-{max(rx)} y{min(ry)}-{max(ry)}：{"かかっている" if over else "かかっていない"}')
        if over: ng += 1
    print(f'月の形 {len(moons)} 個、六曜にかかっているもの {ng} 個')
    if len(moons) == 0: print('月の形が1つも見つからない（試験にならない）'); sys.exit(1)
    sys.exit(1 if ng else 0)
elif mode == 'oneline':
    xml = open(sys.argv[2], encoding='utf-8').read(); dens = float(sys.argv[3]) / 160; want = sys.argv[4]
    for n in re.findall(r'<node [^>]*>', xml):
        if f'text="{want}"' in n:
            b = bounds(n); hdp = (b[3] - b[1]) / dens
            print(f'「{want}」の高さ {hdp:.1f}dp'); sys.exit(0 if hdp <= 52 else 1)
    print(f'「{want}」が見つからない'); sys.exit(1)
