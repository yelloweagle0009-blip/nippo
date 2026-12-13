# お天気アプリの判定（赤・黄・緑・灰）を、アプリ（Tenki.java）とは別に Python で計算する。
#  test-tenki-judge.py（パソコンの Java との照らし合わせ）と test-tenki-check.py（エミュレーターのアプリとの照らし合わせ）で使う
import json, sys, os, shutil, subprocess, datetime, copy, math, time

JST = datetime.timezone(datetime.timedelta(hours=9))
YOUBI = '月火水木金土日'
KIND = {'10': 'レベル２大雨注意報', '12': '大雪注意報', '13': '風雪注意報', '14': '雷注意報', '15': '強風注意報', '16': '波浪注意報',
        '17': '融雪注意報', '19': 'レベル２高潮注意報', '20': '濃霧注意報', '21': '乾燥注意報', '22': 'なだれ注意報', '23': '低温注意報',
        '24': '霜注意報', '25': '着氷注意報', '26': '着雪注意報', '29': 'レベル２土砂災害注意報', '32': '暴風雪特別警報',
        '33': 'レベル５大雨特別警報', '35': '暴風特別警報', '36': '大雪特別警報', '37': '波浪特別警報', '38': 'レベル５高潮特別警報',
        '39': 'レベル５土砂災害特別警報', '43': 'レベル４大雨危険警報', '48': 'レベル４高潮危険警報', '49': 'レベル４土砂災害危険警報',
        '03': 'レベル３大雨警報', '09': 'レベル３土砂災害警報', '08': 'レベル３高潮警報', '05': '暴風警報', '02': '暴風雪警報',
        '06': '大雪警報', '07': '波浪警報'}
PLACES = [('実家', '韮崎市', '1920700', '190010', '49086', '49142'), ('自宅', '南アルプス市', '1920800', '190010', '49086', '49142'),
          ('会社', '甲斐市', '1921000', '190010', '49142', '49142'), ('車庫', '南アルプス市', '1920800', '190010', '49142', '49142'),
          ('積地', '笛吹市', '1921100', '190010', '49142', '49142'), ('卸地', '富士河口湖町', '1943000', '190020', '49251', '49251'),
          ('KFKマシンセンター', '笛吹市', '1921100', '190010', '49142', '49142'), ('国母パナソニック', '昭和町', '1938400', '190010', '49142', '49142')]
NAME = {'49086': '韮崎', '49142': '甲府', '49251': '河口湖'}
# 正式ルート（2026-12-13 の画面）：県道34号（圭林バイパス・笛吹ライン）→ 国道137号 → 河口湖大橋 → 県道707号 → 県道714号 → 白木里宮線 → 国道139号
ROUTE_WORDS = ['137号', '１３７号', '139号', '１３９号', '707号', '７０７号', '714号', '７１４号', '34号', '３４号', '305号', '３０５号',
               '富士パノラマライン', '横町バイパス', '御坂みち', '圭林', '笛吹ライン', '白木里宮', '河口湖大橋']
SNOW_WORDS = ['雪', '凍結', '積雪', 'チェーン', 'スタッドレス']
RED_CODES = {'06', '02', '36', '32'}
YELLOW_CODES = {'12', '13', '22', '23', '25', '26'}
H = 3600_000

def route_name(s):  # 番号は前に別の数字が付いていないものだけ（「34号」が「134号」に当たらないように）。アプリの routeName と同じ
    for w in ROUTE_WORDS:
        i = s.find(w)
        while i >= 0:
            if not (w[0].isdigit() and i > 0 and s[i - 1].isdigit()): return True
            i = s.find(w, i + 1)
    return False
def route_area(lat, lng): return 35.46 <= lat <= 35.66 and 138.60 <= lng <= 138.80
R139 = ['139号', '１３９号', '富士パノラマライン', '横町バイパス']
def route_ok(road, lat, lng):  # 国道139号は勝山より東（東経138.72以上）だけ。アプリの routeOk と同じ
    if not route_area(lat, lng): return False
    if any(w in road for w in R139): return lng >= 138.72
    return True
def fnum(s):
    try: return float(s)
    except Exception: return math.nan
