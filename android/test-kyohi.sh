#!/bin/bash
# 国際電話ブロックを、エミュレーター（パソコンの中の Android）で試す
#  海外の番号（+1 844…）から電話がかかってきたことにして、すぐ切れるか／国内の番号（090…）は切らずに鳴り続けるか
set -x
P=jp.nippo.kyohi
mkdir -p out
adb install -r kokusai-block.apk || exit 1
for x in READ_PHONE_STATE READ_CALL_LOG ANSWER_PHONE_CALLS READ_CONTACTS POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$x; done
adb shell am start -W -n $P/jp.nippo.unkou.KyohiActivity
sleep 4
adb exec-out screencap -p > out/kyohi1.png
state(){ adb shell dumpsys telephony.registry | grep -m1 -oE 'mCallState=[0-9]'; }
# 1) 海外の番号：鳴り始めてすぐ切れるはず（「鳴っていない」= 0）
#    たまにしか起きない失敗（2026-12-01 に1回、切れたのに記録が残らなかった）も見つけるため、番号を変えて5回かける
S1=mCallState=0
ROUNDS=${KYOHI_ROUNDS:-5}
set +x   # 回数が多いので、ここからは命令の書き出しを止める（記録が長すぎると GitHub で読めなくなる）
SUMMARY=""
SYS0=$(adb shell pidof system_server | tr -d '\r'); echo "Android の中心（system_server）の PID=$SYS0"
for k in $(seq 1 $ROUNDS); do
  N=+184455$(printf %05d $k)
  # 3通りの状態でかける：①画面を開いたまま ②ホームに戻した（アプリは裏） ③アプリが動いていない（裏で止められた。実際のスマホでよくある状態）
  case $((k % 3)) in
    1) MODE=画面を開いたまま; adb shell am start -W -n $P/jp.nippo.unkou.KyohiActivity >/dev/null ;;
    2) MODE=ホームに戻した; adb shell input keyevent KEYCODE_HOME ;;
    0) MODE=アプリが動いていない; adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell am kill $P; sleep 1 ;;
  esac
  sleep 2
  echo "== $k回目（$MODE） アプリのPID=$(adb shell pidof $P | tr -d '\r')"
  # Android の中心が作り直されていたら（PID が変わったら）、その理由（落ちた記録）を出す
  SYS=$(adb shell pidof system_server | tr -d '\r')
  if [ "$SYS" != "$SYS0" ]; then
    echo "!!!! Android の中心が作り直された（PID $SYS0 → $SYS）。その理由："
    adb logcat -d -b crash | tail -120
    adb logcat -d -b all -v threadtime | grep -E "FATAL EXCEPTION IN SYSTEM PROCESS|Watchdog|\*\*\* FATAL|backtrace|Abort message|signal [0-9]+ \(SIG" | head -40
    adb logcat -d -b all -v threadtime | grep -A 60 "FATAL EXCEPTION IN SYSTEM PROCESS" | head -80
    SYS0=$SYS; S1=SYSRESTART; SUMMARY="$SUMMARY
   !!!! $k回目の前に Android の中心が作り直された"
  fi
  adb shell log -t kyohi "試験: 海外の番号から着信 $k回目 $N"
  adb emu gsm call $N
  # 動きの遅いエミュレーターでは、鳴り始めの知らせがアプリに届くまで数秒かかることがあるので、最大20秒まで1秒ごとに見る
  # 鳴り始めたこと（=1）を確かめてから、鳴りやむ（=0）のを待つ。鳴り始めを一度も見なければ「着信が起きなかった」とする
  S=x; RANG=no; for i in $(seq 1 60); do sleep 0.33; S=$(state); [ "$S" = "mCallState=1" ] && RANG=yes; [ "$RANG" = yes ] && [ "$S" = "mCallState=0" ] && { echo "海外の番号 $k回目は 鳴り始めから $i 回目の確認で切れた"; break; }; done
  if [ "$RANG" = no ]; then
    echo "!!!! $k回目：着信が起きなかった（鳴っている状態を一度も見なかった）。電話の係の記録："
    adb logcat -d -b all -v threadtime | grep -i -E "Telecom|CallsManager|RILJ|gsm|InCall|PHONE_STATE|TelephonyRegistry|kyohi" | grep -v ColorBuffer | tail -40
    SUMMARY="$SUMMARY
   $k回目：着信が起きなかった"
  fi
  [ "$S" = "mCallState=0" ] || { echo "海外の番号 $k回目は切れなかった"; S1=$S; }
  adb emu gsm cancel $N
  sleep 6
  # この回の「切る指示」に、1秒後の確かめが続いたか。続かなければ、その前後の Android の記録を全部出す
  # この回の印（「着信 k回目」）より後の記録だけを見る（古い記録は Android が順に捨てるので、全体の数では比べない）
  L=$(adb logcat -d -s kyohi:I | tr -d '\r' | sed -n "/着信 ${k}回目 /,\$p")
  A=$(echo "$L" | grep -c "切る指示 1回目"); B=$(echo "$L" | grep -c "記録した")
  echo "   $k回目（$MODE）：切る指示 $A／記録 $B"
  SUMMARY="$SUMMARY
   $k回目（$MODE）：$S 切る指示 $A／記録 $B"
  if [ "$A" != "1" ] || [ "$B" != "1" ]; then
    echo "!!!! $k回目：切る指示か1秒後の確かめが動かなかった（切る指示 $A 回／記録 $B 回）"
    echo "$L" | tail -12
    echo "状態: $MODE"
    adb logcat -d -s kyohi:I | tail -25
    echo "---- アプリの状態 ----"; adb shell dumpsys activity processes | grep -A 12 "jp.nippo.kyohi" | head -40
    echo "---- 凍結の状態 ----"; adb shell dumpsys activity | grep -i -E "freez|frozen" | grep -i kyohi | head -10
    echo "---- その前後の Android の記録 ----"
    adb logcat -d -b all -v threadtime | grep -v -E "ColorBuffer|chatty|netsim|Netsim" | tail -120
    S1=FAILROUND; SUMMARY="$SUMMARY ←動かなかった"
  fi
