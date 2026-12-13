# 自分専用お天気アプリ（第1段階）の確かめ：アプリの画面の文字と、試験の側で同じデータから計算した値が一致するか
#  使い方：python3 test-tenki-check.py 画面の文字.txt データの置き場所1 [置き場所2 …]
#  アメダスなどは10分ごとに新しくなるので、アプリが読む前と後に読んだデータのどちらかと一致すれば合格とする
import json, sys, datetime

JST = datetime.timezone(datetime.timedelta(hours=9))
YOUBI = '月火水木金土日'
# 警報・注意報の code と名前（気象庁の警報・注意報のページの中の表から。2026-12-08）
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
AREA = {'190010': '中・西部', '190020': '東部・富士五湖'}
# 大型トラックの正式な運行ルート（2026-12-09 ハジメさんの Google マップの画面）の道の名前と、ルートが通る範囲
#  （2026-12-13 の画面で 県道34号・714号・白木里宮線 が加わった。番号は前に別の数字が付いていないものだけ）
ROUTE_WORDS = ['137号', '１３７号', '139号', '１３９号', '707号', '７０７号', '714号', '７１４号', '34号', '３４号', '305号', '３０５号',
               '富士パノラマライン', '横町バイパス', '御坂みち', '圭林', '笛吹ライン', '白木里宮', '河口湖大橋']
import re
def route_name(s):
    for w in ROUTE_WORDS:
        for m in re.finditer(re.escape(w), s):
            if w[0].isdigit() and m.start() > 0 and s[m.start() - 1].isdigit(): continue
            return True
    return False
def route_area(lat, lng): return 35.46 <= lat <= 35.66 and 138.60 <= lng <= 138.80
R139 = ['139号', '１３９号', '富士パノラマライン', '横町バイパス']
def route_ok(road, lat, lng):  # 国道139号は勝山より東（東経138.72以上）だけ。アプリの routeOk と同じ
    if not route_area(lat, lng): return False
    if any(w in road for w in R139): return lng >= 138.72
    return True

def when(t):  # アプリの「8日 5時00分」の書き方
    t = t.astimezone(JST); return f'{t.day}日 {t.hour}時{t.minute:02d}分'
def num(x):
    if x is None: return '-'
    return str(int(x)) if float(x) == int(x) else repr(float(x))

screen = open(sys.argv[1], encoding='utf-8').read()
blocks = {}
cur = None
for line in screen.split('\n'):
    if line.startswith('■ '): cur = line[2:]; blocks[cur] = []
    elif cur: blocks[cur].append(line)
def block(prefix):
    for k, v in blocks.items():
        if k.startswith(prefix): return '\n'.join(v)
    return None

def expect_forecast(fc, area, temp_point):
    f = fc[0]; rep = datetime.datetime.fromisoformat(f['reportDatetime'])
    out = [f'予報 {AREA[area]}　{when(rep)} 発表']
    t0 = f['timeSeries'][0]
    for a in t0['areas']:
        if a['area']['code'] != area: continue
        for td, w in zip(t0['timeDefines'], a['weathers']):
            d = datetime.datetime.fromisoformat(td).astimezone(JST)
            out.append(f'　{d.day}日({YOUBI[d.weekday()]})　' + w.replace('　', ' ').strip())
    # 6時間ごとの降水確率（2つ目の timeSeries）
    t1 = f['timeSeries'][1]
    for a in t1['areas']:
        if a['area']['code'] != area or 'pops' not in a: continue
        ps = []
        for td, p in zip(t1['timeDefines'], a['pops']):
            d = datetime.datetime.fromisoformat(td).astimezone(JST); ps.append(f'{d.day}日 {d.hour}時〜 {p}%')
        out.append('　降水確率：' + '／'.join(ps))
    if temp_point:
        t2 = f['timeSeries'][2]; days = {}
        for a in t2['areas']:
            if a['area']['code'] != temp_point: continue
            for td, v in zip(t2['timeDefines'], a['temps']):
                d = datetime.datetime.fromisoformat(td).astimezone(JST)
                mm = days.setdefault(d.date(), ['-', '-', d.day])
                if d.hour == 9: mm[1] = v
                elif d.hour == 0 and d.date() != rep.astimezone(JST).date(): mm[0] = v
        out.append(f'　{NAME[temp_point]}の気温：' + '／'.join(f'{m[2]}日 朝の最低 {m[0]}℃・日中の最高 {m[1]}℃' for m in days.values()))
    return out

