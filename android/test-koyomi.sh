#!/bin/bash
# こよみ（カレンダー＋アラーム）を、エミュレーター（パソコンの中の Android）で試す
#  1) カレンダーが出るか（今月・祝日の多い月）  2) 予定を足すと Google カレンダーと同じ所に入るか
#  3) アラームを作ると Android の目覚ましに登録されるか  4)「自分の休み」にした日は「お休み」と出るか
#  5) 試しに鳴らす → 鳴っている画面が出て、止めると消えるか  6) ウィジェットを置けるか
#  結果の画像は out/ に置く。どれか1つでもだめなら最後に失敗で終わる
P=jp.nippo.koyomi
mkdir -p out
NG=""
ng(){ echo "!!!! だめ：$1"; NG="$NG
 ・$1"; }
shot(){ sleep 1.5; adb exec-out screencap -p > out/koyomi-$1.png; }
# 画面の文字を取る。動いているもの（広告など）があると取れないことがあるので、取れるまで3回やり直す
dump(){ local r; for i in 1 2 3; do adb shell rm -f /sdcard/ui.xml; r=$(adb shell uiautomator dump /sdcard/ui.xml 2>&1); echo "$r" | grep -q "dumped to" && break; echo "（画面の文字が取れない：$r）"; sleep 1; done; adb shell cat /sdcard/ui.xml > out/ui.xml; }
# 画面の文字（正規表現）を探して、その真ん中を押す。見つからなければ下へ動かしてもう一度（最大6回）
tap(){
  for k in 1 2 3 4 5 6 7; do
    dump
    XY=$(python3 - "$1" "$SH" <<'EOF'
import re,sys
pat=re.compile(sys.argv[1]); SH=int(sys.argv[2])
x=open('out/ui.xml',encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',x):
    n=m.group(0)
    t=re.search(r' text="([^"]*)"',n); d=re.search(r'content-desc="([^"]*)"',n)
    hi=re.search(r' hint="([^"]*)"',n)
    s=(t.group(1) if t else '')+'|'+(d.group(1) if d else '')
    if hi and hi.group(1) and not (t and t.group(1)): s=hi.group(1)+'|'+(d.group(1) if d else '')   # 空の入力欄は、薄い字の説明（hint）で探す
    if pat.search(s):
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        x1,y1,x2,y2=map(int,b.groups())
        # 画面の端に少しだけ見えている部品は押し損ねるので、もっと見える所まで動かしてから押す
        if y2 - y1 < 16: continue
        print((x1+x2)//2,(y1+y2)//2); break
EOF
)
    if [ -n "$XY" ]; then adb shell input tap $XY; echo "押した：$1 ($XY)"; return 0; fi
    adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/3)) 1500; sleep 2
  done
  echo "見つからない：$1"; return 1
}
has(){ dump; grep -q -E "$1" out/ui.xml; }
# 見つからなければ下へ動かして探す（最大4回）
has_scroll(){ for k in 1 2 3 4 5; do has "$1" && return 0; adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/3)) 1500; sleep 2; done; has "$1" && return 0; echo "「$1」が見つからない。最後の画面の字："; grep -o 'text="[^"]*"' out/ui.xml | head -40; return 1; }
top(){ adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"; }
# 日の番号（ユリウス日）
jdn(){ python3 -c "import datetime;print(datetime.date($1,$2,$3).toordinal()+1721425)"; }

adb install -r koyomi.apk || exit 1
SIZE=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1); SW=${SIZE%x*}; SH=${SIZE#*x}
echo "画面の大きさ：$SIZE"
for x in READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$x; done
adb shell settings put global auto_time 1

# 試し用のカレンダー（Google アカウントの代わり。スマホの中だけのカレンダー）
adb shell content insert --uri "content://com.android.calendar/calendars?caller_is_syncadapter=true\&account_name=koyomi_test\&account_type=LOCAL" \
  --bind account_name:s:koyomi_test --bind account_type:s:LOCAL --bind name:s:test --bind calendar_displayName:s:test \
  --bind calendar_color:i:-16744448 --bind calendar_access_level:i:700 --bind ownerAccount:s:koyomi_test --bind visible:i:1 --bind sync_events:i:1
adb shell content query --uri content://com.android.calendar/calendars --projection _id:calendar_displayName:account_type

# 1) カレンダー
adb logcat -c
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity
sleep 3
shot 1-month
top | grep -q CalendarActivity || ng "カレンダーの画面が出ない"
has "[0-9]{4}年" || ng "上の帯に「〇年」が出ない"
has "[0-9]+月" || ng "上の帯に「〇月」が出ない"
# 祝日の多い月：2027年1月（元日・成人の日）、2026年5月（ゴールデンウィーク）
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2027 1 11)
shot 2-2027-01
has "成人の日" || ng "2027/1/11 を開いても「成人の日」が出ない"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 5 3)
shot 3-2026-05
has "憲法記念日" || ng "2026/5/3 を開いても「憲法記念日」が出ない"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 9)
shot 4-2026-12-09
has "大安" || ng "2026/12/9（大安）を開いても「大安」が出ない"
# テスターの指摘（12/12）の見た目の3つ
#  ・月の形が六曜の文字にかからないか（2026年12月は2けたの日にも月の形が出る。12月は5行）
D0=$(adb shell wm density | tr -d '\r' | grep -oE '[0-9]+' | tail -1)
python3 android/test-koyomi-look.py moon out/koyomi-4-2026-12-09.png out/ui.xml $D0 1.05 5 || ng "月の形が六曜の文字にかかっている"
#  ・上の緑の帯の高さが、カレンダー・設定・アラームの画面で同じ（56dp）か
CALBAR=$(python3 android/test-koyomi-look.py bar out/koyomi-4-2026-12-09.png $D0)
tap "\|設定$" || ng "「⚙」が押せない"
sleep 2
shot 4b-settings
SETBAR=$(python3 android/test-koyomi-look.py bar out/koyomi-4b-settings.png $D0)
#  ・設定の「自分の占いを見る」が1行に収まっているか（前は「る）」だけ次の行に残っていた）
has "自分の占いを見る" || ng "設定に「自分の占いを見る」が無い"
python3 android/test-koyomi-look.py oneline out/ui.xml $D0 "自分の占いを見る" || ng "設定の「自分の占いを見る」が1行に収まっていない"
adb shell input keyevent KEYCODE_BACK; sleep 1
tap "\|アラーム$" || ng "「⏰」が押せない"
sleep 2
shot 4c-alarms
ALBAR=$(python3 android/test-koyomi-look.py bar out/koyomi-4c-alarms.png $D0)
adb shell input keyevent KEYCODE_BACK; sleep 1
echo "上の帯の高さ：カレンダー ${CALBAR}dp／設定 ${SETBAR}dp／アラーム ${ALBAR}dp"
python3 -c "
import sys
v=[float(a) for a in sys.argv[1:]]
sys.exit(0 if max(v)-min(v)<=1.0 and all(54<=x<=58 for x in v) else 1)" "$CALBAR" "$SETBAR" "$ALBAR" || ng "上の帯の高さが画面ごとに違う（カレンダー ${CALBAR}／設定 ${SETBAR}／アラーム ${ALBAR}dp）"

