#!/bin/bash
# 自分専用お天気アプリ（第1段階）を、エミュレーター（パソコンの中の Android）で試す
#  アプリが気象庁・山梨県の本物のデータを読んで出した文字と、同じ時刻にこの試験が別に読んだデータから Python で計算した値が一致するかを確かめる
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
ymd = t.strftime('%Y%m%d'); hh = '%02d' % (t.hour // 3 * 3)
for i in ['49086', '49142', '49251']:
    subprocess.run(['curl', '-sS', '-o', f'{d}/am_{i}.json', f'https://www.jma.go.jp/bosai/amedas/data/point/{i}/{ymd}_{hh}.json'])
PY
  ls -la $d
}
adb logcat -G 4M; adb logcat -c   # 画面の文字を全部ログに出すので、ログの置き場を広げる
grab before
adb shell am start -W -n $P/jp.nippo.unkou.TenkiActivity
# アプリが5つとも読み終えて画面を書き直すまで待つ（最大90秒）
for i in $(seq 1 90); do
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
cat out/tenki-log.txt | grep -v "画面|"
# 最後に書かれた画面の文字だけを取り出す
python3 - <<'PY'
lines = open('out/tenki-log.txt', encoding='utf-8').read().split('\n')
blocks, cur = [], []
for l in lines:
    if '画面|' in l: cur.append(l.split('画面|', 1)[1])
    elif '画面おわり' in l: blocks.append(cur); cur = []
open('out/tenki-screen.txt', 'w', encoding='utf-8').write('\n'.join(blocks[-1] if blocks else []))
PY
cat out/tenki-screen.txt
adb exec-out screencap -p > out/tenki-1.png
adb shell input swipe 540 1600 540 400 600; sleep 1; adb exec-out screencap -p > out/tenki-2.png
adb shell input swipe 540 1600 540 400 600; sleep 1; adb exec-out screencap -p > out/tenki-3.png
adb shell input swipe 540 1600 540 400 600; sleep 1; adb exec-out screencap -p > out/tenki-4.png
set +x
python3 android/test-tenki-check.py out/tenki-screen.txt out/raw/before out/raw/after $([ -d out/raw/app ] && echo out/raw/app)
R=$?
echo "結果：$([ $R = 0 ] && echo 合格 || echo 不合格)"
exit $R