def num_text(x):  # Java の numText／v() と同じ書き方
    return str(int(x)) if float(x) == int(x) else repr(float(x))
def v(row, key):
    a = row.get(key)
    if not a or a[0] is None: return '-'
    return num_text(a[0])
def jst(ms): return datetime.datetime.fromtimestamp(ms / 1000, JST)
def ms_of(dt): return int(dt.timestamp() * 1000)
def iso_ms(s): return ms_of(datetime.datetime.fromisoformat(s))
def amedas_ms(k): return ms_of(datetime.datetime.strptime(k, '%Y%m%d%H%M%S').replace(tzinfo=JST))
def dayk(ms): return jst(ms).strftime('%Y%m%d')

def load(d, f):
    p = os.path.join(d, f)
    return json.load(open(p, encoding='utf-8')) if os.path.exists(p) else None

def obs(d, i):
    cur = load(d, f'am_{i}.json')
    if cur is None: return None
    o = {'id': i, 'tempTime': 0, 'temp': '-', 'prec': '-', 'hasSnow': False, 'snowTime': 0, 'snow': '-', 'snow12h': '-', 'hourly': []}
    kt = [k for k in cur if 'temp' in cur[k]]
    if kt:
        k = max(kt); o['tempTime'] = amedas_ms(k); o['temp'] = v(cur[k], 'temp'); o['prec'] = v(cur[k], 'precipitation1h')
    ks = [k for k in cur if 'snow' in cur[k]]
    if ks:
        k = max(ks); o['hasSnow'] = True; o['snowTime'] = amedas_ms(k); o['snow'] = v(cur[k], 'snow'); o['snow12h'] = v(cur[k], 'snow12h')
    seen = set()
    for f in [cur, load(d, f'am_{i}_1.json'), load(d, f'am_{i}_2.json')]:
        if f is None: continue
        for k, row in f.items():
            if not k.endswith('0000'): continue
            t = amedas_ms(k)
            if t in seen: continue
            seen.add(t); o['hourly'].append((t, fnum(v(row, 'temp')), fnum(v(row, 'precipitation1h'))))
    return o

class J:
    def __init__(s): s.red, s.yellow, s.missing = [], [], []
    def r(s, x):
        if x not in s.red: s.red.append(x)
    def y(s, x):
        if x not in s.yellow: s.yellow.append(x)
    def m(s, x):
        if x not in s.missing: s.missing.append(x)
    def level(s): return '赤' if s.red else '黄' if s.yellow else '灰' if s.missing else '緑'
    def line(s, name): return f'判定|{name}|{s.level()}|' + '；'.join(s.red + s.yellow + ['取れていない：' + x for x in s.missing])

def judge_place(pl, d, now):
    name, cname, city, area, t_id, s_id = pl
    j = J()
    wn = load(d, 'wn.json'); fc = load(d, 'fc.json')
    if wn is None: j.m('警報・注意報')
    if wn is not None:
        found, items = False, []
        for e in wn:
            for it in (e.get('warning') or {}).get('class20Items') or []:
                if it.get('areaCode') != city: continue
                found = True
                for k in it.get('kinds') or []:
                    code, st = k.get('code', ''), k.get('status', '')
                    if not code or st in ('解除', '発表警報・注意報はなし'): continue
                    s = f"{KIND.get(code, '不明な警報・注意報（code ' + code + '）')}（{st}）"
                    if s not in [x[1] for x in items]: items.append((code, s))
        if not found: j.m(f'警報・注意報（{cname}）')
        for code, s in items:
            if code in RED_CODES: j.r('警報：' + s)
            elif code in YELLOW_CODES: j.y('注意報：' + s)
    if fc is None: j.m('天気予報')
    if fc is not None:
        t0 = fc[0]['timeSeries'][0]
        today, tomorrow = dayk(now), dayk(now + 24 * H)
        for a in t0['areas']:
            if a['area']['code'] != area: continue
            for td, w in zip(t0['timeDefines'], a['weathers']):
                tm = iso_ms(td); tx = w.replace('　', ' ').strip()
                if dayk(tm) in (today, tomorrow) and '雪' in tx:
                    dd = jst(tm); j.y(f'予報に雪：{dd.day}日({YOUBI[dd.weekday()]}) {tx}')
    t, sn = obs(d, t_id), obs(d, s_id)
    if t is None or t['tempTime'] == 0 or now - t['tempTime'] > H: j.m(f'アメダス {NAME[t_id]}（気温・雨）')
    if t is not None:
        hit = None
        for (tm, tt, pr) in t['hourly']:
            if tm <= t['tempTime'] - 6 * H or tm > t['tempTime']: continue
            if tt <= 1.0 and pr >= 0.5 and (hit is None or tm > hit[0]): hit = (tm, tt, pr)
        if hit: j.y(f'凍結の目安：{jst(hit[0]).hour}時 気温{num_text(hit[1])}℃・降水{num_text(hit[2])}mm（{NAME[t["id"]]}）')
    if sn is None or not sn['hasSnow'] or now - sn['snowTime'] > 2 * H: j.m(f'アメダス {NAME[s_id]}（雪）')
    if sn is not None and sn['hasSnow']:
        if fnum(sn['snow']) >= 1: j.y(f'積雪 {sn["snow"]}cm（{NAME[sn["id"]]}）')
        if fnum(sn['snow12h']) >= 1: j.y(f'12時間降雪 {sn["snow12h"]}cm（{NAME[sn["id"]]}）')
    return j

