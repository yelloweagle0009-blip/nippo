#!/bin/bash
# トラック道しるべ（試作）を、エミュレーター（パソコンの中の Android）で試す
#  1) アプリの中の道のデータを読めるか
#  2) 甲府駅 → 河口湖駅 の道順を作れるか（距離・道幅別の距離・経由地の数・Google マップの URL）
#  3) 「通れない」を道順の上に書き込むと、道順が変わるか（その場所を避ける）
#  4) 見張り：道順の上では黙り、道順から外れた位置が2回続くと「ルートから外れました」と言うか
#  5) 地図の画面が出るか（画面の写真）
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
