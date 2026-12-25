#!/usr/bin/env python3
"""トラック道しるべ：道のデータを作る（GitHub Actions の中で動かす）

材料（どれも無料・出典を書けば使える）
  1. 国土地理院 ベクトルタイル「道路中心線」 experimental_rdcl（z16, GeoJSON）
       道幅の区分 rnkWidth・道路の種類 rdCtg・高速 motorway・有料 tollSect・橋/トンネル state
  2. JARTIC 交通規制情報（拡張版標準フォーマット k_2.1）の県別 ZIP
       一方通行（共通規制種別コード 11）・車両通行止め（5）
  3. OpenStreetMap（Overpass API） maxheight / maxweight の付いた道

出力
  out/michi_<県>.bin   スマホのアプリが読む道のデータ（形式は Graph.java と同じ）
  out/stats.json        数の確認用
"""
import csv, io, json, math, os, struct, sys, time, urllib.request, urllib.parse, zipfile
from concurrent.futures import ThreadPoolExecutor

UA = 'michi-data-builder (github.com/yelloweagle0009-blip/nippo)'
OUT = sys.argv[1] if len(sys.argv) > 1 else 'out'
PREF = os.environ.get('MICHI_PREF', 'yamanashi')
# 試作の範囲（経度・緯度）：甲府盆地・南アルプス市・御坂峠・河口湖
BBOX = tuple(float(v) for v in os.environ.get('MICHI_BBOX', '138.35,35.45,138.85,35.80').split(','))
Z = 16
os.makedirs(OUT, exist_ok=True)


def get(url, data=None, tries=6, timeout=60):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, data=data, headers={'User-Agent': UA})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.status, r.read()
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return 404, b''
            if e.code in (429, 502, 503, 504):
                time.sleep(5 * (i + 1)); continue
            raise
        except Exception:
            time.sleep(3 * (i + 1))
    raise RuntimeError('取れなかった: ' + url)


def tile_xy(lon, lat):
    n = 2 ** Z
    x = int((lon + 180) / 360 * n)
    y = int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n)
    return x, y