# 2) 予定を足す（今日）
T=$(python3 -c "import datetime;print(datetime.date.today().toordinal()+1721425)")
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $T
sleep 2
tap "＋予定" || ng "「＋予定」が押せない"
sleep 2
shot 5-event-edit
adb shell input text "KoyomiShiken"
sleep 1
tap "^保存" || ng "予定の「保存」が押せない"
sleep 3
shot 6-event-saved
adb shell content query --uri content://com.android.calendar/events --projection _id:title:dtstart:calendar_id | tee out/events.txt
grep -q KoyomiShiken out/events.txt || ng "予定がスマホのカレンダーに入っていない"
has_scroll "KoyomiShiken" || ng "足した予定がカレンダーの画面に出ない"

# 3) アラームを作る（はじめの設定：6:00 月〜金・祝日は休み）
tap "\|アラーム$" || ng "「⏰」が押せない"
sleep 2
tap "＋ 足す" || ng "「＋ 足す」が押せない"
sleep 2
shot 7-alarm-edit
tap "^保存" || ng "アラームの「保存」が押せない"
sleep 2
shot 8-alarm-list
adb shell dumpsys alarm > out/dumpsys-alarm.txt
grep -B2 -A8 "$P" out/dumpsys-alarm.txt | head -60
grep -q "$P" out/dumpsys-alarm.txt || ng "Android の目覚ましに登録されていない"
has "次は " || ng "一覧に「次は 〜」が出ない"

