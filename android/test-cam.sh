#!/bin/bash
# 運行日報アプリ：「カメラで撮って行を作る」で撮った写真が、日報に届くか（2026-12-01 に見つけた不具合の試験）
#  4) nosave：カメラを開いた直後（画面の続きを覚える前）にアプリが落ちた → カメラから戻るとホーム画面。次にアプリを開いたら写真が届くか
#  1) ふつう（たまにしか起きない失敗も見つけるため、2) と 3) は何回か繰り返す）  2) カメラを開いているあいだに Android が日報の画面を閉じた  3) カメラを開いているあいだに Android が日報のアプリを止めた
# カメラはエミュレーターのカメラのアプリ（作り物の景色）で、シャッターと「OK」を押して撮る
mkdir -p out
APP=jp.nippo.unkou
adb install -r unkou-nippo.apk || exit 1
# nosave の試験で、アプリをいきなり止める（kill -9）ために、エミュレーターの管理者の権限を使う
adb root; sleep 3; adb wait-for-device; echo "管理者の権限: $(adb shell id -u | tr -d '\r')"
adb shell pm grant $APP android.permission.CAMERA
CAMS=$(adb shell cmd package query-activities --brief -a android.media.action.IMAGE_CAPTURE | tr -d '\r')
echo "写真を撮るアプリ: $CAMS"
CPKG=$(echo "$CAMS" | grep / | head -1 | sed 's#^ *##; s#/.*##')
[ -z "$CPKG" ] && { echo "FAIL: カメラのアプリが無い"; exit 20; }
for p in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE READ_MEDIA_IMAGES; do adb shell pm grant $CPKG android.permission.$p 2>/dev/null; done
top() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "topResumedActivity|mResumedActivity" ; }
# カメラのアプリの画面を見て、ボタンを押す（シャッター → OK。最初の案内や許可の確認が出たら進める）
shoot() {
  local shot=0 miss=0
  for i in $(seq 1 40); do
    T=$(top); echo "  前の画面: $T"
    if echo "$T" | grep -q "$APP/"; then [ $shot -eq 1 ] && return 0; fi
    # 撮ったあと、日報でもカメラでもない画面（ホームなど）が3回続いたら、日報の画面が消えたとみなす
    if [ $shot -eq 1 ] && ! echo "$T" | grep -q -E "$APP/|$CPKG/"; then miss=$((miss+1)); [ $miss -ge 3 ] && break; fi
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    adb shell cat /sdcard/u.xml > out/u.xml 2>/dev/null
    XY=$(python3 - "$shot" <<'PY'
import re,sys
x=open('out/u.xml',encoding='utf-8',errors='ignore').read()
nodes=re.findall(r'<node [^>]*>',x)
def get(n,a):
    m=re.search(a+r'="([^"]*)"',n); return m.group(1) if m else ''
def c(n):
    b=re.findall(r'\d+',get(n,'bounds')); return '%d %d'%((int(b[0])+int(b[2]))//2,(int(b[1])+int(b[3]))//2)
order=[('text','Close app'),('text','アプリを閉じる'),('rid','done_button'),('desc','Done'),('text','ALLOW'),('text','Allow'),('text','While using the app'),('text','Only this time'),('text','NEXT'),('text','Next'),('text','OK'),('text','No thanks'),('text','NO THANKS'),('text','Got it'),('rid','shutter_button'),('desc','Shutter')]
for kind,v in order:
    for n in nodes:
        if kind=='rid' and get(n,'resource-id').endswith(v) and get(n,'enabled')!='false': print(v,c(n)); sys.exit()
        if kind=='desc' and get(n,'content-desc')==v: print(v,c(n)); sys.exit()
        if kind=='text' and get(n,'text')==v: print(v,c(n)); sys.exit()
print('none')
PY
)
    echo "  押す: $XY"
    set -- $XY
    if [ "$1" != "none" ]; then
      adb shell input tap $2 $3
      [ "$1" = "done_button" ] || [ "$1" = "Done" ] && shot=1
      sleep 3
    else sleep 2; fi
  done
  adb exec-out screencap -p > out/cam-stuck.png
  return 1
}
startapp() {
  # 開けなかったら（前の画面がホームのまま等）、3回まで開き直す
  for t in 1 2 3; do
    adb shell am force-stop $APP; sleep 1
    adb shell am start -W -n $APP/.MainActivity >/dev/null
    sleep 15
    PID=$(adb shell pidof $APP | tr -d '\r')
    [ -n "$PID" ] && top | grep -q "$APP/" && break
    echo "  開けなかった（$t回目）: $(top)"
  done
  adb forward --remove-all; adb forward tcp:9224 localabstract:webview_devtools_remote_$PID
}
fwd() { PID=$(adb shell pidof $APP | tr -d '\r'); adb forward --remove-all; adb forward tcp:9224 localabstract:webview_devtools_remote_$PID; echo "  PID=$PID"; }
RC=0; SUM=""; K=0
for CASE in normal recreate kill nosave recreate kill nosave recreate; do
  K=$((K+1)); echo "==== $K $CASE ===="
  adb logcat -c
  startapp; P0=$PID
  echo "  PID=$PID  前の画面: $(top)"
  TASK=$(top | grep -oE ' t[0-9]+[ }]' | tr -dc 0-9)
  adb shell cmd window dismiss-keyguard 2>/dev/null
  node android/test-cam.js click > out/cam-$K-$CASE-click.txt 2>&1
  if [ $CASE = nosave ]; then
    # ボタンを押した直後（画面の続きを覚える前）に、アプリをいきなり止める
    #（2026-12-02 の試験で、Android がカメラを開いた1.6秒後に日報アプリを止め「app died, no saved state」になったのと同じ形。
    #  force-stop と違い、カメラが写真を書き込む許可は残る）
    adb shell "kill -9 \$(pidof $APP)"
  fi
  cat out/cam-$K-$CASE-click.txt
  grep -q '^CLICKED' out/cam-$K-$CASE-click.txt || { SUM="$SUM $CASE=押せない"; RC=21; continue; }
  [ $CASE = nosave ] || sleep 5
  if [ $CASE = recreate ]; then
    # カメラを開いているあいだに表示の設定（夜の表示）を変えて、裏にある日報の画面を Android に作り直させる
    sleep 3; echo "  前の画面: $(top)"
    adb shell cmd uimode night yes; sleep 3
  fi
  if [ $CASE = nosave ]; then
    # カメラが前に出たらすぐ、日報アプリを落とす（2026-12-02 の試験で、Android が「画面の続きを覚える前」に日報アプリを止めたのと同じ形）
    sleep 2
    echo "  落としたあと PID=$(adb shell pidof $APP | tr -d '\r')（前は $P0）"
  fi
  if [ $CASE = kill ]; then
    sleep 3; echo "  前の画面: $(top)"
    adb shell am kill $APP; sleep 2
    echo "  止めたあと PID=$(adb shell pidof $APP | tr -d '\r')（前は $P0）"
  fi
  adb exec-out screencap -p > out/cam-$K-$CASE-1.png
  if [ $CASE = nosave ]; then
    shoot; echo "  カメラのあとの画面: $(top)"
    # 戻る先が無いのでホームに戻っている。ハジメさんがアプリを開き直すのと同じように開く
    adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 12
  elif ! shoot; then
    # カメラから戻ったあと、日報の画面が見えなくなった：落ちたのか、閉じられたのかを Android の記録で確かめる
    adb logcat -d > out/cam-$K-$CASE-logcat.txt
    echo "---- 落ちた記録 ----"; grep -A 25 "FATAL EXCEPTION" out/cam-$K-$CASE-logcat.txt | head -60
    echo "---- 日報アプリとカメラの記録 ----"
    grep -E "nippo-cam|jp\.nippo\.unkou|camera2|am_crash|has died|Force (removing|finishing)|ANR" out/cam-$K-$CASE-logcat.txt | grep -v "ColorBuffer" | tail -60
    SUM="$SUM $CASE=カメラを操作できない"; RC=22; adb shell cmd uimode night no; continue
  fi
  sleep 3
  fwd
  [ $CASE = kill ] && [ "$PID" = "$P0" ] && echo "  注意：アプリが止まっていなかった"
  node android/test-cam.js check > out/cam-$K-$CASE-check.txt 2>&1; cat out/cam-$K-$CASE-check.txt
  adb exec-out screencap -p > out/cam-$K-$CASE-2.png
  adb logcat -d > out/cam-$K-$CASE-logcat.txt
  grep -E "nippo-cam|ActivityTaskManager.*$APP" out/cam-$K-$CASE-logcat.txt | tail -20
  adb shell cmd uimode night no
  # 2) と 3) は、日報の画面が本当に作り直されたか（アプリの記録「作り直した」）も確かめる。作り直されていなければ試験が成り立たない
  # nosave：画面の続きを覚える前に落ちたなら「前回の写真」で、覚えたあとに落ちたなら「作り直した」で写真を渡しているはず（どちらで渡したかも出す）
  NS=""; grep -q "Force removing ActivityRecord{[^}]*$APP/.MainActivity t$TASK[ }].*no saved state" out/cam-$K-$CASE-logcat.txt && NS="（画面の続きを覚える前に消された）"
  if [ $CASE = nosave ] && grep -q "nippo-cam.*前回の写真.*ページに渡す" out/cam-$K-$CASE-logcat.txt; then grep -q '^PASS' out/cam-$K-$CASE-check.txt && SUM="$SUM nosave=合格・前回の写真から$NS" || { SUM="$SUM nosave=不合格$NS"; RC=23; }
  elif [ $CASE = nosave ] && grep -q "nippo-cam.*作り直した" out/cam-$K-$CASE-logcat.txt; then grep -q '^PASS' out/cam-$K-$CASE-check.txt && SUM="$SUM nosave=合格・作り直しから$NS" || { SUM="$SUM nosave=不合格$NS"; RC=23; }
  elif [ $CASE = nosave ]; then SUM="$SUM nosave=写真を渡せなかった$NS"; RC=25
  elif [ $CASE != normal ] && [ $CASE != nosave ] && ! grep -q "nippo-cam.*作り直した" out/cam-$K-$CASE-logcat.txt; then SUM="$SUM $CASE=作り直しが起きず試験不成立"; RC=24
  elif grep -q '^PASS' out/cam-$K-$CASE-check.txt; then SUM="$SUM $CASE=合格"; else SUM="$SUM $CASE=不合格"; RC=23; fi
done
echo "結果:$SUM"
exit $RC