def expect_warn(wn, city, cname):
    rep = max(datetime.datetime.fromisoformat(e['reportDatetime']) for e in wn)
    items = []
    for e in wn:
        for it in e.get('warning', {}).get('class20Items', []):
            if it['areaCode'] != city: continue
            for k in it.get('kinds', []):
                if 'code' not in k or k['status'] in ('解除', '発表警報・注意報はなし'): continue
                s = f"{KIND.get(k['code'], '不明な警報・注意報（code ' + k['code'] + '）')}（{k['status']}）"
                if s not in items: items.append(s)
    out = [f'警報・注意報 {cname}　{when(rep)} 発表']
    out += [f'　・{s}' for s in items] if items else ['　なし']
    return out

def expect_amedas(d, t_id, s_id):
    def rows(i):
        return json.load(open(f'{d}/am_{i}.json', encoding='utf-8'))
    def tm(k): return datetime.datetime.strptime(k, '%Y%m%d%H%M%S').replace(tzinfo=JST)
    r = rows(t_id); k = max(x for x in r if 'temp' in r[x]); row = r[k]
    g = lambda row, key: num(row[key][0]) if key in row and row[key] and row[key][0] is not None else '-'
    out = [f'アメダス {NAME[t_id]}　{when(tm(k))} 観測', f'　気温 {g(row, "temp")}℃・1時間降水量 {g(row, "precipitation1h")}mm']
    r = rows(s_id); k = max(x for x in r if 'snow' in r[x]); row = r[k]
    out += [f'雪 {NAME[s_id]}　{when(tm(k))} 観測', f'　積雪 {g(row, "snow")}cm・1時間降雪量 {g(row, "snow1h")}cm・12時間降雪量 {g(row, "snow12h")}cm']
    return out

def expect_road(rd):
    upd = datetime.datetime.fromtimestamp(rd[0]['last_updated'], JST)
    out = [f'道路規制（山梨県）　{when(upd)} 更新']
    hits = []
    for x in rd[1:]:
        snow = any(w in x.get('genin', '') + x.get('naiyou', '') for w in ['雪', '凍結', '積雪', 'チェーン', 'スタッドレス'])
        try: lat, lng = float(x['lat']), float(x['lng'])
        except Exception: lat = lng = float('nan')
        area = route_area(lat, lng)
        if (route_name(x['rosen']) and route_ok(x['rosen'], lat, lng)) or (snow and area): hits.append(f"　・{x['rosen']}：{x['naiyou']}")
    if hits: out += hits
    else: out.append(f'　正式ルート上の規制と、ルート周辺の雪・凍結の規制：なし（県の規制 全{len(rd) - 1}件のうち）')
    return out

def expect_jartic(offer, js):
    D = offer['D']; t = datetime.datetime(D[0], D[1], D[2], D[3], D[4], tzinfo=JST)
    out = [f'道路交通情報（JARTIC・山梨県の一般道）　{when(t)} 現在']
    items, total = [], 0
    for f in js['features']:
        p = f['properties']; rd = p.get('rd', ''); road = p.get('r', '')
        if not rd: continue
        total += 1
        area = any(route_ok(road, pt[1], pt[0]) for pt in (p.get('p') or []) if pt)
        if not (route_name(road) and area): continue
        items.append(f"　・{road.replace('　', ' ')}：{rd}（{p.get('c', '')}・{p.get('d', '')}）{p.get('i', '')}")
    out += items if items else [f'　正式ルート上の規制：なし（山梨県の規制 全{total}件のうち）']
    return out