# 4) 次の平日（明日より後）を「自分の休み」にする → 一覧に「お休み：… 自分の休み」
D=$(python3 - <<'EOF'
import datetime
d=datetime.date.today()+datetime.timedelta(days=2)
while d.weekday()>=5: d+=datetime.timedelta(days=1)
print(d.year,d.month,d.day)
EOF
)
set -- $D
OFF=$(jdn $1 $2 $3)
echo "休みにする日：$D（$OFF）"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $OFF
sleep 2
dump
# 月の表（MonthView）の位置から、その日のマスの真ん中を計算して長押し
DENS=$(adb shell wm density | tr -d '\r' | grep -oE '[0-9]+' | tail -1)
echo "画面の細かさ：$DENS"
XY=$(python3 - $1 $2 $3 $DENS <<'EOF'
import re,sys,datetime
y,m,d,dpi=map(int,sys.argv[1:])
x=open('out/ui.xml',encoding='utf-8').read()
best=None
for n in re.findall(r'<node [^>]*>',x):
    if 'class="android.view.View"' in n:
        b=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()))
        if best is None or (b[2]-b[0])*(b[3]-b[1])>(best[2]-best[0])*(best[3]-best[1]): best=b
x1,y1,x2,y2=best
first=datetime.date(y,m,1); shift=(first.weekday()+1)%7  # 日曜はじまり
start=first-datetime.timedelta(days=shift)
nxt=datetime.date(y+(m==12),m%12+1,1); last=nxt-datetime.timedelta(days=1)
rows=(last-start).days//7+1
idx=(datetime.date(y,m,d)-start).days
dens=dpi/160.0
hh=26*dens*1.05  # 曜日の見出しの高さ（文字の大きさ「中」）
cw=(x2-x1)/7; ch=(y2-y1-hh)/rows
print(int(x1+(idx%7+0.5)*cw), int(y1+hh+(idx//7+0.5)*ch))
EOF
)
echo "長押し：$XY（月の表の位置：$(python3 -c "
import re
x=open('out/ui.xml',encoding='utf-8').read()
print([n for n in re.findall(r'<node [^>]*class=\"android.view.View\"[^>]*>',x)][:2])" | grep -oE 'bounds="[^"]*"' | head -2 | tr '\n' ' ')）"
adb shell input swipe $XY $XY 1200
sleep 2
shot 9-longpress
if has "休みにする"; then echo "長押しで選択肢が出た"; adb shell input keyevent KEYCODE_BACK; sleep 1
else ng "日付を長押ししても選択肢が出ない"; fi
# 同じ選択肢を「休み・アラーム」の釦から出して、有給にする
tap "休み・アラーム" || ng "「休み・アラーム」が押せない"
sleep 2
tap "^休みにする" || ng "「休みにする」が出ない"
sleep 2
tap "^有給\|" || ng "休みの種類「有給」が出ない"
sleep 2
shot 10-offday
has "有給" || ng "休みにした日に「有給」と出ない"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $T
sleep 1
tap "\|アラーム$"
sleep 2
shot 11-alarm-list-off
has "お休み：.*有給" || ng "有給にした日が、アラームの一覧で「お休み：… 有給」になっていない"

# 4b) 日付を決めた「この日だけのアラーム」（ハジメさんの要望 12/12：前もって〇日の土曜だけ早起きのアラームを仕掛けたい）
#  5日以上先の土曜を開き、「休み・アラーム」→「この日だけのアラームを作る」→ 保存。
#  ・作る画面に「〇月〇日（土）だけ鳴らす」と「日付を決めた1回だけ：〇月〇日（土） 6:00 に鳴ります」が出るか
#  ・Android の目覚ましに、その土曜の 6:00 で登録されるか ・一覧に「〇/〇(土)だけ」、カレンダーのその日に「この日だけのアラーム：6:00」と出るか
#  ・終わったら消す（ほかの試験に響かないように）
SATD=$(python3 -c "
import datetime
d=datetime.date.today()+datetime.timedelta(days=5)
while d.weekday()!=5: d+=datetime.timedelta(days=1)
print(d.year,d.month,d.day)")
set -- $SATD
SAT=$(jdn $1 $2 $3); SATM=$2; SATDAY=$3; SATISO=$(printf "%04d-%02d-%02d" $1 $2 $3)
echo "この日だけのアラームの日：$SATD（$SAT）"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $SAT
sleep 2
tap "休み・アラーム" || ng "「休み・アラーム」が押せない（この日だけのアラーム）"
sleep 2
tap "^この日だけのアラームを作る" || ng "「この日だけのアラームを作る」が出ない"
sleep 2
shot 11b-dated-edit
has_scroll "${SATM}月${SATDAY}日（土）だけ鳴らす" || ng "作る画面に「${SATM}月${SATDAY}日（土）だけ鳴らす」が出ない"
has_scroll "日付を決めた1回だけ：${SATM}月${SATDAY}日（土） 6:00 に鳴ります" || ng "作る画面に「日付を決めた1回だけ：${SATM}月${SATDAY}日（土） 6:00 に鳴ります」が出ない"
tap "^保存" || ng "この日だけのアラームの「保存」が押せない"
sleep 2
# 保存するとカレンダーに戻るので、アラームの一覧を開いて確かめる
tap "\|アラーム$"; sleep 2
shot 11c-dated-list
has_scroll "${SATM}/${SATDAY}\(土\)だけ" || ng "アラームの一覧に「${SATM}/${SATDAY}(土)だけ」が出ない"
adb shell dumpsys alarm | tr -d '\r' > out/dumpsys-alarm-dated.txt
grep -E "$SATISO 06:00" out/dumpsys-alarm-dated.txt | head -3
grep -qE "$SATISO 06:00" out/dumpsys-alarm-dated.txt && echo "OK Android の目覚ましに $SATISO 6:00 で登録された" || ng "Android の目覚ましに $SATISO 6:00 が登録されていない"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $SAT
sleep 2
shot 11d-dated-day
has_scroll "この日だけのアラーム：6:00" || ng "カレンダーの${SATM}/${SATDAY}に「この日だけのアラーム：6:00」が出ない"
# 消す
tap "\|アラーム$"; sleep 2
tap "${SATM}/${SATDAY}\(土\)だけ" || ng "一覧の「この日だけ」のアラームが開けない"
sleep 2
tap "^消す\\|" && sleep 1 && tap "^消す\\|"
sleep 2
has "${SATM}/${SATDAY}\(土\)だけ" && ng "この日だけのアラームを消せない"
# ここはアラームの一覧のまま（次の 5) は一覧から「月〜金」を開く）

# 5) 試しに鳴らす → 鳴っている画面 → 止める
tap "月〜金" || ng "アラームを開けない"
sleep 2
tap "試しに鳴らす" || ng "「試しに鳴らす」が押せない"
sleep 4
shot 12-ringing
top | tee out/top-ring.txt
grep -q RingActivity out/top-ring.txt || ng "鳴っている画面が出ない"
adb shell dumpsys audio > out/dumpsys-audio.txt
grep -i -E "USAGE_ALARM|usage=4" out/dumpsys-audio.txt | head -5
tap "^止める\|" || ng "「止める」が押せない"
sleep 3
shot 13-stopped
top | grep -q RingActivity && ng "止めても鳴っている画面が消えない"
adb shell dumpsys activity services $P | grep -q RingService && ng "止めても音の係が止まらない"

# 7) 暦注：2026/12/16 は天赦日・一粒万倍日（国立国会図書館の決め方／ベストカレンダーの一覧と同じ）、12/24 は満月
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16)
sleep 2
shot 16-tensha
has "天赦日" || ng "2026/12/16 に「天赦日」が出ない"
has "一粒万倍日" || ng "2026/12/16 に「一粒万倍日」が出ない"
has "甲子の日" || ng "2026/12/16 に「甲子の日」が出ない"
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 24)
sleep 2
shot 17-fullmoon
has "満月（10:28）" || ng "2026/12/24 に「満月（10:28）」が出ない（国立天文台：10時28分）"
# 月の満ち欠けの画面（月の絵を押す）
tap "\|月の満ち欠け$" || ng "月の絵が押せない"
sleep 2
shot 18-moon
has "月齢 15.1　満月 10:28" || ng "月の満ち欠けの画面に 12/24 の満月（月齢15.1・10:28）が出ない"
adb shell input keyevent KEYCODE_BACK; sleep 1
# 暦の言葉の意味（日付の欄を押す）
tap "押すと言葉の意味" || ng "日付の欄が押せない"
sleep 2
shot 19-guide
has "大安（たいあん）" || ng "意味の画面に大安が出ない"
has_scroll "天赦日（てんしゃにち）" || ng "意味の画面に天赦日が出ない"
shot 19b-guide-kichi
adb shell input keyevent KEYCODE_BACK; sleep 1

# 8) 仕事の休みをまとめて登録（年末年始）
tap "\|アラーム$"; sleep 2
tap "仕事の休みを登録する" || ng "アラームの一覧から「仕事の休みを登録する」が押せない"
sleep 2
shot 20-offdays
tap "^年末年始\|" || ng "「年末年始」が押せない"
sleep 2
has_scroll "選んだ日：6日" || ng "年末年始で6日（12/29〜1/3）が選ばれない"
tap "選んだ日を「年末年始」にする" || ng "「選んだ日を年末年始にする」が押せない"
sleep 2
shot 21-offdays-saved
has_scroll "年末年始（6日）" || ng "登録した休みの一覧に「年末年始（6日）」が出ない"
adb shell input keyevent KEYCODE_BACK; sleep 1

# 9) 自分の占い（四柱推命）：生まれを入れる（MiniWebtool の例 1988/4/12 7:30）→ 日主は丁・吉は木と火
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 6)
sleep 2
tap "自分の占い" || ng "「自分の占い」が押せない"
sleep 2
fill(){ tap "$1" && adb shell input text "$2" && sleep 0.5; }
fill "^年（例 1990）" 1988 || ng "生まれの「年」の欄が無い"
fill "^月\\|" 4 || ng "生まれの「月」の欄が無い"
fill "^日\\|" 12 || ng "生まれの「日」の欄が無い"
fill "^時（0〜23）" 7 || ng "生まれの「時」の欄が無い"
fill "^分\\|" 30 || ng "生まれの「分」の欄が無い"
shot 22-birth
tap "^決める" || ng "「決める」が押せない"
sleep 2
shot 23-fortune
has "1988年4月12日 7:30 生まれ" || ng "生まれが保存されていない"
has "日主（あなた自身）は「丁」＝陰の火" || ng "日主が丁（陰の火）になっていない"
has_scroll "あなたに吉となる五行：木・火" || ng "吉の五行が木・火になっていない"
shot 24-fortune-2
# 下の「日ごとの運勢」まで動かして画面を残す（目で確かめるため）
has_scroll "日ごとの運勢" || ng "日ごとの運勢の一覧が出ない"
# 5段階の判定（凶・注意・平・吉・大吉、冲・刑も見る）を試験の側で計算し直して照らす
adb logcat -d -s koyomi:I | tr -d '\r' > out/koyomi-log-fortune.txt
python3 android/test-koyomi-judge.py out/koyomi-log-fortune.txt || ng "四柱推命の5段階の判定が、試験の側の計算と合わない"
for k in 1 2 3; do shot "24-fortune-list-$k"; adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/4)) 1500; sleep 2; done
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 6)
sleep 2
shot 25-calendar-fortune
has "ズバリ×あなた ★★★☆☆　運勢 大吉・印綬" || ng "2026/12/6 のズバリ×あなたが「★3・運勢 大吉・印綬」になっていない"
has "ズバリ：始めごとは控えめにする日（不成就日）" || ng "2026/12/6 のズバリが「始めごとは控えめにする日（不成就日）」になっていない"
# ズバリ：2026/12/16 は天赦日＋一粒万倍日 → 最強の開運日。押すと向いていること・避けたいこと
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16)
sleep 2
has "ズバリ：最強の開運日（天赦日＋一粒万倍日）" || ng "2026/12/16 のズバリが「最強の開運日」になっていない"
tap "^ズバリ" || ng "ズバリが押せない"
sleep 2
shot 26-zubari
# 12/16（甲子）：天干の甲（木）は吉、地支の子（水）は負担 → 平。暦は最強の開運日 → ★4（2026-12-13 の5段階にしてから）
has "ズバリ×あなた　★★★★☆" || ng "2026/12/16 のズバリ×あなたが★4になっていない"
has "あなたの運勢：平" || ng "2026/12/16 のあなたの運勢が「平」になっていない"
has "勉強・資格・習いごとを始めるのに向く日" || ng "2026/12/16 のズバリ×あなたの説明が出ない"
has "暦で向いていること" || ng "ズバリを押しても「暦で向いていること」が出ない"
has "借金" || ng "一粒万倍日の「借金を避ける」が出ない"
# 説明の下の方も目で確かめるため、実際に動かして画面を残す
for k in 2 3 4; do adb shell input swipe $((SW/2)) $((SH*2/3)) $((SW/2)) $((SH/4)) 1500; sleep 2; shot "26-zubari-$k"; done
adb shell input keyevent KEYCODE_BACK; sleep 1
# 体感の記録 → 合う占いを調べる（2026-12-13）：今日を「○ よかった」にすると、記録 1日・一致 ?／1日 と出るか
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $T
sleep 2
adb logcat -c
tap "\|体感 ○ よかった$" || ng "カレンダーに「この日の体感」の ○ が無い"
sleep 1
adb logcat -d -s koyomi:I | tr -d '\r' | grep "体感を記録" || ng "体感が記録されない"
tap "^この日の体感" || ng "「この日の体感（… 合う占いを調べる）」が押せない"
sleep 2
shot 26b-match
has "記録 1日" || ng "合う占いを調べる画面に「記録 1日」が出ない"
has "まだ判断できません（あと 29日分" || ng "30日たまる前なのに「まだ判断できません」が出ない"
has_scroll "一致 [01]／1日" || ng "占いごとの「一致 ?／1日」が出ない"
adb logcat -d -s koyomi:I | tr -d '\r' | grep "合う占い|" | tail -4
adb shell input keyevent KEYCODE_BACK; sleep 1
# 記録を消す（ほかの試験に響かないように）：もう一度 ○ を押す
tap "\|体感 ○ よかった$"; sleep 1