def judge_all(d, now):
    pj = {pl[0]: judge_place(pl, d, now) for pl in PLACES}
    ts, oro = pj['積地'], pj['卸地']
    j = J()
    for s in ts.red: j.r('積地：' + s)
    for s in oro.red: j.r('卸地：' + s)
    rd = load(d, 'rd.json')
    if rd is None: j.m('道路規制（山梨県）')
    if rd is not None:
        for x in rd[1:]:
            rosen, naiyou = x.get('rosen', ''), x.get('naiyou', '')
            snow = any(w in x.get('genin', '') + naiyou for w in SNOW_WORDS)
            lat, lng = fnum(x.get('lat')), fnum(x.get('lng')); area = route_area(lat, lng)
            if not ((route_name(rosen) and route_ok(rosen, lat, lng)) or (snow and area)): continue
            st, en = fnum(x.get('start_time')), fnum(x.get('end_time'))
            st = 0 if math.isnan(st) else int(st * 1000); en = 0 if math.isnan(en) else int(en * 1000)
            if en > 0 and en <= now: continue
            if st > now:
                if st - now <= 24 * H:
                    dd = jst(st); j.y(f'予定：{dd.day}日 {dd.hour}時{dd.minute:02d}分から {rosen}：{naiyou}')
                continue
            j.r(('雪・凍結の規制：' if snow else '規制：') + rosen + '：' + naiyou)
    off, r19 = load(d, 'jt_offer.json'), load(d, 'jt_r19.json')
    if off is None or r19 is None: j.m('道路交通情報（JARTIC）')
    else:
        for f in r19['features']:
            p = f['properties']; rdx = p.get('rd', ''); road = p.get('r', '')
            if not rdx: continue
            area = any(route_ok(road, pt[1], pt[0]) for pt in (p.get('p') or []) if pt)
            if route_name(road) and area: j.r(f"JARTIC：{road.replace('　', ' ')}：{rdx}（{p.get('c', '')}・{p.get('d', '')}）{p.get('i', '')}")
    for s in ts.yellow: j.y('積地：' + s)
    for s in oro.yellow: j.y('卸地：' + s)
    for s in ts.missing: j.m('積地の' + s)
    for s in oro.missing: j.m('卸地の' + s)
    out = {'御坂峠ルート': j}; out.update(pj)
    return out

def run_java(cp, d, now):
    r = subprocess.run(['java', '-cp', cp, 'jp.nippo.unkou.JudgeMain', d, str(now)], capture_output=True, text=True, encoding='utf-8')
    if r.returncode != 0: print(r.stderr); raise SystemExit('Java の判定が動かなかった')
    return {l.split('|')[1]: l for l in r.stdout.strip().split('\n') if l.startswith('判定|')}

