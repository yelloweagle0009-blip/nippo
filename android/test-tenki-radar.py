# お天気アプリの雨雲レーダー・積雪の読み取りの確かめ
#  アプリがログに出した「どの時刻の画像の、どの地点で、どの区分だったか」を、試験の側で同じ気象庁の画像を読んで、画素の色から別に計算して照らす
#  使い方：python3 test-tenki-radar.py アプリのログ.txt
import sys, math, io, urllib.request
from PIL import Image

MARKS = {'積地': (35.61, 138.62), '御坂峠': (35.559, 138.765), '河口湖大橋': (35.512, 138.764), '卸地': (35.48, 138.73)}
RAIN_RGB = [0xF2F2FF, 0xA0D2FF, 0x218CFF, 0x0041FF, 0xFAF500, 0xFF9900, 0xFF2800, 0xB40068]
SNOW_RGB = [0xA0D2FF, 0x218CFF, 0x0041FF, 0xFAF500, 0xFF9900, 0xFF2800, 0xB40068]
Z = 10
UA = {'User-Agent': 'Mozilla/5.0 (Linux; Android 14) nippo-tenki-test'}

def px(lng, z): return (lng + 180) / 360 * 256 * (1 << z)
def py(lat, z):
    r = math.radians(lat); return (1 - math.log(math.tan(r) + 1 / math.cos(r)) / math.pi) / 2 * 256 * (1 << z)
cache = {}
def tile(url):
    if url in cache: return cache[url]
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r: im = Image.open(io.BytesIO(r.read())).convert('RGBA')
    except urllib.error.HTTPError as e:
        im = None if e.code != 404 else 'none'
    cache[url] = im; return im
def cat(rgba, pal):
    r, g, b, a = rgba
    if a == 0: return -1
    best, bd = -1, 1 << 60
    for i, c in enumerate(pal):
        d = (r - (c >> 16 & 255)) ** 2 + (g - (c >> 8 & 255)) ** 2 + (b - (c & 255)) ** 2
        if d < bd: bd, best = d, i
    return best
def reading(kind, mark, bv):
    base, valid = bv.split('/')
    lat, lng = MARKS[mark]
    gx, gy = px(lng, Z), py(lat, Z); tx, ty = int(gx // 256), int(gy // 256)
    if kind == '雨' and base.startswith('rasrf.'):   # 今後の雨（1時間雨量の予報）。アプリは rasrf.{member}.{basetime} と書く
        _, mem, b = base.split('.'); url = f'https://www.jma.go.jp/bosai/jmatile/data/rasrf/{b}/{mem}/{valid}/surf/rasrf/{Z}/{tx}/{ty}.png'
    elif kind == '雨': url = f'https://www.jma.go.jp/bosai/jmatile/data/nowc/{base}/none/{valid}/surf/hrpns/{Z}/{tx}/{ty}.png'
    else: url = f'https://www.jma.go.jp/bosai/jmatile/data/snow/{base}/none/{valid}/surf/snowd/{Z}/{tx}/{ty}.png'
    im = tile(url)
    if im is None: return -2
    if im == 'none': return -1
    return cat(im.getpixel((min(255, int(gx - tx * 256)), min(255, int(gy - ty * 256)))), RAIN_RGB if kind == '雨' else SNOW_RGB)

lines = open(sys.argv[1], encoding='utf-8').read().split('\n')
pts = [l.split('レーダー点|', 1)[1].split('|') for l in lines if 'レーダー点|' in l]
sums = [l.split('レーダー|', 1)[1].split('|') for l in lines if 'レーダー|雨|' in l or 'レーダー|雪|' in l]
ok = True
if not pts: print('NG アプリのログにレーダーの読み取りが無い'); sys.exit(1)
# 一番新しい読み取りの回だけを照らす（同じ地点・同じ時刻は最後の値）
last = {}
for kind, mark, bv, c in pts: last[(kind, mark, bv)] = int(c)
bad = 0; nonzero = 0
for (kind, mark, bv), c in last.items():
    t = reading(kind, mark, bv)
    if t != c: bad += 1; print(f'NG {kind} {mark} {bv}：アプリ {c}／試験 {t}')
    if c >= 0: nonzero += 1
print(f'{"OK" if bad == 0 else "NG"} レーダーの読み取り {len(last)}件（そのうち雨・雪がある所 {nonzero}件）がアプリと試験で一致' + ('' if bad == 0 else f'しない {bad}件'))
if bad: ok = False
# まとめ（今・一番強い）がその読み取りから正しく出ているか
lastsum = {}
for kind, mark, bv, c0, mx, mt in sums: lastsum[(kind, mark)] = (bv, int(c0), int(mx))
for (kind, mark), (bv, c0, mx) in lastsum.items():
    cs = [c for (k, m, b), c in last.items() if k == kind and m == mark]
    want_mx = max(cs) if cs else c0
    if bv and last.get((kind, mark, bv)) != c0: print(f'NG {kind} {mark} の「今」{c0} が読み取りと違う'); ok = False
    if mx != max(want_mx, c0): print(f'NG {kind} {mark} の「一番」{mx} が読み取りの最大 {want_mx} と違う'); ok = False
print('OK レーダーのまとめ（今・一番強い／深い）' if ok else 'NG レーダーのまとめ')
# 雨の予報が「今後の雨」で何時間先まであるか：気象庁の targetTimes を試験の側で読み、アプリが読んだ時刻の並びと照らす
import json, datetime
def utc(s): return datetime.datetime.strptime(s, '%Y%m%d%H%M%S')
ras = sorted({(b, v) for (k, m, b, v) in [(k, m, *bv.split('/')) for (k, m, bv) in last] if k == '雨' and b.startswith('rasrf.')}, key=lambda x: x[1])
now_bv = [bv for (k, m), (bv, c0, mx) in lastsum.items() if k == '雨' and bv]
if not ras: print('NG 今後の雨（1時間雨量の予報）の読み取りがアプリのログに無い'); ok = False
else:
    cur = utc(now_bv[0].split('/')[1]) if now_bv else None
    lead = (utc(ras[-1][1]) - cur).total_seconds() / 3600 if cur else 0
    good = lead >= 12
    print(f'{"OK" if good else "NG"} 雨の予報は今から {lead:.1f} 時間先まで（今後の雨 {len(ras)}枚。12時間以上のはず）'); ok &= good
    try:
        tt = json.loads(urllib.request.urlopen(urllib.request.Request('https://www.jma.go.jp/bosai/jmatile/data/rasrf/targetTimes.json', headers=UA), timeout=30).read())
        have = {(o['basetime'], o['member'], o['validtime']) for o in tt}
        miss = [x for x in ras if (x[0].split('.')[2], x[0].split('.')[1], x[1]) not in have]
        # 試験が読んだ時にはもう新しい発表に入れ替わっていることがあるので、無いものは「古くなった」とだけ書く
        print(f'（今後の雨：アプリが使った {len(ras)}枚のうち、今の気象庁の一覧にもあるもの {len(ras) - len(miss)}枚）')
        g = {}
        for o in tt:
            if o['basetime'] != o['validtime']: g.setdefault((o['basetime'], o['member']), []).append(o['validtime'])
        for (b, m), v in sorted(g.items()): print(f'    気象庁の一覧 {b} {m}：{len(v)}枚 {min(v)}〜{max(v)}')
    except Exception as e: print('（今後の雨の一覧が試験の側で読めなかった）', e)
sys.exit(0 if ok else 1)