# 6) ウィジェットを置く（設定 →「月のカレンダーを置く」→ Android の確認で「追加」）。1つ置くとホーム画面に戻るので、毎回設定を開き直す
N=0
for W in "月のカレンダーを置く" "今日（予定・アラーム）を置く"; do
  N=$((N+1))
  adb shell am start -W --activity-clear-top -n $P/.CalendarActivity >/dev/null
  sleep 2
  tap "\|設定$" || ng "「⚙」が押せない"
  sleep 2
  [ $N = 1 ] && shot 14-settings
  tap "$W" || ng "「$W」が押せない"
  sleep 3
  shot "15p-pin-$N-dialog"
  tap "(?i)^(add|追加|ホーム画面に追加|add to home screen|add automatically)" || ng "ウィジェットを置く確認が出ない（$W）"
  sleep 4
  shot "15p-pin-$N-after"
done
adb shell input keyevent KEYCODE_HOME
sleep 4
shot 15-home-widgets
# ウィジェットは1〜3ページ目のどこかに置かれる（ホーム画面の空き具合で変わる）。描かれるまで少し待つこともあるので、各ページで2回見る
ZWPAT="ズバリ (最強の開運日|最上の吉日|吉と凶が重なる|始めごとに最高|始めごと控えめ|何をするにも吉|始めるのに吉|お金のことに吉|静かに過ごす|正午だけ吉|午前中が勝負|午後から動く|祝い事に吉)"
ZW=0
for pg in 1 2 3; do
  [ $pg = 1 ] || { adb shell input swipe $((SW*4/5)) $((SH/2)) $((SW/5)) $((SH/2)) 300; sleep 3; }
  [ $pg = 2 ] && shot 15b-home-widgets-2
  for t in 1 2; do has "$ZWPAT" && { ZW=1; break; }; sleep 3; done
  [ $ZW = 1 ] && { echo "ズバリのウィジェット：$pg ページ目"; break; }
