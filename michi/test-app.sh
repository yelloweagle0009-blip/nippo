#!/bin/bash
# トラック道しるべ（試作）を、エミュレーター（パソコンの中の Android）で試す
#  1) アプリの中の道のデータを読めるか
#  2) 甲府駅 → 河口湖駅 の道順を作れるか（距離・道幅別の距離・経由地の数・Google マップの URL）
#  3) 「通れない」を道順の上に書き込むと、道順が変わるか（その場所を避ける）
#  4) 見張り：道順の上では黙り、道順から外れた位置が2回続くと「ルートから外れました」と言うか
#  5) 道順の候補が2本以上出て、重ならないか（精進湖線を通る候補と通らない候補）
#  6) 「この道を通らない」を書くと、その道を通らなくなるか
#  7) 経由地を通るか　8) 「いつもの道」に保存して、もう一度使えるか
#  9) 名前で探せるか（国土地理院・OpenStreetMap）　10)〜13) Google マップの「共有」で目的地にできるか
#  14) 出発地を選べるか・高低差　15) 見つからないときに Google マップで探せるか
#  画面の写真も残す
set -x
P=jp.nippo.michi
mkdir -p out
adb install -r michi.apk || exit 1
adb shell pm grant $P android.permission.ACCESS_FINE_LOCATION
adb shell pm grant $P android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
adb emu geo fix 138.56850 35.66655   # 甲府駅（経度 緯度の順）
shot(){ adb exec-out screencap -p > out/$1.png; }
logwait(){  # $1 の文字が記録に出るまで待つ（最大 $2 秒）
  for i in $(seq 1 ${2:-60}); do adb logcat -d -s michi | grep -q "$1" && return 0; sleep 1; done; return 1; }
adb logcat -c
A="-n $P/jp.nippo.unkou.MichiActivity"

# 1)〜2) 道順
adb shell am start $A --es test_origin 35.66655,138.56850 --es test_dest 35.49830,138.76850
logwait "試験|道順|" 120
sleep 6; shot route1
adb logcat -d -s michi > out/log1.txt

# 3) 道順のおよそ3分の1の所に「通れない」を書き込んで、作り直す
adb shell am start $A --es test_mark route >/dev/null
sleep 2
adb logcat -c
adb shell am start $A --es test_origin 35.66655,138.56850 --es test_dest 35.49830,138.76850
logwait "試験|道順|" 120
sleep 5; shot route2
adb logcat -d -s michi > out/log2.txt

# 4) 見張り（道順の上 → 200m 離れた所を2回 → 道順の上）
adb logcat -c
adb shell am start $A --es test_origin 35.66655,138.56850 --es test_dest 35.49830,138.76850 --ez test_go true
logwait "試験|見張り|" 120
adb logcat -d -s michi > out/log3.txt
shot watch
cat out/log1.txt out/log2.txt out/log3.txt | grep -E "道のデータ|試験|見張り|道順" > out/result.txt
cat out/result.txt

# 5) 道順の候補（南アルプス市役所 → 富士河口湖町勝山の南部）。精進湖線（国道358号）の上の点にどれだけ近いかも出す
adb logcat -c
adb shell am start $A --ez test_clear_marks true --es test_origin 35.60840,138.46500 --es test_dest 35.47860,138.73030 --es test_near 35.53524,138.598192
logwait "試験|近く|" 180
sleep 6; shot cands
adb logcat -d -s michi > out/log5.txt

# 6) 「この道を通らない」を精進湖線の上に書いて作り直す
adb logcat -c
adb shell am start $A --es test_avoid 35.53524,138.598192 --es test_origin 35.60840,138.46500 --es test_dest 35.47860,138.73030 --es test_near 35.53524,138.598192
logwait "試験|近く|" 180
sleep 6; shot avoid
adb logcat -d -s michi > out/log6.txt