ok = True
def check(name, blk_prefix, make):
    global ok
    blk = block(blk_prefix)
    if blk is None: print(f'NG {name}：画面に「■ {blk_prefix}」が無い'); ok = False; return
    tried = []
    for d in sys.argv[2:]:
        try: exp = make(d)
        except Exception as e: tried.append(f'{d}：データが読めない {e}'); continue
        miss = [e for e in exp if e not in blk]
        if not miss: print(f'OK {name}（{d} のデータと一致）'); return
        tried.append(f'{d}：画面に無い行 {miss}')
    print(f'NG {name}'); [print('   ', t) for t in tried]; ok = False

J = lambda d, f: json.load(open(f'{d}/{f}', encoding='utf-8'))
# 正式ルートの向き（行き＝境川→勝山、帰りは逆。2026-12-13 のハジメさんの Google マップの画面）
check('御坂峠 正式ルート（行きの向き）', '御坂峠ルート', lambda d: ['正式ルート：行き 境川→県道34号（圭林バイパス・笛吹ライン）→国道137号（御坂みち）→河口湖大橋→県道707号→県道714号→白木里宮線→国道139号（横町バイパス）→勝山／帰りは同じ道を逆に'])
check('御坂峠 予報', '御坂峠ルート', lambda d: expect_forecast(J(d, 'fc.json'), '190020', '49251'))
check('御坂峠 アメダス河口湖', '御坂峠ルート', lambda d: expect_amedas(d, '49251', '49251'))
check('御坂峠 道路規制', '御坂峠ルート', lambda d: expect_road(J(d, 'rd.json')))
check('御坂峠 道路交通情報（JARTIC）', '御坂峠ルート', lambda d: expect_jartic(J(d, 'jt_offer.json'), J(d, 'jt_r19.json')))
check('御坂峠 警報・注意報', '御坂峠ルート', lambda d: expect_warn(J(d, 'wn.json'), '1943000', '富士河口湖町'))
for n, c, city, area, t_id, s_id in PLACES:
    check(f'{n} 警報・注意報', f'{n}（{c}）', lambda d, city=city, c=c: expect_warn(J(d, 'wn.json'), city, c))
    check(f'{n} 予報', f'{n}（{c}）', lambda d, area=area: expect_forecast(J(d, 'fc.json'), area, None))
    check(f'{n} アメダス', f'{n}（{c}）', lambda d, t_id=t_id, s_id=s_id: expect_amedas(d, t_id, s_id))

# ===== この先の天気（早期注意情報・週間天気予報・2週間気温予報・天気概況） =====
#  天気の番号と言葉の対応は、気象庁の天気予報のページ（HTML）の中の表 TELOPS を、試験の側で別に読んで使う
def telops():
    import urllib.request
    h = urllib.request.urlopen(urllib.request.Request('https://www.jma.go.jp/bosai/forecast/', headers={'User-Agent': 'Mozilla/5.0 (Linux; Android 14) nippo-tenki-test'}), timeout=30).read().decode('utf-8')
    i = h.index('TELOPS='); j = h.index('}', i)
    body = h[i + 7:j + 1]
    out = {}
    for m in re.finditer(r'(\d+):\[("[^"]*"),("[^"]*"),("[^"]*"),("[^"]*")', body): out[m.group(1)] = json.loads(m.group(5))
    return out
