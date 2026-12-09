#!/bin/bash
# 自分専用お天気アプリを、エミュレーター（パソコンの中の Android）で試す
#  1) アプリが気象庁・山梨県・JARTIC の本物のデータを読んで出した文字と、同じ時刻にこの試験が別に読んだデータから Python で計算した値が一致するか
#  2) アプリの判定（赤・黄・緑・灰）が、Python で別に計算した判定と一致するか
#  3) 判定の色が、書き換えた場面（雪・警報・通行止めなど）で指示書どおりに変わるか（パソコンの Java で同じ Tenki.java を動かす）
#  4) データが読めないとき、全部「灰」になるか（アプリの中で読み先をわざと失敗させる）
set -x
P=jp.nippo.tenki
mkdir -p out/raw
adb install -r tenki.apk || exit 1
UA="Mozilla/5.0 (Linux; Android 14) nippo-tenki-test"
grab(){  # 試験の側で、アプリと同じデータを読む（$1 = 置き場所）
  d=out/raw/$1; mkdir -p $d
  curl -sS -A "$UA" -o $d/fc.json https://www.jma.go.jp/bosai/forecast/data/forecast/190000.json
  curl -sS -A "$UA" -o $d/wn.json https://www.jma.go.jp/bosai/warning/data/r8/190000.json
  curl -sS -A "$UA" -o $d/rd.json https://www.pref.yamanashi.jp/dourokisei/kisei_data.json
  curl -sS -A "$UA" -o $d/latest_time.txt https://www.jma.go.jp/bosai/amedas/data/latest_time.txt
  curl -sS -A "$UA" -o $d/jt_target.json "https://www.jartic.or.jp/d/traffic_info/r1/target.json?_=$(date +%s%3N)"
  T=$(python3 -c "import json;print(json.load(open('$d/jt_target.json'))['target'])")
  curl -sS -A "$UA" -o $d/jt_offer.json https://www.jartic.or.jp/d/traffic_info/r1/$T/d/offer.json
  curl -sS -A "$UA" -o $d/jt_r19.json https://www.jartic.or.jp/d/traffic_info/r1/$T/d/301/R19.json
  python3 - "$d" <<'PY'
import sys, datetime, subprocess
d = sys.argv[1]
t = datetime.datetime.fromisoformat(open(d + '/latest_time.txt').read().strip())
# 今の3時間区切りと、1つ前・2つ前（凍結の目安で直近6時間を見るため。アプリと同じ）
for back, suffix in [(0, ''), (1, '_1'), (2, '_2')]:
    u = t - datetime.timedelta(hours=3 * back)
    ymd = u.strftime('%Y%m%d'); hh = '%02d' % (u.hour // 3 * 3)
    for i in ['49086', '49142', '49251']:
        subprocess.run(['curl', '-sS', '-o', f'{d}/am_{i}{suffix}.json', f'https://www.jma.go.jp/bosai/amedas/data/point/{i}/{ymd}_{hh}.json'])
PY
  ls -la $d
}
shot(){ adb exec-out screencap -p > out/$1.png; }
# 画面を上へ送る（エミュレーターの画面の大きさに合わせる。2026-12-10 の試験では 320x640 だった）
WH=$(adb shell wm size | tr -d '\r' | grep -o "[0-9]*x[0-9]*" | tail -1); SW=${WH%x*}; SH=${WH#*x}
up(){ adb shell input swipe $((SW/2)) $((SH*4/5)) $((SW/2)) $((SH/5)) 600; sleep 1; }
adb logcat -G 16M; adb logcat -c   # 画面の文字を全部ログに出すので、ログの置き場を広げる
grab before
adb shell am start -W -n $P/jp.nippo.unkou.TenkiActivity
# アプリが5つとも読み終えて画面を書き直すまで待つ（最大120秒）
for i in $(seq 1 120); do
  sleep 1
  N=$(adb logcat -d -s tenki:I | grep -c -E "読んだ|読めなかった")
  [ "$N" -ge 5 ] && break
done
sleep 3
grab after
# JARTIC は置き場によって新旧の版が混ざって返ることがある（2026-12-09 の試験で、アプリが新しく試験が古い／その逆の両方が起きた）。
# アプリが読んだ版の番号をログから取り、その版のデータを試験の側でも読んで照らす（ほかのデータは after と同じものを使う）
JV=$(adb logcat -d -s tenki:I | tr -d '\r' | grep -o "JARTIC の版 [0-9]*" | tail -1 | grep -o "[0-9]*$")
if [ -n "$JV" ]; then
  mkdir -p out/raw/app && cp out/raw/after/* out/raw/app/
  curl -sS -A "$UA" -o out/raw/app/jt_offer.json https://www.jartic.or.jp/d/traffic_info/r1/$JV/d/offer.json
  curl -sS -A "$UA" -o out/raw/app/jt_r19.json https://www.jartic.or.jp/d/traffic_info/r1/$JV/d/301/R19.json
fi
adb logcat -d -s tenki:I | tr -d '\r' > out/tenki-log.txt
grep -v "画面|" out/tenki-log.txt
# 最後に書かれた画面の文字と判定だけを取り出す
python3 - out/tenki-log.txt out/tenki-screen.txt out/tenki-judge.txt <<'PY'
import sys
lines = open(sys.argv[1], encoding='utf-8').read().split('\n')
blocks, cur = [], []
for l in lines:
    for key in ('画面|', '判定の時刻|', '判定|'):
        if key in l: cur.append((key, l.split(key, 1)[1])); break
    else:
        if '画面おわり' in l: blocks.append(cur); cur = []
last = blocks[-1] if blocks else []
open(sys.argv[2], 'w', encoding='utf-8').write('\n'.join(v for k, v in last if k == '画面|'))
open(sys.argv[3], 'w', encoding='utf-8').write('\n'.join(('時刻|' + v) if k == '判定の時刻|' else ('判定|' + v) for k, v in last if k != '画面|'))
PY
cat out/tenki-screen.txt; cat out/tenki-judge.txt
# 画面の写真：一覧（上から下まで）と、ルート・卸地の詳しい画面
shot tenki-list-1
up; shot tenki-list-2
up; shot tenki-list-3
up; shot tenki-list-4
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open route; sleep 4; shot tenki-route-1
up; shot tenki-route-2
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open 卸地; sleep 4; shot tenki-oroshi
set +x
R=0
python3 android/test-tenki-check.py out/tenki-screen.txt out/raw/before out/raw/after $([ -d out/raw/app ] && echo out/raw/app) || R=1
# アプリの判定と、Python で別に計算した判定の照らし合わせ
python3 - out/tenki-judge.txt out/raw/before out/raw/after $([ -d out/raw/app ] && echo out/raw/app) <<'PY' || R=1
import sys
sys.path.insert(0, 'android')
from tenki_judge import judge_all
lines = open(sys.argv[1], encoding='utf-8').read().split('\n')
now = int([l for l in lines if l.startswith('時刻|')][0].split('|')[1])
app = {l.split('|')[1]: l for l in lines if l.startswith('判定|')}
print('アプリの判定（' + str(now) + '）'); [print('   ', l) for l in app.values()]
for d in sys.argv[2:]:
    py = {k: v.line(k) for k, v in judge_all(d, now).items()}
    if py == app: print(f'OK 判定（{d} のデータで Python と一致）'); sys.exit(0)
    print(f'   {d}：一致しない'); [print('     Python：', py[k]) for k in py if py[k] != app.get(k)]
print('NG 判定が Python と一致しない'); sys.exit(1)
PY
# 判定の色が場面ごとに変わるか（パソコンの Java で同じ Tenki.java を動かす）
mkdir -p out/jc
#  org.json は試験用に自分で書いた小さなもの（android/tenki-judge/org/json）を使う（Maven Central は試験の場所から回数制限で断られた）
javac -encoding UTF-8 -d out/jc android/tenki-judge/org/json/*.java android/app/src/tenki/java/jp/nippo/unkou/Tenki.java android/tenki-judge/JudgeMain.java || R=1
python3 android/test-tenki-judge.py out/jc out/raw/after || R=1
# データが読めないとき：アプリのデータを消し、5つとも読み先をわざと失敗させて開く → 全部「灰」になるか
set -x
adb shell pm clear $P
adb logcat -c
adb shell am start -W -n $P/jp.nippo.unkou.TenkiActivity --es test_fail fc,wn,am,rd,jt
for i in $(seq 1 30); do sleep 1; N=$(adb logcat -d -s tenki:W | grep -c "読めなかった"); [ "$N" -ge 5 ] && break; done
sleep 3
shot tenki-gray
adb logcat -d -s tenki:I | tr -d '\r' > out/tenki-log-gray.txt
set +x
python3 - out/tenki-log-gray.txt <<'PY' || R=1
import sys
lines = [l.split('判定|', 1)[1] for l in open(sys.argv[1], encoding='utf-8').read().split('\n') if '判定|' in l]
last = lines[-9:]   # 御坂峠ルート＋8か所
[print('   ', l) for l in last]
ok = len(last) == 9 and all(l.split('|')[1] == '灰' for l in last)
print('OK データが読めないとき全部「灰」' if ok else 'NG データが読めないのに「灰」でないものがある')
sys.exit(0 if ok else 1)
PY
echo "結果：$([ $R = 0 ] && echo 合格 || echo 不合格)"
exit $R