# 7) 経由地（御坂みちの入口）を通る道順。8) それを「いつもの道」に保存して、もう一度使う
adb logcat -c
adb shell am start $A --ez test_clear_marks true --es test_origin 35.60840,138.46500 --es test_dest 35.47860,138.73030 --es test_vias 35.61614,138.69351 --es test_near 35.61614,138.69351 --es test_saveroute 試験の道
logwait "保存|routes|" 180
sleep 4; shot via
adb logcat -d -s michi > out/log7.txt
adb logcat -c
adb shell am start $A --ez test_useroute true
logwait "道順|作った|" 180
sleep 6; shot useroute
adb logcat -d -s michi > out/log8.txt

# 9) 名前で探す（住所・地名＝国土地理院、会社・お店＝OpenStreetMap）
adb logcat -c
adb shell am start $A --es test_search 山梨県庁
logwait "検索|結果|" 60
sleep 3; shot search
adb shell am start $A --es test_search 富士急ハイランド
for k in $(seq 1 60); do [ "$(adb logcat -d -s michi | grep -c '検索|結果|')" -ge 2 ] && break; sleep 1; done
sleep 3; shot search2
adb logcat -d -s michi > out/log9.txt

# 10) Google マップの「共有」（短いリンク）と 11) 長いリンク で目的地にする
adb logcat -c
adb shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '甲府駅 https://maps.app.goo.gl/C6x8zhCNcnUqRd9D7' -n $P/jp.nippo.unkou.MichiActivity"
logwait "画面|目的地|" 60
sleep 3; shot share
adb logcat -d -s michi > out/log10.txt
adb logcat -c
adb shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://www.google.com/maps/place/%E7%94%B2%E5%BA%9C%E9%A7%85/@35.666674,138.5665961,665m/data=!3m1!1e3!4m6!3m5!1s0x601bf9cdf7dd9361:0x4a1243024b4cb07a!8m2!3d35.666674!4d138.5687848' -n $P/jp.nippo.unkou.MichiActivity"
logwait "画面|目的地|" 60
adb logcat -d -s michi > out/log11.txt
# 12) Google マップのアプリの［共有］と同じ形（会社・お店：URL に緯度経度が無く、場所の番号だけ）で目的地にする（12/25 勝山で取れなかった形）
adb logcat -c
adb shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '甲府駅 https://www.google.com/maps/place/%E7%94%B2%E5%BA%9C%E9%A7%85/data=!4m2!3m1!1s0x601bf9cdf7dd9361:0x4a1243024b4cb07a?entry=gps' -n $P/jp.nippo.unkou.MichiActivity"
logwait "画面|目的地|" 60
sleep 3; shot share3
adb logcat -d -s michi > out/log12.txt
# 13) 位置も場所の番号も無いリンク（名前だけ）→ 名前で探して候補を出す
adb logcat -c
adb shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://maps.google.com/?q=%E5%B1%B1%E6%A2%A8%E7%9C%8C%E5%BA%81' -n $P/jp.nippo.unkou.MichiActivity"
logwait "共有|名前で探した|" 60
sleep 3; shot share4
adb logcat -d -s michi > out/log13.txt
# 14) 出発地を地図で決めて（今いる場所の代わり）、南アルプス市役所 → 勝山の道順。高低差と断面図
adb logcat -c
adb shell "am start -n $P/jp.nippo.unkou.MichiActivity --es test_js \"setOrigin(35.6084,138.465,'試験の出発地');pick(35.4786,138.7303,'試験の目的地');makeRoute()\""
logwait "道順|作った|" 180
sleep 6; shot origin
adb logcat -d -s michi > out/log14.txt
# 15) 見つからない名前：Google マップで探すボタンが出る
adb logcat -c
adb shell am start $A --es test_search zzqxv存在しない会社
logwait "検索の表示|" 60
sleep 3; shot search0
adb logcat -d -s michi > out/log15.txt
cat out/log5.txt out/log6.txt out/log7.txt out/log8.txt out/log9.txt out/log10.txt out/log11.txt out/log12.txt out/log13.txt out/log14.txt out/log15.txt | grep -E "試験|候補|道順|検索|Google|共有|画面|保存|高低差|出発地" >> out/result.txt
tail -80 out/result.txt
