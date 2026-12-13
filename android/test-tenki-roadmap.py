# お天気アプリ：道路規制の地図の試験
#   1) アプリが地図に出した規制（番号・目印の位置・区間の線の本数と両端・色）が、同じ生データ（山梨県 kisei_data.json・JARTIC R19.json）から
#      試験の側で別に計算したものと一致するか。区間の線は、山梨県の epl（Base64 の中にエンコード済みポリライン）を試験の側でもほどいて照らす
#   2)「Googleマップで見る」で開いた URL が、1番の目印の位置を開くものか
#   3) 画面の写真で、目印の丸がその位置に、その色で描かれているか
# 使い方：python3 test-tenki-roadmap.py <ルートの画面のログ> <地図を開いたログ> <写真> <ui.xml> <density> <生データのフォルダ...>
import base64, json, math, os, re, sys

LOG, GLOG, PNG, XML, DPI = sys.argv[1:6]
DIRS = sys.argv[6:]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from tenki_judge import route_name, route_ok, route_area

KUBUN = {'11': '災害', '12': '工事', '13': '雨量規制', '14': '冬期閉鎖', '15': 'イベント', '16': 'その他'}
SNOW = ['雪', '凍結', '積雪', 'チェーン', 'スタッドレス']


def fnum(s):
    try: return float(s)
    except Exception: return float('nan')


def epl(b64):
    if not b64: return []
    s = base64.b64decode(b64 + '=' * (-len(b64) % 4)).decode('ascii')
    i = lat = lng = 0; out = []
    while i < len(s):
        v = []
        for _ in range(2):
            r = sh = 0
            while True:
                b = ord(s[i]) - 63; i += 1; r |= (b & 0x1f) << sh; sh += 5
                if b < 0x20: break
            v.append(~(r >> 1) if r & 1 else r >> 1)
        lat += v[0]; lng += v[1]; out.append((lat / 1e5, lng / 1e5))
    return out


