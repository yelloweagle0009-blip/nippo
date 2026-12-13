# お天気アプリの判定（赤・黄・緑・灰）の試験。エミュレーターを使わず、パソコンの Java でアプリと同じ Tenki.java を動かす
#  1) 本物のデータをそのまま入れて、アプリ（Java）の判定と、この試験が Python で別に計算した判定が同じか
#  2) 本物のデータの一部を書き換えた「雪が積もった」「大雪警報が出た」「国道137号が通行止め」などの場面で、
#     色が指示書の判定ルールどおりに変わるか（Java と Python の両方が、決めておいた色になるか）
#  3) データが1つも無いとき、全部「灰」になるか（「緑」にならないか）
#  使い方：python3 test-tenki-judge.py <Java のクラスパス> <本物のデータの置き場所> [今の時刻ミリ秒]
import json, sys, os, shutil, subprocess, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from tenki_judge import *

ok = True
def scenario(title, d, now, expect=None, must=None, must_not=None):
    """expect = {名前: 色}、must = {名前: その理由に含まれるはずの文字}"""
    global ok
    java = run_java(CP, d, now); py = {k: v.line(k) for k, v in judge_all(d, now).items()}
    bad = []
    for k, l in py.items():
        if java.get(k) != l: bad.append(f'  {k}\n    Java  ：{java.get(k)}\n    Python：{l}')
    RANK = {'緑': 0, '黄': 1, '赤': 2}
    for k, c in (expect or {}).items():
        got = py[k].split('|')[2]
        # 灰は「ちょうど灰」。黄・赤は「その色以上」（本物のデータで、もともと赤の理由がある日もあるため）
        good = got == c if c == '灰' else (got in RANK and RANK[got] >= RANK[c])
        if not good: bad.append(f'  {k} の色が {got}（{c} 以上のはず）：{py[k]}')
    for k, w in (must or {}).items():
        if w not in py[k]: bad.append(f'  {k} の理由に「{w}」が無い：{py[k]}')
    for k, w in (must_not or {}).items():
        if w in py[k]: bad.append(f'  {k} の理由に「{w}」があってはいけない：{py[k]}')
    print(('OK ' if not bad else 'NG ') + title)
    for k in py: print('   ', java.get(k))
    for b in bad: print(b)
    if bad: ok = False

CP, BASE = sys.argv[1], sys.argv[2]
NOW = int(sys.argv[3]) if len(sys.argv) > 3 else int(time.time() * 1000)
WORK = os.path.join(os.path.dirname(os.path.abspath(BASE)), 'judge-cases')
shutil.rmtree(WORK, ignore_errors=True)
def case(name, edit):
    d = os.path.join(WORK, name); shutil.copytree(BASE, d)
    edit(d); return d
def rw(d, f, fn):
    p = os.path.join(d, f); x = json.load(open(p, encoding='utf-8')); x = fn(x) or x
    json.dump(x, open(p, 'w', encoding='utf-8'), ensure_ascii=False)
def latest_key(x, key): return max(k for k in x if key in x[k])

# 1) 本物のデータのまま
scenario('本物のデータ（そのまま）', BASE, NOW)

# 2) 書き換えた場面
#  2-1 河口湖に積雪5cm → 卸地が黄、ルートも黄（理由に「卸地：積雪 5cm（河口湖）」）
def snow5(x): x[latest_key(x, 'snow')]['snow'] = [5, 0]
scenario('河口湖に積雪5cm', case('snow', lambda d: rw(d, 'am_49251.json', snow5)), NOW,
         {'卸地': '黄', '御坂峠ルート': '黄'}, {'卸地': '積雪 5cm（河口湖）', '御坂峠ルート': '卸地：積雪 5cm（河口湖）'})
#  2-2 笛吹市に大雪警報（code 06）→ 積地が赤、ルートも赤
def warn06(x):
    x[0].setdefault('warning', {}).setdefault('class20Items', []).insert(0, {'areaCode': '1921100', 'kinds': [{'code': '06', 'status': '発表'}]})
scenario('笛吹市に大雪警報', case('warn06', lambda d: rw(d, 'wn.json', warn06)), NOW,
         {'積地': '赤', '御坂峠ルート': '赤'}, {'積地': '警報：大雪警報（発表）', '御坂峠ルート': '積地：警報：大雪警報（発表）'})
#  2-3 富士河口湖町に大雪注意報（code 12）→ 卸地が黄
def warn12(x):
    x[0].setdefault('warning', {}).setdefault('class20Items', []).insert(0, {'areaCode': '1943000', 'kinds': [{'code': '12', 'status': '発表'}]})
scenario('富士河口湖町に大雪注意報', case('warn12', lambda d: rw(d, 'wn.json', warn12)), NOW,
         {'卸地': '黄', '御坂峠ルート': '黄'}, {'卸地': '注意報：大雪注意報（発表）'})
#  2-4 甲府で直近の毎正時に気温0.5℃・降水1mm → 甲府を見る会社・車庫・積地が黄（凍結の目安）
def ice(x):
    ks = sorted(k for k in x if k.endswith('0000') and 'temp' in x[k])
    x[ks[-1]]['temp'] = [0.5, 0]; x[ks[-1]]['precipitation1h'] = [1.0, 0]
scenario('甲府で気温0.5℃・降水1mm', case('ice', lambda d: rw(d, 'am_49142.json', ice)), NOW,
         {'会社': '黄', '車庫': '黄', '積地': '黄', '御坂峠ルート': '黄'}, {'積地': '凍結の目安：'})