try: TELOPS = telops(); print(f'（天気の番号と言葉の表を気象庁のページから読んだ：{len(TELOPS)}件）')
except Exception as e: TELOPS = None; print('NG 気象庁のページから天気の表が読めない', e); ok = False
def d_(iso): return datetime.datetime.fromisoformat(iso).astimezone(JST)
def ymd(t): return f'{t.day}日({YOUBI[t.weekday()]})'
def expect_outlook(d):
    out = []
    pb = J(d, 'pb.json')
    out.append(f'早期注意情報（警報級の可能性） 山梨県　{when(d_(pb[0]["reportDatetime"]))} 発表')
    hits, until = [], None
    names = {'190010': '中・西部', '190020': '東部・富士五湖', '190000': '山梨県'}
    for part in pb:
        for ts in part['timeSeries']:
            tda = ts.get('timeDefineArray', [])
            for ar in ts['areas']:
                for pr in ar.get('properties', []):
                    for i, v in enumerate(pr.get('probabilities', [])):
                        if i >= len(tda): continue
                        st = d_(tda[i]['dateTime']); du = tda[i]['duration']
                        hrs = int(du[2:-1]) if du.startswith('PT') else int(du[1:-1]) * 24
                        en = st + datetime.timedelta(hours=hrs)
                        until = en if until is None or en > until else until
                        if not v: continue
                        sp = ymd(st) if hrs >= 24 else f'{ymd(st)} {st.hour}〜{en.hour if en.hour else 24}時'
                        hits.append(f'　・{names.get(ar["code"], ar["code"])} {sp} {pr["type"].replace("の警報級の可能性", "")}［{v}］')
    if hits: out += hits
    else:
        last = until - datetime.timedelta(milliseconds=1)
        out.append(f'　［高］［中］の日：なし（{last.day}日まで）')
    for ar in pb[0]['timeSeries'][0]['areas']:
        if 'text' in ar: out.append('　' + ar['text'].strip())
    fc = J(d, 'fc.json'); w = fc[1]
    a0 = w['timeSeries'][0]['areas'][0]; a1 = w['timeSeries'][1]['areas'][0]
    out.append(f'週間天気予報 {a0["area"]["name"]}　{when(d_(w["reportDatetime"]))} 発表')
    for i, td in enumerate(w['timeSeries'][0]['timeDefines']):
        t = d_(td); s = f'　{ymd(t)} {TELOPS[a0["weatherCodes"][i]]}'
        if a0['pops'][i]: s += f' 降水確率{a0["pops"][i]}%'
        if a0['reliabilities'][i]: s += f' 信頼度{a0["reliabilities"][i]}'
        k = [d_(x).date() for x in w['timeSeries'][1]['timeDefines']].index(t.date())
        mn, mx = a1['tempsMin'][k], a1['tempsMax'][k]
        if mn or mx: s += f' {a1["area"]["name"]} 最低{mn + "℃" if mn else "－"}・最高{mx + "℃" if mx else "－"}'
        out.append(s)
    tw = J(d, 'tw.json'); rd = tw['reportDate']
    out.append(f'2週間気温予報 甲府　{rd["dd"]}日 {rd["hh"]}時00分 更新（かっこの中は平年と比べて）')
    RANK = {-2: 'かなり低い', -1: '低い', 0: '平年並', 1: '高い', 2: 'かなり高い'}
    def v_(x): f = x['fcst']; return str(int(f)) if float(f) == int(f) else str(f)
    for key, avg in (('wk1', False), ('wk2', True)):
        days = {}
        for x in tw.get(key, []):
            if 'fcst' not in x or x['elem'] not in (2, 3): continue
            days.setdefault(datetime.date(x['yy'], x['mm'], x['dd']), {})[x['elem']] = x
        for day in sorted(days):
            if avg: s = f'　{(day - datetime.timedelta(days=2)).day}〜{(day + datetime.timedelta(days=2)).day}日の5日間平均'
            else: s = f'　{day.day}日({YOUBI[day.weekday()]})'
            if 2 in days[day]: s += f' 最高{v_(days[day][2])}℃（{RANK[days[day][2]["rank"]]}）'
            if 3 in days[day]: s += f' 最低{v_(days[day][3])}℃（{RANK[days[day][3]["rank"]]}）'
            out.append(s)
    ov = J(d, 'ov.json')
    out.append(f'天気概況 {ov["publishingOffice"]}　{when(d_(ov["reportDatetime"]))} 発表')
    for l in ov['text'].split('\n'):
        t = l.replace('\u3000', ' ').strip()
        if t: out.append('　' + t)
    return out
if TELOPS: check('この先の天気（早期注意・週間・2週間・天気概況）', 'この先の天気', expect_outlook)

if '更新できません' in screen or 'まだ読めていません' in screen or '失敗' in screen: print('NG 読めなかったデータがある'); ok = False
print('すべて一致' if ok else '一致しないものがある')
sys.exit(0 if ok else 1)
