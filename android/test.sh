#!/bin/bash
# エミュレーター（パソコンの中の Android）で、アプリを入れて開き、写真の読み取りまで試す
set -x
adb install -r unkou-nippo.apk || exit 1
adb shell pm grant jp.nippo.unkou android.permission.CAMERA   # 待機アラームの試験のため、カメラの許可を先に出しておく
adb shell am start -W -n jp.nippo.unkou/.MainActivity
sleep 30
adb exec-out screencap -p > out/shot1.png
PID=$(adb shell pidof jp.nippo.unkou | tr -d '\r')
if [ -z "$PID" ]; then
  # アプリが落ちていたら、理由（例外）を書き出してから、もう一度開く
  echo "アプリが動いていない。落ちた理由："
  adb logcat -d -t 2000 | grep -A 30 -E "FATAL EXCEPTION|AndroidRuntime" | head -80
  adb shell am start -W -n jp.nippo.unkou/.MainActivity
  sleep 30
  PID=$(adb shell pidof jp.nippo.unkou | tr -d '\r')
  echo "開き直したあと PID=$PID"
  [ -z "$PID" ] && { adb logcat -d -t 2000 | grep -A 30 -E "FATAL EXCEPTION|AndroidRuntime" | tail -80; exit 9; }
fi
adb forward tcp:9222 localabstract:webview_devtools_remote_$PID
node android/test.js > out/test.txt 2>&1; RC=$?
cat out/test.txt
grep -q '^PASS' out/test.txt || RC=9
if [ $RC -eq 0 ]; then
  # 電波を切って（機内モード）、もう一度開いて使えるか
  adb shell cmd connectivity airplane-mode enable
  adb shell svc wifi disable
  adb shell svc data disable
  sleep 8
  node android/test.js offline > out/test-offline.txt 2>&1; RC=$?
  cat out/test-offline.txt
  grep -q '^PASS' out/test-offline.txt || RC=9
  adb shell cmd connectivity airplane-mode disable
  adb shell svc wifi enable
  adb shell svc data enable
fi
adb exec-out screencap -p > out/shot2.png
# ---- 待機アラームだけのアプリ（jp.nippo.taiki） ----
adb install -r taiki-alarm.apk || exit 1
adb logcat -G 16M   # 広告を読めたかのログ（taiki）が、ほかのログに押し流されて消えないように、ログの置き場を広げる
adb shell pm grant jp.nippo.taiki android.permission.CAMERA
# GitHub の版（試し用の広告 ID）は、ふだんは広告を出さない（ハジメさん自分用 2026-12-13）：ふつうに開いて「広告：出さない」のログが出るか
adb logcat -c
adb shell am start -W -n jp.nippo.taiki/jp.nippo.unkou.MainActivity
sleep 8
if adb logcat -d -s taiki:I | tr -d '\r' | grep -q "広告：出さない（GitHub の版）"; then echo "OK 待機アラーム（GitHub の版）は広告を出さない"
else echo "NG 待機アラーム（GitHub の版）なのに「広告：出さない」が出ない"; adb logcat -d -s taiki:I | tail -5; NOAD_NG=1; fi
adb shell am force-stop jp.nippo.taiki
adb logcat -c
adb shell am start -W -n jp.nippo.taiki/jp.nippo.unkou.MainActivity --ez test_ads true   # GitHub の版は広告を出さないので、試験では試し用の広告を出させる
sleep 25
TPID=$(adb shell pidof jp.nippo.taiki | tr -d '\r')
if [ -z "$TPID" ]; then
  echo "待機アラームのアプリが動いていない。落ちた理由："
  adb logcat -d -t 2000 | grep -A 30 -E "FATAL EXCEPTION|AndroidRuntime" | head -80
  RC=11