#  2-5 国道137号が今通行止め → ルートが赤
def road_now(x):
    x.append({'rosen': '【137号】', 'naiyou': '全面通行止', 'genin': '事故', 'kubun': '16', 'lat': '35.5585623', 'lng': '138.7654915',
              'start_time': str(NOW // 1000 - 3600), 'end_time': '', 'kaijo': '未定', 'ukairo': ''})
scenario('国道137号が今通行止め', case('road', lambda d: rw(d, 'rd.json', road_now)), NOW,
         {'御坂峠ルート': '赤'}, {'御坂峠ルート': '規制：【137号】：全面通行止'})
#  2-5b 県道714号（2026-12-13 に正式ルートに加わった、小立の道）が今通行止め → 赤
def road_714(x):
    x.append({'rosen': '【714号】', 'naiyou': '全面通行止', 'genin': '工事', 'kubun': '16', 'lat': '35.497', 'lng': '138.757',
              'start_time': str(NOW // 1000 - 3600), 'end_time': '', 'kaijo': '未定', 'ukairo': ''})
scenario('県道714号が今通行止め', case('road714', lambda d: rw(d, 'rd.json', road_714)), NOW,
         {'御坂峠ルート': '赤'}, {'御坂峠ルート': '規制：【714号】：全面通行止'})
#  2-5c 「134号」は「34号」と数字の続きなので、正式ルートの道として拾わない
def road_134(x):
    x.append({'rosen': '【134号】', 'naiyou': '全面通行止（134号）', 'genin': '工事', 'kubun': '16', 'lat': '35.60', 'lng': '138.63',
              'start_time': str(NOW // 1000 - 3600), 'end_time': '', 'kaijo': '未定', 'ukairo': ''})
scenario('134号は34号として拾わない', case('road134', lambda d: rw(d, 'rd.json', road_134)), NOW,
         None, None, {'御坂峠ルート': '全面通行止（134号）'})
#  2-6 国道137号が凍結で通行止め → 赤（雪・凍結の規制）
def road_ice(x):
    x.append({'rosen': '【137号】', 'naiyou': 'チェーン規制', 'genin': '路面凍結', 'kubun': '16', 'lat': '35.5585623', 'lng': '138.7654915',
              'start_time': str(NOW // 1000 - 600), 'end_time': '', 'kaijo': '未定', 'ukairo': ''})
scenario('国道137号が凍結でチェーン規制', case('roadice', lambda d: rw(d, 'rd.json', road_ice)), NOW,
         {'御坂峠ルート': '赤'}, {'御坂峠ルート': '雪・凍結の規制：【137号】：チェーン規制'})
#  2-7 明日の朝からの予定の規制（24時間以内）→ 黄（予定）。3日後の予定と、もう終わった規制は色に入れない
def road_plan(x):
    x.append({'rosen': '【137号】', 'naiyou': '片側交互通行', 'genin': '工事', 'kubun': '12', 'lat': '35.55', 'lng': '138.76',
              'start_time': str(NOW // 1000 + 10 * 3600), 'end_time': str(NOW // 1000 + 20 * 3600), 'kaijo': '', 'ukairo': ''})
    x.append({'rosen': '【139号】', 'naiyou': '全面通行止', 'genin': '工事', 'kubun': '12', 'lat': '35.50', 'lng': '138.75',
              'start_time': str(NOW // 1000 + 72 * 3600), 'end_time': '', 'kaijo': '', 'ukairo': ''})
def plan_check(d):
    rw(d, 'rd.json', road_plan)
scenario('予定の規制（10時間後・3日後・終わったもの）', case('plan', plan_check), NOW,
         None, {'御坂峠ルート': '予定：'}, {'御坂峠ルート': '【139号】：全面通行止'})
scenario('終わった規制は色に入れない', case('ended', lambda d: rw(d, 'rd.json', lambda x: x.append({'rosen': '【707号】', 'naiyou': '全面通行止（終わった）', 'genin': '工事', 'kubun': '12',
         'lat': '35.50', 'lng': '138.76', 'start_time': str(NOW // 1000 - 72 * 3600), 'end_time': str(NOW // 1000 - 3600)}))), NOW,
         None, None, {'御坂峠ルート': '全面通行止（終わった）'})
#  2-8 東部・富士五湖の今日の予報に「雪」→ 卸地が黄
def fc_snow(x):
    t0 = x[0]['timeSeries'][0]
    today = dayk(NOW)
    for a in t0['areas']:
        if a['area']['code'] == '190020':
            for i, td in enumerate(t0['timeDefines']):
                if dayk(iso_ms(td)) == today: a['weathers'][i] = 'くもり　夜　雪'
scenario('東部・富士五湖の予報に雪', case('fcsnow', lambda d: rw(d, 'fc.json', fc_snow)), NOW,
         {'卸地': '黄'}, {'卸地': '予報に雪：'})
#  2-9 アメダスが2時間前で止まった → 雪・規制が無ければ灰（緑にしない）
scenario('アメダスが古い（2時間後の時刻で判定）', BASE, NOW + 2 * H + 60_000,
         None, {'実家': '取れていない：アメダス 韮崎（気温・雨）'})

# 3) データが1つも無い → 全部「灰」
empty = os.path.join(WORK, 'empty'); os.makedirs(empty)
scenario('データが1つも無い', empty, NOW, {k: '灰' for k in ['御坂峠ルート'] + [p[0] for p in PLACES]})

print('すべて合格' if ok else '不合格がある')
sys.exit(0 if ok else 1)