def meters(a, b):
    """経度緯度2点の距離（m）"""
    R = 6371008.8
    la1, la2 = math.radians(a[1]), math.radians(b[1])
    dla = la2 - la1
    dlo = math.radians(b[0] - a[0])
    h = math.sin(dla / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin(dlo / 2) ** 2
    return 2 * R * math.asin(math.sqrt(h))


# ───────── 1. 国土地理院の道路中心線 ─────────
x0, y1 = tile_xy(BBOX[0], BBOX[1])
x1, y0 = tile_xy(BBOX[2], BBOX[3])
tiles = [(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1)]
print('タイル', len(tiles), '枚', flush=True)


CACHE = os.environ.get('MICHI_CACHE', 'cache')
os.makedirs(os.path.join(CACHE, 'rdcl'), exist_ok=True)


def fetch_tile(t):
    x, y = t
    fp = os.path.join(CACHE, 'rdcl', f'{x}_{y}.geojson')
    if os.path.exists(fp):          # 前に取ったタイル（GitHub の cache に残す）。中身が空なら道が無いタイル
        body = open(fp, 'rb').read()
        return t, (json.loads(body) if body else None)
    st, body = get(f'https://cyberjapandata.gsi.go.jp/xyz/experimental_rdcl/{Z}/{x}/{y}.geojson')
    body = body if st == 200 else b''
    open(fp, 'wb').write(body)
    return t, (json.loads(body) if body else None)


feats = []
got = 0
with ThreadPoolExecutor(6) as ex:
    for i, (t, gj) in enumerate(ex.map(fetch_tile, tiles)):
        if gj:
            got += 1
            for f in gj.get('features', []):
                feats.append(f)
        if i % 500 == 0:
            print(' ', i, '/', len(tiles), flush=True)
print('道路の線', len(feats), '本（タイル', got, '枚から）', flush=True)

WIDTH = {'3m未満': 1, '3m-5.5m未満': 2, '5.5m-13m未満': 3, '13m-19.5m未満': 4, '19.5m以上': 5}
CAT = {'国道': 1, '都道府県道': 2, '市区町村道等': 3, '高速自動車国道等': 4, 'その他': 5}

nodes = {}       # (lon1e5, lat1e5) -> id
node_xy = []     # [(lon, lat)]


def node(pt):
    k = (round(pt[0] * 1e5), round(pt[1] * 1e5))
    i = nodes.get(k)
    if i is None:
        i = len(node_xy); nodes[k] = i; node_xy.append((k[0] / 1e5, k[1] / 1e5))
    return i


edges = []       # dict
seen = set()
for f in feats:
    g = f.get('geometry') or {}
    lines = g.get('coordinates') or []
    if g.get('type') == 'LineString':
        lines = [lines]
    elif g.get('type') != 'MultiLineString':
        continue
    p = f.get('properties') or {}
    for pts in lines:
        if len(pts) < 2:
            continue
        a, b = node(pts[0]), node(pts[-1])
        if a == b:
            continue
        key = (min(a, b), max(a, b), round(pts[len(pts) // 2][0] * 1e5), round(pts[len(pts) // 2][1] * 1e5))
        if key in seen:   # タイルの境目で同じ線が二重に入ったもの
            continue
        seen.add(key)
        L = sum(meters(pts[i], pts[i + 1]) for i in range(len(pts) - 1))
        st = p.get('state') or p.get('type') or ''
        flags = 0
        if p.get('motorway') == 1: flags |= 4
        if p.get('tollSect') == '有料': flags |= 8
        if 'トンネル' in st: flags |= 16
        if '橋' in st: flags |= 32
        edges.append({'a': a, 'b': b, 'len': L, 'w': WIDTH.get(p.get('rnkWidth'), 0),
                      'c': CAT.get(p.get('rdCtg'), 0), 'f': flags, 'h': 0, 'wt': 0, 'ban': 0,
                      'pts': [(float(q[0]), float(q[1])) for q in pts]})
print('点', len(node_xy), '区間', len(edges), flush=True)

# 区間の線分を升目に入れて、近いものを速く探せるようにする
CELL = 0.0005   # 約45m
grid = {}
for ei, e in enumerate(edges):
    pts = e['pts']
    for si in range(len(pts) - 1):
        (ax, ay), (bx, by) = pts[si], pts[si + 1]
        for cx in range(int(min(ax, bx) / CELL), int(max(ax, bx) / CELL) + 1):
            for cy in range(int(min(ay, by) / CELL), int(max(ay, by) / CELL) + 1):
                grid.setdefault((cx, cy), []).append((ei, si))


def to_m(p, ref):
    k = 111320 * math.cos(math.radians(ref[1]))
    return ((p[0] - ref[0]) * k, (p[1] - ref[1]) * 110540)


def nearest(pt, bearing=None, maxd=10.0):
    """pt に最も近い区間の線分（向きが合うもの）。戻り値 (区間番号, 同じ向きなら+1 逆なら-1, 距離)"""
    cx, cy = int(pt[0] / CELL), int(pt[1] / CELL)
    best = None
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for ei, si in grid.get((cx + dx, cy + dy), ()):
                a, b = edges[ei]['pts'][si], edges[ei]['pts'][si + 1]
                A, B = to_m(a, pt), to_m(b, pt)
                vx, vy = B[0] - A[0], B[1] - A[1]
                l2 = vx * vx + vy * vy
                t = 0 if l2 == 0 else max(0, min(1, -(A[0] * vx + A[1] * vy) / l2))
                d = math.hypot(A[0] + t * vx, A[1] + t * vy)
                if d > maxd:
                    continue
                sign = 0
                if bearing is not None and l2 > 0:
                    eb = math.atan2(vy, vx)
                    diff = abs((eb - bearing + math.pi) % (2 * math.pi) - math.pi)
                    if diff < math.radians(35): sign = 1
                    elif diff > math.radians(145): sign = -1
                    else: continue
                if best is None or d < best[2]:
                    best = (ei, sign, d)
    return best


def walk(pts, fn, need=0.5, any_hit=False):
    """規制の線をおよそ5m置きにたどって、重なる区間に fn(区間, 向き) をする。触れた区間の数を返す。
    区間の長さの need 以上（または60m以上、または規制の線の7割以上）が規制の線と重なったときだけ当てる。
    交差点のそばの短い右左折レーンの一方通行が、隣の幹線道路の短い区間に乗ってしまうのを防ぐため
    （例：12/24 南アルプス市の県道で、東行きが通れない扱いになり、北へ1km回り道した）。
    any_hit=True のときは1点でも触れたら当てる（高さ制限：低い所が区間の一部でも通れないため）"""
    cover = {}
    total = 0.0
    for i in range(len(pts) - 1):
        a, b = pts[i], pts[i + 1]
        B = to_m(b, a)
        L = math.hypot(*B)
        if L < 0.5:
            continue
        brg = math.atan2(B[1], B[0])
        total += L
        n = max(1, int(L / 5))
        for k in range(n):
            t = (k + 0.5) / n
            p = (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
            r = nearest(p, brg)
            if r:
                cover[(r[0], r[1])] = cover.get((r[0], r[1]), 0.0) + L / n
    hit = 0
    for (ei, sign), m in cover.items():
        # 規制の線のほとんど（7割以上）が1つの区間の上にあるときも当てる（長い区間の一部だけの一方通行を落とさない）
        if any_hit or m >= 60 or m >= need * edges[ei]['len'] or m >= 0.7 * total:
            fn(ei, sign); hit += 1
        else:
            walk.skipped += 1
    return hit


walk.skipped = 0


# ───────── 2. JARTIC の交通規制情報 ─────────
stats = {'bbox': BBOX, 'tiles': len(tiles), 'tiles_with_data': got, 'nodes': len(node_xy), 'edges': len(edges)}
import re, datetime
st, body = get('https://www.jartic.or.jp/service/opendata/')
html = body.decode('utf-8', 'replace')
cands = ['https://www.jartic.or.jp' + m for m in re.findall(r'/d/opendata/\d{12}/typeD_' + PREF + r'\.zip', html)]
# ページから見つからないときは、毎月1日更新の決まった名前で今月・先月・先々月を試す
d = datetime.date.today().replace(day=1)
for _ in range(3):
    cands.append(f'https://www.jartic.or.jp/d/opendata/{d:%Y%m}010000/typeD_{PREF}.zip')
    d = (d - datetime.timedelta(days=1)).replace(day=1)
zbody = None
for jurl in cands:
    st, b = get(jurl, timeout=180)
    if st == 200 and b[:2] == b'PK':
        zbody = b; break
if zbody is None:
    print('JARTIC のページの先頭:', html[:300].replace('\n', ' '))
    raise SystemExit('JARTIC の県のファイルが取れない: ' + ' '.join(cands))
stats['jartic_url'] = jurl
zf = zipfile.ZipFile(io.BytesIO(zbody))
name = [n for n in zf.namelist() if n.lower().endswith('.csv')][0]
raw = zf.read(name)
try:
    text = raw.decode('utf-8')
except UnicodeDecodeError:
    text = raw.decode('cp932')
rows = list(csv.reader(io.StringIO(text)))
hdr, rows = rows[0], rows[1:]
COL = {'code': 11, 'shape': 12, 'coords': 23, 'dir': 39, 't0': 42, 't1': 43, 'dow': 44,
       'vA': 45, 'vB': 46, 'vC': 47, 'vD': 48}


def has_digit(v, power):
    """対象車両コードは「1」と「0」の桁で表す（1=10^0, 10=10^1 …）。その桁が1かどうか"""
    v = (v or '').strip()
    return len(v) > power and v[-1 - power] == '1'


def parse_pts(s):
    out = []
    for q in (s or '').split(';'):
        q = q.strip().split()
        if len(q) >= 2:
            out.append((float(q[0]), float(q[1])))
    return out


bans = [(0, 0, 0, 0)]   # (開始hhmm, 終了hhmm, 曜日コード, 種類 1=全車 2=大型)
ban_index = {}
ow_total = ow_hit = ban_total = ban_hit = 0
for r in rows:
    if len(r) < 49 or r[COL['shape']] != '2':
        continue
    code = r[COL['code']]
    pts = parse_pts(r[COL['coords']])
    if len(pts) < 2 or not (BBOX[0] <= pts[0][0] <= BBOX[2] and BBOX[1] <= pts[0][1] <= BBOX[3]):
        continue
    if code == '11':
        ow_total += 1
        # 指定・禁止方向の別コード：1=禁止（座標の順が通行を禁止する向き）、2=指定（座標の順が通れる向き）
        if r[COL['dir']].strip() == '1':
            pts = pts[::-1]

        def set_ow(ei, sign):
            if sign == 1: edges[ei]['f'] |= 1     # 区間の向き（a→b）にだけ通れる
            elif sign == -1: edges[ei]['f'] |= 2  # 逆向き（b→a）にだけ通れる
        if walk(pts, set_ow): ow_hit += 1
    elif code == '5':
        A, B, C = r[COL['vA']], r[COL['vB']], r[COL['vC']]
        kind = 0
        if has_digit(A, 0) or has_digit(A, 1):              # 車両・自動車＝全部の車
            kind = 1
        elif has_digit(B, 0) or has_digit(B, 2) or has_digit(C, 0) or has_digit(C, 4) or has_digit(C, 5):
            kind = 2                                       # 大型・大型等・貨物・大貨等・大貨
        if not kind:
            continue
        ban_total += 1
        def num(s):
            try: return int(s)
            except ValueError: return 0
        t0, t1 = num(r[COL['t0']]), num(r[COL['t1']])
        if t1 == 0: t1 = 2400
        dow = num(r[COL['dow']])
        key = (t0, t1, dow, kind)
        bi = ban_index.get(key)
        if bi is None:
            bi = len(bans); ban_index[key] = bi; bans.append(key)

        def set_ban(ei, sign, bi=bi):
            cur = edges[ei]['ban']
            # 全車の終日の禁止を優先して残す
            if cur == 0 or (bans[bi][3] == 1 and bans[cur][3] != 1):
                edges[ei]['ban'] = bi
        if walk(pts, lambda ei, s: set_ban(ei, s)): ban_hit += 1
stats['partial_overlap_skipped'] = walk.skipped
stats.update({'jartic_oneway_rules': ow_total, 'jartic_oneway_matched': ow_hit,
              'jartic_ban_rules': ban_total, 'jartic_ban_matched': ban_hit, 'ban_kinds': len(bans) - 1})

# ───────── 3. OpenStreetMap の高さ・重量 ─────────
q = (f'[out:json][timeout:120];(way["highway"]["maxheight"]({BBOX[1]},{BBOX[0]},{BBOX[3]},{BBOX[2]});'
     f'way["highway"]["maxweight"]({BBOX[1]},{BBOX[0]},{BBOX[3]},{BBOX[2]});'
     f'way["highway"~"^(motorway|trunk|primary)(_link)?$"]({BBOX[1]},{BBOX[0]},{BBOX[3]},{BBOX[2]}););out geom tags;')
osm = None
for host in ('https://overpass-api.de/api/interpreter', 'https://overpass.kumi.systems/api/interpreter'):
    try:
        st, body = get(host, data=urllib.parse.urlencode({'data': q}).encode(), tries=8, timeout=180)
        if st == 200 and body[:1] == b'{':
            osm = json.loads(body); break
    except Exception as ex:
        print('Overpass', host, ex, flush=True)
if osm is None:
    raise SystemExit('OpenStreetMap の高さ・重量が取れなかった')


def num_m(s):
    m = re.match(r'\s*([0-9]+(?:\.[0-9]+)?)', s or '')
    return float(m.group(1)) if m else None


h_total = h_hit = w_total = w_hit = m_total = m_hit = 0
for el in osm.get('elements', []):
    pts = [(g['lon'], g['lat']) for g in el.get('geometry', [])]
    if len(pts) < 2:
        continue
    tg = el.get('tags', {})
    if re.match(r'^(motorway|trunk|primary)(_link)?$', tg.get('highway', '')):
        # 幹線（バイパスなど）。国土地理院のデータでは旧道も「国道」のままのことがあるので、OpenStreetMap の道の格で見分ける
        m_total += 1
        ow = tg.get('oneway', '') in ('yes', '1', '-1', 'true') or tg.get('junction', '') == 'roundabout'
        rev = tg.get('oneway', '') == '-1'
        def set_main(ei, s, ow=ow, rev=rev):
            edges[ei]['f'] |= 64
            if ow and s:   # 一方通行の幹線が、区間のどちら向きに通れるか（+1＝区間の向き、-1＝逆向き）
                edges[ei].setdefault('osm_dirs', set()).add(-s if rev else s)
        if walk(pts, set_main): m_hit += 1
    h = num_m(tg.get('maxheight'))
    w = num_m(tg.get('maxweight'))
    if h:
        h_total += 1
        dm = max(1, min(255, int(h * 10)))
        def set_h(ei, s, dm=dm):
            if edges[ei]['h'] == 0 or dm < edges[ei]['h']: edges[ei]['h'] = dm
        if walk(pts, set_h, any_hit=True) or walk(pts[::-1], set_h, any_hit=True): h_hit += 1
    if w:
        w_total += 1
        t = max(1, min(255, int(w)))
        def set_w(ei, s, t=t):
            if edges[ei]['wt'] == 0 or t < edges[ei]['wt']: edges[ei]['wt'] = t
        if walk(pts, set_w, any_hit=True) or walk(pts[::-1], set_w, any_hit=True): w_hit += 1
stats.update({'osm_main_ways': m_total, 'osm_main_matched': m_hit,
              'osm_height_ways': h_total, 'osm_height_matched': h_hit,
              'osm_weight_ways': w_total, 'osm_weight_matched': w_hit})

# 幹線（OpenStreetMap で一方通行ではない trunk・primary）に乗った JARTIC の一方通行を外す。
# 12/25、上黒駒バイパス（国道137号、上下2車線）の91mの区間に、そばの道の一方通行が乗ってしまい、
# 南行きがバイパスに入れず旧道（御坂みち）を通った
# 12/25 にもう1か所：国道20号の甲府バイパス（石和橋の東）。OpenStreetMap では上り・下りの2本の一方通行、
# 国土地理院では1本の線なので、片方の一方通行だけが1本の線に乗って、東行きが通れなかった。
# → OpenStreetMap で一方通行でない幹線、または上り・下りの両方の一方通行が重なる幹線からは外す
ow_cleared = 0
for e in edges:
    if (e['f'] & 64) and (e['f'] & 3):
        dirs = e.get('osm_dirs', set())
        if not dirs or (1 in dirs and -1 in dirs):
            e['f'] &= ~3; ow_cleared += 1
stats['oneway_cleared_on_main'] = ow_cleared

# ───────── 4. 国土地理院の標高タイル（高低差・坂の勾配・カーブ） ─────────
import zlib
DEM_SRC = [('dem5a_png', 15), ('dem_png', 14)]   # 5m（レーザー測量）を先に、無い所は10m
os.makedirs(os.path.join(CACHE, 'dem'), exist_ok=True)


try:
    from PIL import Image as _PIL
except Exception:
    _PIL = None


def png_rgb(body):
    if _PIL is not None:
        im = _PIL.open(io.BytesIO(body)).convert('RGB')
        px = im.load(); out = []
        for y in range(im.size[1]):
            r = []
            for x in range(im.size[0]):
                R, G, B = px[x, y]; v = (R << 16) | (G << 8) | B
                r.append(None if v == 0x800000 else (v if v < 0x800000 else v - 0x1000000) * 0.01)
            out.append(r)
        return out
    return png_rgb_pure(body)


def png_rgb_pure(body):
    """国土地理院の標高タイル（256×256・RGB 8bit・インターレース無し）を [y][x] の (r,g,b) にする"""
    pos, w, h, idat = 8, 0, 0, b''
    while pos < len(body):
        ln = struct.unpack('>I', body[pos:pos + 4])[0]; typ = body[pos + 4:pos + 8]; dat = body[pos + 8:pos + 8 + ln]
        if typ == b'IHDR':
            w, h, depth, ctype = struct.unpack('>IIBB', dat[:10])
            if depth != 8 or ctype not in (2, 6): raise ValueError('標高タイルの形が違う')
            bpp = 3 if ctype == 2 else 4
        elif typ == b'IDAT':
            idat += dat
        pos += 12 + ln
    raw = zlib.decompress(idat)
    stride = w * bpp
    rows, prev, i = [], bytearray(stride), 0
    for _ in range(h):
        f = raw[i]; line = bytearray(raw[i + 1:i + 1 + stride]); i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b_ = prev[x]; c = prev[x - bpp] if x >= bpp else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + b_) & 255
            elif f == 3: line[x] = (line[x] + ((a + b_) >> 1)) & 255
            elif f == 4:
                pp = a + b_ - c; pa, pb, pc = abs(pp - a), abs(pp - b_), abs(pp - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else (b_ if pb <= pc else c))) & 255
        rows.append(line); prev = line
    out = []
    for line in rows:
        r = []
        for x in range(w):
            R, G, B = line[x * bpp], line[x * bpp + 1], line[x * bpp + 2]
            v = (R << 16) | (G << 8) | B
            r.append(None if v == 0x800000 else (v if v < 0x800000 else v - 0x1000000) * 0.01)
        out.append(r)
    return out


dem_tiles = {}


def dem_tile(src, z, x, y):
    k = (src, z, x, y)
    if k in dem_tiles: return dem_tiles[k]
    fp = os.path.join(CACHE, 'dem', f'{src}_{z}_{x}_{y}.png')
    if os.path.exists(fp):
        body = open(fp, 'rb').read()
    else:
        st, body = get(f'https://cyberjapandata.gsi.go.jp/xyz/{src}/{z}/{x}/{y}.png')
        body = body if st == 200 else b''
        open(fp, 'wb').write(body)
    try:
        dem_tiles[k] = png_rgb(body) if body else None
    except Exception as ex:
        print('標高タイルが読めない', k, ex, flush=True); dem_tiles[k] = None
    return dem_tiles[k]


def elev(lon, lat):
    """その地点の標高（m）。5m→10m の順に、まわり4画素から計算。取れなければ None"""
    for src, z in DEM_SRC:
        n = 2 ** z * 256
        fx = (lon + 180) / 360 * n
        fy = (1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n
        ix, iy = int(fx - 0.5), int(fy - 0.5)
        tx, ty = fx - 0.5 - ix, fy - 0.5 - iy
        vals = []
        for dy in (0, 1):
            for dx in (0, 1):
                px, py = ix + dx, iy + dy
                t = dem_tile(src, z, px // 256, py // 256)
                v = t[py % 256][px % 256] if t else None
                vals.append(v)
        if all(v is not None for v in vals):
            return (vals[0] * (1 - tx) * (1 - ty) + vals[1] * tx * (1 - ty) + vals[2] * (1 - tx) * ty + vals[3] * tx * ty)
    return None


# 先に要る標高タイルをまとめて取る（並べて取ると速い）
need = set()
for lon, lat in node_xy:
    for src, z in DEM_SRC:
        n = 2 ** z
        need.add((src, z, int((lon + 180) / 360 * n), int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n)))
print('標高タイル', len(need), '枚', flush=True)


def prefetch(k):
    src, z, x, y = k
    fp = os.path.join(CACHE, 'dem', f'{src}_{z}_{x}_{y}.png')
    if not os.path.exists(fp):
        st, body = get(f'https://cyberjapandata.gsi.go.jp/xyz/{src}/{z}/{x}/{y}.png')
        open(fp, 'wb').write(body if st == 200 else b'')


with ThreadPoolExecutor(6) as ex:
    list(ex.map(prefetch, sorted(need)))

BT = 16 | 32    # トンネル・橋：地面の標高は道の高さではないので、両端の点の標高だけを使う
node_z = [None] * len(node_xy)
ground = [False] * len(node_xy)
for e in edges:
    if not (e['f'] & BT):
        ground[e['a']] = ground[e['b']] = True
for i, (lon, lat) in enumerate(node_xy):
    if ground[i]:
        node_z[i] = elev(lon, lat)
# 橋・トンネルの途中の点：両側の地面の点から、距離で割り振る（つながった点の平均をくり返す）
adjz = {}
for e in edges:
    adjz.setdefault(e['a'], []).append((e['b'], e['len'])); adjz.setdefault(e['b'], []).append((e['a'], e['len']))
todo = [i for i in range(len(node_xy)) if node_z[i] is None]
for _ in range(300):
    ch = 0
    for i in todo:
        if ground[i] and node_z[i] is not None: continue
        s = wsum = 0.0
        for j, L in adjz.get(i, ()):
            if node_z[j] is not None:
                w = 1 / max(L, 1); s += node_z[j] * w; wsum += w
        if wsum:
            v = s / wsum
            if node_z[i] is None or abs(node_z[i] - v) > 0.05: node_z[i] = v; ch += 1
    if not ch: break
for i in range(len(node_xy)):
    if node_z[i] is None: node_z[i] = elev(*node_xy[i]) or 0.0
# 地面の点の標高をならす：60m 未満の短い区間でつながった隣の点との平均に半分寄せる（3回）。
# 交差点や橋のたもとで、標高タイルが道の脇の斜面や川岸を拾って、短い区間が急な坂に見えるのを防ぐ
nbr = {}
for e in edges:
    if not (e['f'] & BT) and e['len'] < 60:
        nbr.setdefault(e['a'], []).append((e['b'], e['len'])); nbr.setdefault(e['b'], []).append((e['a'], e['len']))
for _ in range(3):
    nz = node_z[:]
    for i, lst in nbr.items():
        if not ground[i]: continue
        s = wsum = 0.0
        for j, L in lst:
            w = 1 / max(L, 5); s += node_z[j] * w; wsum += w
        nz[i] = 0.5 * node_z[i] + 0.5 * s / wsum
    node_z = nz

e_grade, e_curve = [], []
for e in edges:
    pts, L = e['pts'], e['len']
    # 曲がり具合：100m あたりの向きの変わり方（度）。ヘアピンが続く峠道ほど大きい
    turn = 0.0
    for i in range(1, len(pts) - 1):
        A = to_m(pts[i - 1], pts[i]); B = to_m(pts[i + 1], pts[i])
        if math.hypot(*A) < 0.5 or math.hypot(*B) < 0.5: continue
        a1 = math.atan2(-A[1], -A[0]); a2 = math.atan2(B[1], B[0])
        turn += abs((a2 - a1 + math.pi) % (2 * math.pi) - math.pi)
    e_curve.append(min(255, int(round(math.degrees(turn) / max(L, 100) * 100))))
    za, zb = node_z[e['a']], node_z[e['b']]
    g = abs(zb - za) / max(L, 100)
    if not (e['f'] & BT) and L >= 120:
        # 区間の中の坂：およそ10m おきに標高を取り、100m の区間ごとの勾配のいちばん急なところ
        samp = [(0.0, za)]
        acc = 0.0
        for i in range(len(pts) - 1):
            d = meters(pts[i], pts[i + 1]); n = max(1, int(d / 10))
            for k in range(1, n + 1):
                t = k / n
                z = elev(pts[i][0] + (pts[i + 1][0] - pts[i][0]) * t, pts[i][1] + (pts[i + 1][1] - pts[i][1]) * t)
                if z is not None: samp.append((acc + d * t, z))
            acc += d
        # 30m の幅でならす（標高タイルの細かいでこぼこを拾わないため）
        sm = []
        for d0, _ in samp:
            vs = [z for d1, z in samp if abs(d1 - d0) <= 30]
            sm.append((d0, sum(vs) / len(vs)))
        j = 0
        for i in range(len(sm)):
            while j < len(sm) and sm[j][0] - sm[i][0] < 100: j += 1
            if j >= len(sm): break
            g = max(g, abs(sm[j][1] - sm[i][1]) / (sm[j][0] - sm[i][0]))
    e_grade.append(min(255, int(round(g * 100 * 2))))   # 0.5% 単位
stats['dem_tiles'] = len(need)
stats['grade_km'] = {k: round(sum(e['len'] for e, gg in zip(edges, e_grade) if lo <= gg / 2 < hi) / 1000, 1)
                     for k, lo, hi in (('6%未満', 0, 6), ('6〜8%', 6, 8), ('8〜10%', 8, 10), ('10〜12%', 10, 12), ('12%以上', 12, 999))}
stats['elev_range'] = [round(min(node_z)), round(max(node_z))]
stats['curve_km'] = {k: round(sum(e['len'] for e, cv in zip(edges, e_curve) if lo <= cv < hi and e['w'] >= 3) / 1000, 1)
                     for k, lo, hi in (('90度未満', 0, 90), ('90〜180度', 90, 180), ('180度以上', 180, 999))}   # 幅5.5m以上の道、100mあたり

# ───────── 書き出し ─────────
from collections import Counter
stats['width_km'] = {k: round(sum(e['len'] for e in edges if e['w'] == v) / 1000, 1)
                     for k, v in list(WIDTH.items()) + [('不明', 0)]}
stats['main_km'] = round(sum(e['len'] for e in edges if e['f'] & 64) / 1000, 1)
stats['oneway_edges'] = sum(1 for e in edges if e['f'] & 3)
stats['oneway_edges_wide'] = sum(1 for e in edges if e['f'] & 3 and e['w'] >= 4)
stats['oneway_both_dirs_conflict'] = sum(1 for e in edges if (e['f'] & 3) == 3)
stats['ban_edges'] = sum(1 for e in edges if e['ban'])
stats['height_edges'] = sum(1 for e in edges if e['h'])
stats['weight_edges'] = sum(1 for e in edges if e['wt'])

path = os.path.join(OUT, f'michi_{PREF}.bin')
with open(path, 'wb') as fo:
    fo.write(b'MICHI1\0\0')
    fo.write(struct.pack('<iiii', len(node_xy), len(edges), sum(len(e['pts']) for e in edges), len(bans)))
    for lon, lat in node_xy:
        fo.write(struct.pack('<ii', round(lat * 1e6), round(lon * 1e6)))
    for t0, t1, dow, kind in bans:
        fo.write(struct.pack('<HHBB', t0, t1, dow, kind))
    gpos = 0
    for e in edges:
        f = e['f']
        if (f & 3) == 3:
            f &= ~3   # 両向きの一方通行が重なったら、はっきりしないので一方通行にしない
        fo.write(struct.pack('<iiIBBBBBBHiH', e['a'], e['b'], int(round(e['len'] * 10)), e['w'], e['c'], f,
                             e['h'], e['wt'], 0, e['ban'], gpos, len(e['pts'])))
        gpos += len(e['pts'])
    for e in edges:
        for lon, lat in e['pts']:
            fo.write(struct.pack('<ii', round(lat * 1e6), round(lon * 1e6)))
    # 追加：標高・坂・カーブ（古いアプリはここを読まない）
    fo.write(b'EXT1')
    fo.write(struct.pack(f'<{len(node_z)}H', *[max(0, min(65535, int(round(z * 10)))) for z in node_z]))
    fo.write(bytes(e_grade)); fo.write(bytes(e_curve))
stats['bin_bytes'] = os.path.getsize(path)
with open(os.path.join(OUT, 'stats.json'), 'w', encoding='utf-8') as fo:
    json.dump(stats, fo, ensure_ascii=False, indent=1)
print(json.dumps(stats, ensure_ascii=False, indent=1))