done
[ $ZW = 1 ] || ng "今日のウィジェットにズバリが出ない"
echo "最後に見たホーム画面の、ズバリの字："; grep -o 'text="ズバリ[^"]*"' out/ui.xml || { echo "（無し）画面にある字："; grep -o ' text="[^"]\+"' out/ui.xml | head -40; }
adb shell dumpsys appwidget > out/dumpsys-appwidget.txt
# 「置かれたウィジェット」（Widgets: の欄）だけを見る（Providers: の欄は、置かなくても載るので見ない）
sed -n '/^ *Widgets:/,/^ *Hosts:/p' out/dumpsys-appwidget.txt > out/placed-widgets.txt
echo "---- 置かれたウィジェット"; grep -E "provider=|ProviderId" out/placed-widgets.txt | head -20
grep -q "MonthWidget" out/placed-widgets.txt || ng "月のウィジェットが置かれていない"
grep -q "TodayWidget" out/placed-widgets.txt || ng "今日のウィジェットが置かれていない"

# アプリの一覧（ホーム画面を下から上へ）に「ズバリ暦」のアイコンと名前が出るか
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell input swipe $((SW/2)) $((SH*9/10)) $((SW/2)) $((SH/5)) 400; sleep 3
shot 27-app-list
has_scroll "ズバリ暦" || ng "アプリの一覧に「ズバリ暦」が無い"
# 一覧の下の方（ズバリ暦の名前まで）を目で確かめるため、実際に動かして画面を残す
adb shell input swipe $((SW/2)) $((SH*4/5)) $((SW/2)) $((SH/5)) 1500; sleep 2
shot 27-app-list-2
adb shell input keyevent KEYCODE_HOME; sleep 1