done
# 2) 国内の番号：切らないので、12秒後も「鳴っている」= 1
adb shell log -t kyohi "試験: 国内の番号から着信"
adb emu gsm call 09012345678
sleep 12
S2=$(state)
adb emu gsm cancel 09012345678
sleep 3
adb shell am start -W -n $P/jp.nippo.unkou.KyohiActivity
sleep 3
adb exec-out screencap -p > out/kyohi2.png
WH=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${WH%x*}; H=${WH#*x}
# 3) 拒否の記録：アプリを閉じて開き直し、③に海外の番号が残っているか（国内の番号は残らない）
adb shell am force-stop $P
adb shell am start -W -n $P/jp.nippo.unkou.KyohiActivity
sleep 3
for i in 1 2 3 4; do adb shell input swipe $((W/2)) $((H*8/10)) $((W/2)) $((H*2/10)) 300; sleep 1; done
adb shell uiautomator dump /sdcard/ui2.xml
adb shell cat /sdcard/ui2.xml > out/kyohi-ui2.xml
grep -oE 'text="[^"]*国際電話[^"]*"' out/kyohi-ui2.xml | head -5
# 5回とも「切れた」で記録に残っていること（「切っている途中」「切れなかった」が無いこと）。国内の番号は残らないこと
LOG=yes
# 画面の記録は新しい順。長い文は画面の部品の書き出しで途中までになることがあるので、新しい10件を確かめる（各回の結果は上の記録で確かめ済み）
SYS=$(adb shell pidof system_server | tr -d '\r')
if [ "$SYS" != "$SYS0" ]; then echo "!!!! 最後の回のあとに Android の中心が作り直された"; adb logcat -d -b crash | tail -60; S1=SYSRESTART; SUMMARY="$SUMMARY
   !!!! 最後の回のあとに Android の中心が作り直された"; fi
echo "画面の記録に出ている番号: $(grep -oE '184455[0-9]{5}' out/kyohi-ui2.xml | sed 's/184455//' | tr '\n' ' ')"
F=$((ROUNDS>10 ? ROUNDS-9 : 1))
for k in $(seq $F $ROUNDS); do grep -q "184455$(printf %05d $k)" out/kyohi-ui2.xml || { echo "記録に無い: $k回目"; LOG=no; }; done
grep -q '09012345678' out/kyohi-ui2.xml && { echo "国内の番号が記録にある"; LOG=no; }
grep -q -E '切っている途中|切れなかった' out/kyohi-ui2.xml && { echo "切れた記録になっていないものがある"; LOG=no; }
adb shell content query --uri content://call_log/calls --projection number:type > out/kyohi-calllog.txt 2>&1
adb logcat -d -v time -s kyohi:I | tee out/kyohi-log.txt
# アプリが途中で止められていないか（止められたら、その理由を見るため）
echo "---- アプリの起動・停止の記録 ----"
adb logcat -d -b events | grep -E "am_(proc_start|proc_died|kill|anr|crash).*jp.nippo.kyohi" | tee out/kyohi-proc.txt
adb logcat -d | grep -E "jp\.nippo\.kyohi" | grep -i -E "kill|died|freez|anr|crash|timeout" | tail -30 | tee -a out/kyohi-proc.txt
echo "海外の番号: $S1 ／ 国内の番号: $S2 ／ 記録: $LOG" | tee out/kyohi.txt
if [ "$S1" = "mCallState=0" ] && [ "$S2" = "mCallState=1" ] && [ "$LOG" = "yes" ]; then echo "==== まとめ ===="; echo "$SUMMARY"; echo PASS-KYOHI | tee -a out/kyohi.txt; exit 0; fi
echo "==== まとめ ===="; echo "$SUMMARY"
echo FAIL | tee -a out/kyohi.txt
adb logcat -d | grep -i -E "kyohi|AndroidRuntime|Telecom" | tail -80 | tee -a out/kyohi.txt
echo "==== まとめ（もう一度） ===="; echo "$SUMMARY"; echo "海外の番号: $S1 ／ 国内の番号: $S2 ／ 記録: $LOG"
exit 9