def expect(d, now_ms):
    rows = {}
    rd = json.load(open(os.path.join(d, 'rd.json'), encoding='utf-8'))
    for x in rd[1:]:
        rosen, genin, naiyou = x.get('rosen', ''), x.get('genin', ''), x.get('naiyou', '')
        snow = any(w in genin + naiyou for w in SNOW)
        lat, lng = fnum(x.get('lat')), fnum(x.get('lng'))
        if not ((route_name(rosen) and route_ok(rosen, lat, lng)) or (snow and route_area(lat, lng))): continue
        line = f"{rosen}：{naiyou}（{KUBUN.get(x.get('kubun', ''), '区分' + str(x.get('kubun', '')))}・{genin}）"
        if x.get('kaijo'): line += ' 解除予定 ' + x['kaijo']
        if x.get('ukairo'): line += ' 迂回路 ' + x['ukairo']
        path = epl(x.get('epl', ''))
        # 試験の側の確かめ：ほどいた線の両端が、データの start・end と同じ所か（ほどき方が正しいことの確かめ）
        if path and x.get('start') and x.get('end'):
            for a, b in ((path[0], x['start']), (path[-1], x['end'])):
                if abs(a[0] - b[0]) > 2e-5 or abs(a[1] - b[1]) > 2e-5: print(f'   注意：{rosen} の線の端 {a} がデータの {b} と合わない')
        icon = x.get('icon')
        if icon and len(icon) == 2: c = (float(icon[0]), float(icon[1]))
        elif path: c = path[len(path) // 2]
        else: c = (lat, lng)
        st, en = fnum(x.get('start_time')) * 1000, fnum(x.get('end_time')) * 1000
        st = 0 if not st > 0 else st; en = 0 if not en > 0 else en
        color = '8a8a8a' if (en > 0 and en <= now_ms) else 'e08600' if st > now_ms else 'd32f2f'
        k = '山梨県：' + line
        if k not in rows: rows[k] = {'c': c, 'paths': [], 'color': color}
        if path: rows[k]['paths'].append(path)
    try:
        offer = json.load(open(os.path.join(d, 'jt_offer.json'), encoding='utf-8'))
        js = json.load(open(os.path.join(d, 'jt_r19.json'), encoding='utf-8'))
    except Exception:
        js = {'features': []}
    for f in js['features']:
        p = f['properties']; rdx = p.get('rd', ''); road = p.get('r', '')
        if not rdx: continue
        if not (route_name(road) and any(route_ok(road, pt[1], pt[0]) for pt in (p.get('p') or []) if pt)): continue
        t = f"{road.replace('　', ' ')}：{rdx}（{p.get('c', '')}・{p.get('d', '')}）{p.get('i', '')}"
        path = [(pt[1], pt[0]) for ln in ((f.get('geometry') or {}).get('coordinates') or []) for pt in ln]
        if not path: path = [(pt[1], pt[0]) for pt in (p.get('p') or []) if pt]
        k = 'JARTIC：' + t
        if k not in rows: rows[k] = {'c': path[len(path) // 2] if path else (float('nan'), float('nan')), 'paths': [], 'color': 'd32f2f'}
        if path: rows[k]['paths'].append(path)
    # 目印は道（区間の線）の上に寄せる（アプリの Tenki.snap と同じ。県のデータの目印が湖の上にあることがあったため）
    for e in rows.values():
        if e['paths'] and not math.isnan(e['c'][0]): e['c'] = snap(e['paths'], *e['c'])
    return rows


def snap(paths, lat, lng):
    k = math.cos(math.radians(lat)); best = float('inf'); out = (lat, lng)
    for p in paths:
        for i in range(len(p)):
            a = p[i]; b = p[i + 1] if i + 1 < len(p) else a
            ax, ay, bx, by, px_, py_ = a[1] * k, a[0], b[1] * k, b[0], lng * k, lat
            dx, dy = bx - ax, by - ay; L = dx * dx + dy * dy
            t = 0 if L == 0 else max(0, min(1, ((px_ - ax) * dx + (py_ - ay) * dy) / L))
            qx, qy = ax + t * dx, ay + t * dy; d = (px_ - qx) ** 2 + (py_ - qy) ** 2
            if d < best: best, out = d, (qy, qx / k)
    return out


def meters_to_path(paths, lat, lng):   # 目印から区間の線までの距離（m）
    q = snap(paths, lat, lng)
    return math.hypot((q[0] - lat) * 111000, (q[1] - lng) * 111000 * math.cos(math.radians(lat)))


log = open(LOG, encoding='utf-8').read().split('\n')
now = [int(l.split('判定の時刻|')[1]) for l in log if '判定の時刻|' in l]
now = now[-1] if now else 0
# 最後に描いた地図の行（1番から始まる並び）
app, lines, cur, curl = [], [], [], []
for l in log:
    if '道路地図|' in l:
        f = l.split('道路地図|', 1)[1].split('|', 5)
        if f[0] == '1': cur, curl = [], []
        cur.append(f); app = cur
    if '道路線|' in l:
        curl.append(l.split('道路線|', 1)[1].split('|')); lines = curl
ok = True
def ng(m):
    global ok; ok = False; print('NG', m)

matched = None
for d in DIRS:
    exp = expect(d, now)
    a = {f[5]: f for f in app}
    if set(a) != set(exp):
        print(f'   {d}：規制の顔ぶれが違う  アプリ {len(a)}件／試験 {len(exp)}件'); continue
    good = True
    for k, e in exp.items():
        f = a[k]
        if abs(float(f[1]) - e['c'][0]) > 1e-6 or abs(float(f[2]) - e['c'][1]) > 1e-6: good = False; print(f'   {d}：{k[:30]} の目印 {f[1]},{f[2]} ≠ {e["c"]}')
        if int(f[3]) != len(e['paths']): good = False; print(f'   {d}：{k[:30]} の線の本数 {f[3]} ≠ {len(e["paths"])}')
        # アプリのログの色は ff（不透明）付きの8けた
        if f[4][-6:].lower() != e['color']: good = False; print(f'   {d}：{k[:30]} の色 {f[4]} ≠ {e["color"]}')
        no = f[0]
        al = [x for x in lines if x[0] == no]
        for x, pth in zip(al, e['paths']):
            a0 = tuple(map(float, x[2].split(','))); a1 = tuple(map(float, x[3].split(',')))
            if int(x[1]) != len(pth) or max(abs(a0[0] - pth[0][0]), abs(a0[1] - pth[0][1]), abs(a1[0] - pth[-1][0]), abs(a1[1] - pth[-1][1])) > 1e-6:
                good = False; print(f'   {d}：{no}番の線 {x[1]}点 {a0}〜{a1} ≠ {len(pth)}点 {pth[0]}〜{pth[-1]}')
    if good: matched = (d, exp); break
if matched is not None:
    for f in app:
        e = matched[1][f[5]]
        if e['paths']:
            m = meters_to_path(e['paths'], float(f[1]), float(f[2]))
            print(f'    {f[0]}番の目印から区間の線まで {m:.1f}m')
            if m > 3: ng(f'{f[0]}番の目印が道（区間の線）の上に無い（{m:.0f}m 離れている）')
if matched is None: ng('地図に出した規制が、生データから計算したものと合わない')
else:
    print(f'OK 道路規制の地図：{len(app)}件（{matched[0]} のデータで、番号・目印の位置・線の本数と両端・色が一致）')
    for f in app: print(f'    {f[0]}　{f[5]}　目印 {f[1]},{f[2]}　線 {f[3]}本　色 #{f[4]}')

# 2) Googleマップで開く先
if app:
    g = [l.split('地図を開く ', 1)[1].strip() for l in open(GLOG, encoding='utf-8') if '地図を開く ' in l]
    want = 'https://www.google.com/maps/search/?api=1&query=%.5f,%.5f' % (float(app[0][1]), float(app[0][2]))
    if g and g[-1] == want: print(f'OK Googleマップで見る（1番）：{want}')
    else: ng(f'Googleマップで見る（1番）が開いた先 {g[-1:]} ≠ {want}')
else:
    print('（いまは正式ルート上の規制が無いので、Googleマップのボタンと地図の目印の写真の試験はできない）')

# 3) 写真：目印の丸の色
if app and matched:
    from PIL import Image
    im = Image.open(PNG).convert('RGB'); W, H = im.size
    dens = float(DPI) / 160
    xml = open(XML, encoding='utf-8').read()
    views = [list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())) for n in re.findall(r'<node [^>]*class="android.view.View"[^>]*>', xml)]
    views = [b for b in views if b[3] - b[1] > 150 and b[2] - b[0] > W * 0.6]
    if not views: ng('写真の中に地図が見つからない')
    else:
        x1, y1, x2, y2 = views[0]
        def px(lng, z): return (lng + 180) / 360 * 256 * (1 << z)
        def py(lat, z): r = math.radians(lat); return (1 - math.log(math.tan(r) + 1 / math.cos(r)) / math.pi) / 2 * 256 * (1 << z)
        # 地図の範囲（アプリが規制のある所に寄せた範囲。ログの最後の「道路地図の範囲|z|北|南|西|東」）
        rng = [l.split('道路地図の範囲|', 1)[1].split('|') for l in log if '道路地図の範囲|' in l][-1]
        z = int(rng[0]); N, S, Wl, E = map(float, rng[1:5])
        print(f'    地図の範囲 z{z} 北{N:.4f} 南{S:.4f} 西{Wl:.4f} 東{E:.4f}')
        if not (S < min(float(f[1]) for f in app) and max(float(f[1]) for f in app) < N and Wl < min(float(f[2]) for f in app) and max(float(f[2]) for f in app) < E): ng('地図の範囲に目印が全部入っていない')
        k = (x2 - x1) / (px(E, z) - px(Wl, z))
        # 丸が重なる所は、アプリが後の番号の丸を横にずらして描く（本当の位置へは細い線）。描いた位置はログの「道路地図の丸|番号|X|Y|本当のX|本当のY」（地図の中の画素）
        drawn = {}
        for l in log:
            if '道路地図の丸|' in l:
                q = l.split('道路地図の丸|', 1)[1].split('|'); drawn[q[0]] = tuple(map(int, q[1:5]))
        def where(f):
            X0 = x1 + (px(float(f[2]), z) - px(Wl, z)) * k; Y0 = y1 + (py(float(f[1]), z) - py(N, z)) * k
            d = drawn.get(f[0])
            if not d: return X0, Y0, X0, Y0
            # アプリの本当の位置と、試験で計算した本当の位置が合っているか（2画素まで）
            if abs(x1 + d[2] - X0) > 2 or abs(y1 + d[3] - Y0) > 2: ng(f'{f[0]}番の本当の位置がアプリ（{x1 + d[2]},{y1 + d[3]}）と試験（{X0:.0f},{Y0:.0f}）で違う')
            return x1 + d[0], y1 + d[1], X0, Y0
        seen = 0
        for f in app:
            X, Y, X0, Y0 = where(f)
            if math.dist((X, Y), (X0, Y0)) / dens > 90: ng(f'{f[0]}番の丸が本当の位置から離れすぎ（{math.dist((X, Y), (X0, Y0)) / dens:.0f}dp）')
            if not (x1 + 14 * dens < X < x2 - 14 * dens and y1 + 14 * dens < Y < min(y2, H) - 14 * dens): print(f'    {f[0]}番は写真の範囲の外'); continue
            want = tuple(int(f[4][-6:][i:i + 2], 16) for i in (0, 2, 4))
            # 丸の中で、数字の白にかからない所（中心から左右に 7dp）
            got = [im.getpixel((int(X + s * 7 * dens), int(Y))) for s in (-1, 1)]
            close = [max(abs(a - b) for a, b in zip(g, want)) <= 40 for g in got]
            print(f'    {f[0]}番の丸（{int(X)},{int(Y)}）：{got} 期待 {want} → {"OK" if any(close) else "違う"}')
            if any(close): seen += 1
            else: ng(f'{f[0]}番の目印の丸が、その位置にその色で描かれていない')
        if seen: print(f'OK 写真の目印の丸 {seen} 個がデータの位置にある')
        # 目印どうしが重なっていないか（丸の直径 24dp より離れているか）
        P = [where(f)[:2] for f in app]
        moved = [f[0] for f in app if f[0] in drawn and drawn[f[0]][:2] != drawn[f[0]][2:]]
        if moved: print(f'    重なるのでずらして描いた丸：{"・".join(moved)}番（本当の位置へは線）')
        close = [(i + 1, j + 1, math.dist(P[i], P[j]) / dens) for i in range(len(P)) for j in range(i + 1, len(P)) if math.dist(P[i], P[j]) / dens < 24]
        if close: ng('目印の丸が重なっている：' + '、'.join(f'{a}番と{b}番（{d:.0f}dp）' for a, b, d in close))
        elif len(P) > 1: print(f'OK 目印の丸どうしは重なっていない（一番近い所で {min(math.dist(P[i], P[j]) for i in range(len(P)) for j in range(i + 1, len(P))) / dens:.0f}dp）')
sys.exit(0 if ok else 1)
