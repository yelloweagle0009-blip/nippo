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
  curl -sS -A "$UA" -o $d/ov.json https://www.jma.go.jp/bosai/forecast/data/overview_forecast/190000.json
  curl -sS -A "$UA" -o $d/pb.json https://www.jma.go.jp/bosai/probability/data/probability/r8/190000.json
  curl -sS -A "$UA" -o $d/tw.json https://www.data.jma.go.jp/cpd/twoweek/data/Latest/data_47638.json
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
# アプリが8つとも読み終えて画面を書き直すまで待つ（最大120秒）
for i in $(seq 1 120); do
  sleep 1
  N=$(adb logcat -d -s tenki:I | grep -c -E ": (読んだ|読めなかった) ")
  [ "$N" -ge 8 ] && break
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
# 雨雲レーダー・積雪：アプリが読み終えるまで待つ（最大120秒）
for i in $(seq 1 120); do sleep 1; adb logcat -d -s tenki:I | grep -q -E "レーダー\|(読んだ|読めなかった)" && break; done
sleep 8   # 地図の画像を読み込んで描くまで
adb logcat -d -s tenki:I | tr -d '\r' > out/tenki-log-radar.txt
grep -E "レーダー\||地図の画像" out/tenki-log-radar.txt | grep -v "レーダー点" | tail -12
# 画面の写真：一覧（上から下まで）と、ルート・卸地の詳しい画面
shot tenki-list-1
up; shot tenki-list-2
up; shot tenki-list-3
up; shot tenki-list-4
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open route; sleep 4; shot tenki-route-1
up; shot tenki-route-2
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open 卸地; sleep 4; shot tenki-oroshi
# この先の天気（一覧のカードと、押した先の詳しい画面）
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open outlook; sleep 4; shot tenki-outlook-1
: > out/tenki-outlook.xml
# 画面が長いので、一番下のボタンまで送りながら10回読む（2026-12-13 の試験では4回では一番下まで届かなかった）
for i in 1 2 3 4 5 6 7 8 9 10; do adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml >> out/tenki-outlook.xml; [ $i = 3 ] && shot tenki-outlook-2; up; sleep 1; done
shot tenki-outlook-3
# 道路規制の地図（ルートの詳しい画面）：地図を画面の一番上に動かして撮り、部品の位置と、地図に出した規制のログを取る
adb logcat -c
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open route --ez test_road_top true; sleep 15
shot tenki-roadmap
adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > out/tenki-roadmap.xml
adb logcat -d -s tenki:I | tr -d '\r' > out/tenki-log-roadmap.txt
grep -E "道路地図\||道路線\|" out/tenki-log-roadmap.txt | tail -12
# ルートの詳しい画面に雪の分布図が出て、「まだ入っていません」の古い文が無いか
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open route; sleep 6
: > out/tenki-route-all.xml
for i in 1 2 3 4 5 6; do adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml >> out/tenki-route-all.xml; up; sleep 1; done
# 「Googleマップで見る」（1番）を押したのと同じことをして、開いた先をログで確かめる
adb logcat -c
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --ei test_gmap 1; sleep 8
adb logcat -d | tr -d '\r' > out/tenki-log-gmap.txt
grep -E "地図を開く" out/tenki-log-gmap.txt | head -3
# 雨雲レーダー（大きい画面・ルートを大きく・積雪）と設定の画面
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open radar; sleep 20; shot tenki-radar-1
up; shot tenki-radar-2
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open radar --es view route; sleep 20; shot tenki-radar-route
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open radar --es layer snow; sleep 20; shot tenki-radar-snow
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --es open settings; sleep 4; shot tenki-settings
# X を開くボタン（1番目＝御坂峠の今）：アプリが開こうとした先をログで確かめる
adb logcat -c
# 2〜4番目＝公式アカウント（山梨県防災・甲府河川国道事務所・JARTIC）も同じように確かめる
: > out/tenki-log-x.txt
for i in 0 2 3 4; do
  adb logcat -c
  adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --ei test_x $i; sleep 5
  adb logcat -d | tr -d '\r' >> out/tenki-log-x.txt