else
  adb forward tcp:9223 localabstract:webview_devtools_remote_$TPID
  node android/test-taiki.js > out/test-taiki.txt 2>&1; TRC=$?
  cat out/test-taiki.txt
  grep -q '^PASS' out/test-taiki.txt || TRC=9
  # 広告（AdMob の試し用バナー）が画面の下に出たか：アプリのログ「広告：読み込めた」を最大90秒待つ（読めなかったときは理由のコードが出る）
  # 同意の確認（UMP）の問い合わせが試験の場所の回線で失敗したときは、アプリを開き直してもう1回だけ試す
  AD=no
  for round in 1 2; do
    for i in $(seq 1 45); do
      L=$(adb logcat -d -s taiki:I | tr -d '\r' | grep "広告：")
      echo "$L" | grep -q "読み込めた" && { AD=yes; break; }
      echo "$L" | grep -q "読めなかった" && break
      adb logcat -d -s UserMessagingPlatform:W | grep -q "Error making request" && { AD=ump; break; }
      sleep 2
    done
    [ "$AD" = yes ] && break
    if [ $round = 1 ]; then adb logcat -c; adb shell am force-stop jp.nippo.taiki; adb shell am start -W -n jp.nippo.taiki/jp.nippo.unkou.MainActivity --ez test_ads true; sleep 8; TPID=$(adb shell pidof jp.nippo.taiki | tr -d '\r'); adb forward tcp:9223 localabstract:webview_devtools_remote_$TPID; AD=no; fi
  done
  adb exec-out screencap -p > out/shot-taiki-ad.png
  echo "待機アラームの広告：$AD"
  if [ "$AD" = ump ]; then
    echo "注意：同意の確認（UMP）の問い合わせがこの試験の場所の回線で2回とも失敗したので、広告が出るかは確かめられなかった（アプリの不具合ではない）"
  elif [ "$AD" != yes ]; then
    echo "待機アラームの広告が出ていない。アプリのログ："; adb logcat -d -s taiki:I | tail -20; adb logcat -d | grep -E "Ads:|AdMob|Consent|UserMessagingPlatform" | tail -40; TRC=12
  fi
  if [ $TRC -eq 0 ]; then
    adb shell cmd connectivity airplane-mode enable
    adb shell svc wifi disable
    adb shell svc data disable
    sleep 8
    node android/test-taiki.js offline > out/test-taiki-offline.txt 2>&1; TRC=$?
    cat out/test-taiki-offline.txt
    grep -q '^PASS' out/test-taiki-offline.txt || TRC=9
    adb shell cmd connectivity airplane-mode disable
    adb shell svc wifi enable
    adb shell svc data enable
  fi
  adb exec-out screencap -p > out/shot-taiki.png
  [ $RC -eq 0 ] && RC=$TRC
  # 電波が無い所で初めて開いたとき：日本語で知らせ、電波が戻ったら自動で開けるか
  if [ $RC -eq 0 ]; then
    adb shell pm clear jp.nippo.taiki
    adb shell cmd connectivity airplane-mode enable
    adb shell svc wifi disable
    adb shell svc data disable
    sleep 5
    adb shell am start -W -n jp.nippo.taiki/jp.nippo.unkou.MainActivity
    sleep 12
    adb exec-out screencap -p > out/shot-taiki-nonet.png
    TPID=$(adb shell pidof jp.nippo.taiki | tr -d '\r')
    adb forward tcp:9223 localabstract:webview_devtools_remote_$TPID
    node android/test-taiki.js nonet > out/test-taiki-nonet.txt 2>&1
    cat out/test-taiki-nonet.txt
    grep -q '^PASS' out/test-taiki-nonet.txt || RC=12
    adb shell cmd connectivity airplane-mode disable
    adb shell svc wifi enable
    adb shell svc data enable
    TPID=$(adb shell pidof jp.nippo.taiki | tr -d '\r')
    adb forward tcp:9223 localabstract:webview_devtools_remote_$TPID
    node android/test-taiki.js recover > out/test-taiki-recover.txt 2>&1; TRC=$?
    cat out/test-taiki-recover.txt
    grep -q '^PASS' out/test-taiki-recover.txt || TRC=9
    [ $RC -eq 0 ] && RC=$TRC
  fi
fi
# 待機アラームの画面が、上の帯（時計など）の下に隠れていないか：ページ（WebView）の上端が画面の上端より下にあること
adb shell am start -W -n jp.nippo.taiki/jp.nippo.unkou.MainActivity; sleep 4
adb shell uiautomator dump /sdcard/t.xml >/dev/null 2>&1
WTOP=$(adb shell cat /sdcard/t.xml | grep -o 'class="android.webkit.WebView"[^>]*bounds="\[[0-9]*,[0-9]*\]' | head -1 | sed 's/.*,\([0-9]*\)\]$/\1/')
echo "WEBVIEW_TOP=$WTOP  API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
adb exec-out screencap -p > out/shot-taiki-top.png
[ "${WTOP:-0}" -gt 0 ] || { echo "FAIL: 待機アラームの画面が上の帯に隠れている"; [ $RC -eq 0 ] && RC=15; }
# ---- LINE連絡キーボード（jp.nippo.renraku） ----
# Android 16 の試験（Google Play 版の待機アラーム用）では、LINE連絡キーボードは試さない（Google Play には出さないため）
if [ "$SKIP_RENRAKU" != "1" ]; then
adb install -r renraku-line.apk || exit 1
node android/test-renraku.js > out/test-renraku.txt 2>&1
cat out/test-renraku.txt
grep -q '^PASS' out/test-renraku.txt || RC=14
fi
adb logcat -d -t 400 > out/logcat.txt
[ "${NOAD_NG:-0}" = 1 ] && [ $RC -eq 0 ] && RC=16
exit $RC
