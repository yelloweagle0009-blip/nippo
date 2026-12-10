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
ROUTE_WORDS = ['137号', '１３７号', '139号', '１３９号', '707号', '７０７号', '305号', '３０５号', '富士パノラマライン', '横町バイパス', '御坂みち', '圭林', '河口湖大橋']
def route_name(s): return any(w in s for w in ROUTE_WORDS)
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
check('御坂峠 予報', '御坂峠ルート', lambda d: expect_forecast(J(d, 'fc.json'), '190020', '49251'))
check('御坂峠 アメダス河口湖', '御坂峠ルート', lambda d: expect_amedas(d, '49251', '49251'))
check('御坂峠 道路規制', '御坂峠ルート', lambda d: expect_road(J(d, 'rd.json')))
check('御坂峠 道路交通情報（JARTIC）', '御坂峠ルート', lambda d: expect_jartic(J(d, 'jt_offer.json'), J(d, 'jt_r19.json')))
check('御坂峠 警報・注意報', '御坂峠ルート', lambda d: expect_warn(J(d, 'wn.json'), '1943000', '富士河口湖町'))
for n, c, city, area, t_id, s_id in PLACES:
    check(f'{n} 警報・注意報', f'{n}（{c}）', lambda d, city=city, c=c: expect_warn(J(d, 'wn.json'), city, c))
    check(f'{n} 予報', f'{n}（{c}）', lambda d, area=area: expect_forecast(J(d, 'fc.json'), area, None))
    check(f'{n} アメダス', f'{n}（{c}）', lambda d, t_id=t_id, s_id=s_id: expect_amedas(d, t_id, s_id))
if '更新できません' in screen or 'まだ読めていません' in screen or '失敗' in screen: print('NG 読めなかったデータがある'); ok = False
print('すべて一致' if ok else '一致しないものがある')
sys.exit(0 if ok else 1)