# 生まれを消す（プライバシー）：占いの画面の「生まれを消す」→「消す」で、入れる前の画面に戻る
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16)
sleep 2
tap "^ズバリ×あなた" || ng "カレンダーの「ズバリ×あなた」が押せない"
sleep 2
tap "^自分の占い\\|" || ng "ズバリの説明の「自分の占い」が押せない"
sleep 2
# 占いの画面は長いので、一番下の「生まれを消す」が出るまで動かす（最大20回）
for k in $(seq 1 20); do has 'text="生まれを消す"' && break; adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/5)) 400; sleep 1; done
tap "^生まれを消す" || ng "「生まれを消す」が押せない"
sleep 1
shot 28-birth-delete
tap "^消す" || ng "生まれを消す確認の「消す」が押せない"
sleep 2
has "生年月日と生まれた時刻を入れる" || ng "生まれを消しても、入れる前の画面に戻らない"
shot 28-birth-deleted
adb shell input keyevent KEYCODE_BACK; sleep 1

# 広告：カレンダーの画面の下に広告（試し用）が出るか。設定には広告の説明が出て、商品が無いときは「広告を消す」のボタンが出ないか
# GitHub の版（試し用の広告 ID）は、ふだんは広告を出さない（ハジメさん自分用 2026-12-13）。まずそれを確かめてから、test_ads を付けて試し用の広告を出させる
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16)
sleep 6
tap "\|設定$" || ng "「⚙」が押せない（広告なしの確かめ）"
sleep 2
has_scroll "この版（GitHub から入れた版）は広告を出しません" || ng "GitHub の版なのに、設定に「広告を出しません」が出ない"
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16) --ez test_ads true
sleep 8
shot 29-calendar-ad
tap "\|設定$" || ng "「⚙」が押せない"
sleep 2
# 「広告を消す」の商品は Play にまだ出していない（試験のスマホは Play からも入れていない）ので、買うボタンは出ず、広告の説明だけが出る
has_scroll "カレンダーの画面の下に広告が出ます" || ng "設定に広告の説明が無い"
sleep 4
shot 29-remove-ads
has "広告を消す（買い切り）" && ng "商品が無いのに「広告を消す（買い切り）」のボタンが出ている"
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1