done
grep -E "X を開く|START u0.*x\.com" out/tenki-log-x.txt | head -5
# 朝の知らせ：通知の許可を与えて、今すぐ出す試験と、6:30 に入れたときの次の時刻
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --ez test_notify true --ei test_morning_min 390; sleep 15
adb logcat -d -s tenki:I | tr -d '\r' > out/tenki-log-notify.txt
grep -E "朝の知らせ|知らせの試験" out/tenki-log-notify.txt
adb shell dumpsys notification --noredact | tr -d '\r' > out/tenki-notification.txt
grep -E "pkg=jp.nippo.tenki|android.title|android.text" out/tenki-notification.txt | head -8
adb shell dumpsys alarm | tr -d '\r' > out/tenki-alarm.txt
grep -B2 -A6 "jp.nippo.tenki" out/tenki-alarm.txt | head -20
shot tenki-notify
# ホーム画面の小窓：アプリの中で小窓の中身を作って、文字をログに出す
adb logcat -c
adb shell am start -S -W -n $P/jp.nippo.unkou.TenkiActivity --ez test_widget true; sleep 6
adb logcat -d -s tenki:I | tr -d '\r' > out/tenki-log-widget.txt
grep "小窓|" out/tenki-log-widget.txt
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
# 雨雲レーダー・積雪の読み取りを、同じ気象庁の画像から試験の側で読んで照らす
python3 -c "import PIL" 2>/dev/null || pip3 install --quiet pillow 2>/dev/null || pip3 install --quiet --break-system-packages pillow
python3 android/test-tenki-radar.py out/tenki-log-radar.txt || R=1
# 道路規制の地図（番号・位置・線・色・Googleマップで開く先・写真の丸）
python3 android/test-tenki-roadmap.py out/tenki-log-roadmap.txt out/tenki-log-gmap.txt out/tenki-roadmap.png out/tenki-roadmap.xml $(adb shell wm density | tr -d '\r' | grep -oE '[0-9]+' | tail -1) out/raw/before out/raw/after $([ -d out/raw/app ] && echo out/raw/app) || R=1
# ルートの詳しい画面：雪の分布図がある／古い「まだ入っていません」が無い
grep -q "雪の分布図（積雪の深さ）" out/tenki-route-all.xml && echo "OK ルートの画面に雪の分布図がある" || { echo "NG ルートの画面に雪の分布図が無い"; R=1; }
grep -q "まだこのアプリに入っていません" out/tenki-route-all.xml && { echo "NG ルートの画面に「雪の分布図はまだ入っていません」が残っている"; R=1; } || echo "OK 古い「まだ入っていません」の文は無い"
grep -q "道路規制の地図" out/tenki-route-all.xml && echo "OK ルートの画面に道路規制の地図がある" || { echo "NG ルートの画面に道路規制の地図が無い"; R=1; }
# この先の天気の画面：4つの見出しと、気象庁のページ・PDF を開くボタンがあるか
for w in "早期注意情報（警報級の可能性）" "週間天気予報" "2週間気温予報 甲府" "天気概況" "2週間気温予報のページ（気象庁）を開く" "週間天気予報解説資料（気象庁・PDF）を開く"; do
  grep -q "$w" out/tenki-outlook.xml && echo "OK この先の天気の画面に「$w」がある" || { echo "NG この先の天気の画面に「$w」が無い"; R=1; }
done
# X を開くボタン：検索が「最新」の並び（f=live）で、検索語が入っているか
python3 - out/tenki-log-x.txt <<'PY' || R=1
import sys, urllib.parse
t = open(sys.argv[1], encoding='utf-8').read()
# 公式アカウントの名前は、2026-12-10 に X で実際に開いて、本人のアカウントだと確かめたもの
#   山梨県防災 @bosaiyamanashi（県の運用方針 https://www.pref.yamanashi.jp/bousai/2607snsunyouhousin.html と一致）
#   甲府河川国道事務所 @mlit_kofu、道路交通情報（JARTIC）@jartic
wants = ['https://x.com/search?q=' + urllib.parse.quote_plus('御坂峠 OR 御坂トンネル OR 国道137号') + '&f=live',
         'https://x.com/bosaiyamanashi', 'https://x.com/mlit_kofu', 'https://x.com/jartic']
bad = 0
for want in wants:
    ok = ('X を開く ' + want + '\n') in t
    print(('OK' if ok else 'NG') + ' X を開くボタン：' + want)
    bad += not ok
sys.exit(1 if bad else 0)
PY
# 朝の知らせ：通知が出たか・次の時刻が平日の 6:30 か
python3 - out/tenki-log-notify.txt out/tenki-notification.txt out/tenki-judge.txt <<'PY' || R=1
import sys, re, datetime
log = open(sys.argv[1], encoding='utf-8').read(); nt = open(sys.argv[2], encoding='utf-8').read(); jd = open(sys.argv[3], encoding='utf-8').read()
ok = True
m = re.search(r'朝の知らせ：出した\|(御坂峠ルート：[^|]+)\|', log)
if not m: print('NG 朝の知らせ：アプリが知らせを出していない'); ok = False
else:
    title = m.group(1)
    print(('OK' if title in nt else 'NG') + ' 朝の知らせ：通知の一覧に「' + title + '」がある')
    ok &= title in nt
n = re.findall(r'朝の知らせ：次 (\d+)月(\d+)日\((.)\) (\d+)時(\d+)分', log)
if not n: print('NG 朝の知らせ：次の時刻が入っていない'); ok = False
else:
    mo, d, wd, hh, mi = n[-1]
    good = (hh, mi) == ('6', '30') and wd not in '土日'
    print(('OK' if good else 'NG') + f' 朝の知らせ：次は {mo}月{d}日({wd}) {hh}時{mi}分（平日の 6:30 のはず）'); ok &= good
sys.exit(0 if ok else 1)
PY
# 小窓：判定（御坂峠ルート）と同じ一言が出ているか
python3 - out/tenki-log-widget.txt <<'PY' || R=1
import sys
t = open(sys.argv[1], encoding='utf-8').read().split('\n')
w = [l.split('小窓|', 1)[1] for l in t if '小窓|' in l]
j = [l.split('判定|御坂峠ルート|', 1)[1] for l in t if '判定|御坂峠ルート|' in l]
WORD = {'灰': '取れていない', '緑': '特になし', '黄': '雪や凍結に注意', '赤': '規制・警報あり'}
if not w or not j: print('NG 小窓：ログが無い'); sys.exit(1)
lv = j[-1].split('|')[0]; parts = w[-1].split('|')
ok = parts[0] == '御坂峠ルート' and parts[1] == '● ' + WORD[lv]
print(('OK' if ok else 'NG') + f' 小窓：{w[-1]}（判定は {lv}）')
sys.exit(0 if ok else 1)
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
for i in $(seq 1 30); do sleep 1; N=$(adb logcat -d -s tenki:W | grep -c -E ": 読めなかった "); [ "$N" -ge 5 ] && break; done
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