# 10) Google Play に載せる画面（API 36 のときだけ）。ふつうのスマホの大きさ（1080×1920）にして撮る
#  ・広告の試し用の表示が写らないよう、機内モードにしてからアプリを開き直す
#  ・上の帯（時刻・電池）は「デモの表示」でそろえる
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = "36" ]; then
  OSW=$SW; OSH=$SH
  adb shell am force-stop $P
  adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 3
  adb shell wm size 1080x1920; adb shell wm density 440; sleep 3
  SW=1080; SH=1920
  adb shell settings put global sysui_demo_allowed 1
  adb shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0900 >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e mobile hide -e airplane hide >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false >/dev/null
  # 生まれを入れ直す（上で消したため）
  adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16) >/dev/null; sleep 3
  tap "自分の占い" || ng "（Play の画面）「自分の占い」が押せない"
  sleep 2
  fill "^年（例 1990）" 1988; fill "^月\\|" 4; fill "^日\\|" 12; fill "^時（0〜23）" 7; fill "^分\\|" 30
  tap "^決める" || ng "（Play の画面）「決める」が押せない"
  sleep 2
  shot store-4-fortune
  adb shell input keyevent KEYCODE_BACK; sleep 1
  adb shell am start -W --activity-clear-top -n $P/.CalendarActivity --ei day $(jdn 2026 12 16) >/dev/null; sleep 3
  shot store-1-calendar
  has "ズバリ：最強の開運日" || ng "（Play の画面）カレンダーにズバリが出ない"
  tap "^ズバリ：" || ng "（Play の画面）ズバリが押せない"
  sleep 2; shot store-2-zubari
  adb shell input keyevent KEYCODE_BACK; sleep 1
  tap "^ズバリ×あなた" || ng "（Play の画面）ズバリ×あなたが押せない"
  sleep 2; shot store-3-awase
  adb shell input keyevent KEYCODE_BACK; sleep 1
  tap "\\|アラーム$" || ng "（Play の画面）アラームが押せない"
  sleep 2; shot store-5-alarm
  adb shell input keyevent KEYCODE_BACK; sleep 1
  adb shell input keyevent KEYCODE_HOME; sleep 4
  for pg in 1 2 3 4; do
    has "$ZWPAT" && { shot store-6-widget; break; }
    adb shell input swipe $((SW*4/5)) $((SH/2)) $((SW/5)) $((SH/2)) 300; sleep 3
  done
  [ -f out/koyomi-store-6-widget.png ] || ng "（Play の画面）ウィジェットのあるホーム画面が見つからない"
  for f in out/koyomi-store-*.png; do python3 -c "import struct,sys;d=open(sys.argv[1],'rb').read(24);print(sys.argv[1],struct.unpack('>II',d[16:24]))" "$f"; done
  adb shell am broadcast -a com.android.systemui.demo -e command exit >/dev/null
  adb shell wm size reset; adb shell wm density reset
  adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable
  SW=$OSW; SH=$OSH
fi

# 落ちた記録
adb logcat -d -b crash > out/crash.txt
adb logcat -d | grep -E "AndroidRuntime|$P" | tail -200 > out/logcat.txt
if grep -q "$P" out/crash.txt; then cat out/crash.txt | tail -60; ng "アプリが落ちた"; fi

if [ -n "$NG" ]; then echo "==== だめだったこと：$NG"; exit 1; fi
echo "==== ズバリ暦：全部合格"
