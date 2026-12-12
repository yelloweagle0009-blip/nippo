package jp.nippo.koyomi;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** はじめの画面：月のカレンダーと、選んだ日の予定 */
public class CalendarActivity extends Activity implements MonthView.Listener {
    static final String EXTRA_DAY = "day";

    private int year, month, selected;
    private MonthView mv;
    private TextView title, dayHead, daySub;
    private MoonView moon;
    private TextView fortune, zubari;
    static final int[] TONE_COLOR = {0xFF757575, 0xFF00796B, 0xFF00796B, 0xFFE65100};  // 控えめ・ふつう・よい・とてもよい
    private LinearLayout dayList;
    private ScrollView daySv;
    private android.widget.FrameLayout adBox;
    private int shownDay = Integer.MIN_VALUE;
    private Map<Integer, List<EventRepo.Ev>> events = Collections.emptyMap();
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private int loadSeq = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.loadHolidays(this);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        // 上の帯：◀ 2026年12月 ▶   今日 ⏰ ⚙
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.PRIMARY);
        bar.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
        bar.setMinimumHeight(Ui.dp(this, Ui.BAR_H));
        TextView prev = Ui.barButton(this, "◀");
        prev.setOnClickListener(v -> onSwipe(-1));
        title = Ui.bold(this, "", 20, Color.WHITE);
        // 2行の題名（年・月）でも帯が 56dp に収まる大きさ。文字の大きさの設定で帯の高さが変わらないよう dp で決める
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(2);
        title.setLineSpacing(0, 0.85f);
        // 上下の余白は付けない（2行の題名でも帯が 56dp に収まり、設定などほかの画面の帯と同じ高さになる）
        title.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        title.setIncludeFontPadding(false);
        title.setOnClickListener(v -> pickDate());
        TextView next = Ui.barButton(this, "▶");
        next.setOnClickListener(v -> onSwipe(1));
        TextView todayBtn = Ui.barButton(this, "今日");
        todayBtn.setOnClickListener(v -> { selected = EventRepo.today(); int[] d = Koyomi.ymd(selected); year = d[0]; month = d[1]; refresh(); });
        TextView alarm = Ui.barButton(this, "⏰");
        alarm.setContentDescription("アラーム");
        alarm.setOnClickListener(v -> startActivity(new Intent(this, AlarmListActivity.class)));
        TextView set = Ui.barButton(this, "⚙");
        set.setContentDescription("設定");
        set.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        bar.addView(prev);
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(next);
        bar.addView(todayBtn);
        bar.addView(alarm);
        bar.addView(set);
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, Ui.BAR_H)));

        mv = new MonthView(this);
        mv.setListener(this);
        root.addView(mv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 56));

        // 下：選んだ日の情報と予定
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFFF5F5F5);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 2));
        // 月の形（押すと、その月の満ち欠けの一覧）
        moon = new MoonView(this);
        moon.setContentDescription("月の満ち欠け");
        moon.setOnClickListener(v -> startActivity(new Intent(this, MoonActivity.class).putExtra(MoonActivity.EXTRA_DAY, selected)));
        head.addView(moon, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        LinearLayout heads = new LinearLayout(this);
        heads.setOrientation(LinearLayout.VERTICAL);
        heads.setPadding(Ui.dp(this, 10), 0, 0, 0);
        dayHead = Ui.bold(this, "", 19, Ui.SUB);
        daySub = Ui.text(this, "", 14, Ui.SUB);
        heads.addView(dayHead);
        heads.addView(daySub);
        // 押すと、暦の言葉の意味
        heads.setOnClickListener(v -> startActivity(new Intent(this, GuideActivity.class)));
        head.addView(heads, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        // ズバリ今日はこんな日（押すと、向いていること・避けたいこと）
        zubari = Ui.bold(this, "", 16, Ui.PRIMARY);
        zubari.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 10), 0);
        zubari.setOnClickListener(v -> showZubari(selected));
        panel.addView(zubari);
        panel.addView(head);
        // 自分の占い（四柱推命）：押すと占いの画面
        fortune = Ui.bold(this, "", 15, Ui.PRIMARY);
        fortune.setPadding(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 10), Ui.dp(this, 4));
        // 生まれを入れていれば「ズバリ×あなた」の説明、まだなら占いの画面（生まれを入れる）
        fortune.setOnClickListener(v -> {
            if (Store.chart(this) != null) showZubari(selected);
            else startActivity(new Intent(this, FortuneActivity.class).putExtra(FortuneActivity.EXTRA_DAY, selected));
        });
        panel.addView(fortune);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 10), Ui.dp(this, 4));
        // 長押しを知らなくても使えるように、同じ選択肢を釦でも出す
        TextView menu = Ui.button(this, "休み・アラーム", Color.WHITE, Ui.PRIMARY);
        menu.setTextSize(14);
        menu.setOnClickListener(v -> onDayLongPress(selected));
        btns.addView(menu, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView add = Ui.button(this, "＋予定", Ui.PRIMARY, Color.WHITE);
        add.setTextSize(14);
        add.setOnClickListener(v -> newEvent(selected));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        al.leftMargin = Ui.dp(this, 6);
        btns.addView(add, al);
        panel.addView(btns);
        dayList = new LinearLayout(this);
        dayList.setOrientation(LinearLayout.VERTICAL);
        dayList.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 10));
        panel.addView(dayList);
        // 下の欄は全体を上下に動かせるようにする（画面の小さいスマホでも釦や予定が隠れないように）
        daySv = new ScrollView(this);
        daySv.setBackgroundColor(0xFFF5F5F5);
        daySv.addView(panel);
        root.addView(daySv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 44));
        // 広告（画面の一番下。「広告を消す」を買った人には出さない）
        adBox = new android.widget.FrameLayout(this);
        adBox.setBackgroundColor(0xFFF5F5F5);
        adBox.setVisibility(View.GONE);
        root.addView(adBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);

        selected = getIntent().getIntExtra(EXTRA_DAY, EventRepo.today());
        int[] d = Koyomi.ymd(selected);
        year = d[0]; month = d[1];
        askPermissions();
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);   // 後から getIntent() で読むもの（試験の test_ads など）も新しい方にする
        if (in.hasExtra(EXTRA_DAY)) {
            selected = in.getIntExtra(EXTRA_DAY, EventRepo.today());
            int[] d = Koyomi.ymd(selected);
            year = d[0]; month = d[1];
            shownDay = Integer.MIN_VALUE;   // 外から日を指定して開いたときは、欄の一番上から見せる
            refresh();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        Ads.show(this, adBox);
        // 買ってあるかを Google Play に確かめ直す（入れ直した・別のスマホで買った場合も広告が消える）
        Pay.refresh(this, () -> runOnUiThread(() -> { if (Store.adFree(this)) Ads.hide(adBox); else Ads.show(this, adBox); }));
    }
    @Override protected void onDestroy() { bg.shutdownNow(); super.onDestroy(); }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_CALENDAR);
            need.add(Manifest.permission.WRITE_CALENDAR);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty() && !Store.sp(this).getBoolean("asked_perm", false)) {
            Store.sp(this).edit().putBoolean("asked_perm", true).apply();
            requestPermissions(need.toArray(new String[0]), 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        refresh();
        MonthWidget.updateAll(this);
        TodayWidget.updateAll(this);
    }

    private void refresh() {
        // 幅の狭いスマホでも崩れないように、上に小さく「2026年」、下に大きく「12月」
        android.text.SpannableStringBuilder tt = new android.text.SpannableStringBuilder(year + "年\n" + month + "月");
        tt.setSpan(new android.text.style.RelativeSizeSpan(0.62f), 0, String.valueOf(year).length() + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(tt);
        mv.setMonth(year, month, Store.mondayFirst(this), Store.rokuyoMode(this), Store.showLunar(this), Store.textSize(this));
        mv.setSelected(selected);
        mv.setNotes(Store.showKichi(this), Store.showKyo(this), Store.showMoon(this), Store.showSekki(this));
        mv.setOffLabels(Store.offLabels(this));
        final int from = mv.firstDay(), to = mv.lastDay(), seq = ++loadSeq;
        final Set<Integer> off = Store.offDays(this);
        mv.setData(events, off);
        showDay();
        bg.execute(() -> {
            Map<Integer, List<EventRepo.Ev>> ev = EventRepo.byDay(this, from, to);
            runOnUiThread(() -> {
                if (seq != loadSeq || isFinishing()) return;
                events = ev;
                mv.setData(ev, off);
                showDay();
            });
        });
    }

    private void showDay() {
        int d = selected;
        if (d != shownDay) { shownDay = d; daySv.scrollTo(0, 0); }   // 別の日を選んだら欄の一番上から見せる
        dayHead.setText(Ui.md(d));
        dayHead.setTextColor(Ui.dayColor(d));
        Zubari.Result z = Zubari.of(d);
        zubari.setText("ズバリ：" + z.headline + " ›");
        zubari.setTextColor(TONE_COLOR[z.tone + 1]);
        daySub.setText(dayInfo(d));
        Shichu.Chart ch = Store.chart(this);
        if (ch == null) {
            fortune.setText("自分の占い（四柱推命）を見る ›");
            fortune.setTextColor(Ui.PRIMARY);
        } else {
            Awase.Result a = Awase.of(ch, d);
            Shichu.Judge jg = Shichu.judge(ch, d);
            fortune.setText("ズバリ×あなた " + Awase.stars(a.stars) + "　運勢 " + jg.level() + "・" + Shichu.TSUHEN[jg.tsuhen] + " ›");
            fortune.setTextColor(FortuneActivity.LEVEL_COLOR[jg.score + 2]);
        }
        moon.setAge(Koyomi.moonAge(d));
        dayList.removeAllViews();
        // この日の体感（今日まで）：○△× を押して記録 → 「合う占いを調べる」で占いごとの一致を比べる
        if (d <= EventRepo.today()) {
            TextView fh = Ui.bold(this, "この日の体感（記録 " + Store.feels(this).size() + "日・合う占いを調べる ›）", 14, Ui.PRIMARY);
            fh.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 4));
            fh.setOnClickListener(v -> MatchActivity.open(this));
            dayList.addView(fh);
            dayList.addView(MatchActivity.feelButtons(this, d, this::showDay));
        }
        // この日だけのアラーム（日付を決めた1回だけ）があれば、時刻を並べる（押すとアラームの一覧）
        List<Alarm> dated = new ArrayList<>();
        for (Alarm al : Store.alarms(this)) if (al.enabled && al.days == 0 && al.date == d) dated.add(al);
        if (!dated.isEmpty()) {
            Collections.sort(dated, (x, y) -> (x.hour * 60 + x.minute) - (y.hour * 60 + y.minute));
            StringBuilder sb = new StringBuilder("⏰ この日だけのアラーム：");
            for (int i = 0; i < dated.size(); i++) sb.append(i > 0 ? "・" : "").append(Ui.hm(dated.get(i).hour, dated.get(i).minute));
            TextView t = Ui.bold(this, sb + " ›", 15, Ui.PRIMARY);
            t.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 4));
            t.setOnClickListener(v -> startActivity(new Intent(this, AlarmListActivity.class)));
            dayList.addView(t);
        }
        if (!EventRepo.canRead(this)) {
            TextView t = Ui.text(this, "予定を出すには、カレンダーの許可が要ります（ここを押す）", 15, MonthView.RED);
            t.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
            t.setOnClickListener(v -> {
                Store.sp(this).edit().putBoolean("asked_perm", false).apply();
                askPermissions();
            });
            dayList.addView(t);
            return;
        }
        List<EventRepo.Ev> list = events.get(d);
        if (list == null || list.isEmpty()) {
            TextView t = Ui.text(this, "予定はありません。日付を長押しすると、休みの印などを付けられます", 14, 0xFF9E9E9E);
            t.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
            dayList.addView(t);
            return;
        }
        for (EventRepo.Ev e : list) dayList.addView(eventRow(e));
    }

    /** その日の暦：祝日・二十四節気・六曜・吉日・凶日・旧暦・干支・月齢・自分の休み */
    private CharSequence dayInfo(int d) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        String hol = Koyomi.holiday(d);
        if (hol != null) span(sb, hol + "　", MonthView.RED, true);
        String sk = Koyomi.sekki(d);
        if (sk != null) span(sb, sk + "　", 0xFF2E7D32, true);
        int rk = Koyomi.rokuyo(d);
        span(sb, Koyomi.ROKUYO[rk], rk == 0 ? MonthView.TAIAN : Ui.SUB, rk == 0);
        if (Store.offDays(this).contains(d)) span(sb, "　［" + Store.offLabel(this, d) + "］", 0xFF2E7D32, true);
        java.util.List<String> ki = Koyomi.kichijitsu(d), ky = Koyomi.kyojitsu(d);
        if (!ki.isEmpty() || !ky.isEmpty()) {
            sb.append("\n");
            for (String k : ki) span(sb, k + " ", k.equals("天赦日") ? 0xFFE65100 : 0xFFB8860B, true);
            for (String k : ky) span(sb, k + " ", 0xFF757575, false);
        }
        sb.append("\n").append(Ui.lunarText(d)).append("　").append(Koyomi.kanshiName(d)).append("の日");
        sb.append("\n").append(moonText(d));
        span(sb, "\n押すと言葉の意味 ›", Ui.PRIMARY, false);
        return sb;
    }

    /** ズバリの詳しい中身：向いていること・避けたいこと・あなたの運勢 */
    private void showZubari(int d) {
        Zubari.Result z = Zubari.of(d);
        Shichu.Chart ch = Store.chart(this);
        StringBuilder sb = new StringBuilder();
        if (ch != null) sb.append(Awase.text(ch, d)).append("\n");
        sb.append("【暦で向いていること】\n");
        for (String g : z.good) sb.append("・").append(g).append("\n");
        if (!z.avoid.isEmpty()) {
            sb.append("\n【暦で避けたいこと】\n");
            for (String a : z.avoid) sb.append("・").append(a).append("\n");
        }
        if (ch == null) sb.append("\n※ 生まれ（生年月日と時刻）を入れると、あなたの星と組み合わせた「ズバリ×あなた」も出ます。\n");
        sb.append("\n（六曜・吉日・凶日の意味は、国立国会図書館「日本の暦」などの説明によります。")
                .append(ch != null ? Awase.METHOD : "楽しむための目安です。").append("）");
        new AlertDialog.Builder(this).setTitle(Ui.md(d) + "　" + z.headline).setMessage(sb.toString())
                .setPositiveButton("閉じる", null)
                .setNeutralButton("言葉の意味", (dd, w) -> startActivity(new Intent(this, GuideActivity.class)))
                .setNegativeButton("自分の占い", (dd, w) -> startActivity(new Intent(this, FortuneActivity.class).putExtra(FortuneActivity.EXTRA_DAY, d)))
                .show();
    }

    static String moonText(int d) {
        StringBuilder sb = new StringBuilder();
        int[] ph = Koyomi.phaseOn(d);
        sb.append(String.format(java.util.Locale.JAPAN, "月齢 %.1f", Koyomi.moonAge(d)));
        if (ph != null) sb.append(String.format(java.util.Locale.JAPAN, "・%s（%d:%02d）", Koyomi.PHASE_NAME[ph[0]], ph[1], ph[2]));
        int[] nx = MoonDraw.nextPhase(d);
        if (nx != null) sb.append("・").append(Koyomi.PHASE_NAME[nx[0]]).append("まで").append(nx[1]).append("日");
        return sb.toString();
    }

    private static void span(android.text.SpannableStringBuilder sb, String t, int color, boolean bold) {
        int a = sb.length();
        sb.append(t);
        sb.setSpan(new android.text.style.ForegroundColorSpan(color), a, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), a, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private View eventRow(EventRepo.Ev e) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(Color.WHITE);
        bgd.setCornerRadius(Ui.dp(this, 8));
        row.setBackground(bgd);
        View chip = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(e.color != 0 ? (e.color | 0xFF000000) : 0xFF42A5F5);
        g.setCornerRadius(Ui.dp(this, 3));
        chip.setBackground(g);
        row.addView(chip, new LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 36)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(Ui.dp(this, 10), 0, 0, 0);
        tx.addView(Ui.bold(this, e.title, 16, MonthView.INK));
        String sub = Ui.evTime(e);
        if (e.location != null && !e.location.isEmpty()) sub += "　" + e.location;
        if (e.rrule != null && !e.rrule.isEmpty()) sub += "　（くり返し）";
        tx.addView(Ui.text(this, sub, 13, Ui.SUB));
        row.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.setOnClickListener(v -> startActivity(new Intent(this, EventEditActivity.class)
                .putExtra(EventEditActivity.EXTRA_EVENT, e.eventId).putExtra(EventEditActivity.EXTRA_DAY, selected)));
        LinearLayout.LayoutParams lp = Ui.lp(this, 6);
        row.setLayoutParams(lp);
        return row;
    }

    private void newEvent(int day) {
        if (!EventRepo.canWrite(this)) {
            Toast.makeText(this, "カレンダーに書く許可がありません", Toast.LENGTH_LONG).show();
            Store.sp(this).edit().putBoolean("asked_perm", false).apply();
            askPermissions();
            return;
        }
        startActivity(new Intent(this, EventEditActivity.class).putExtra(EventEditActivity.EXTRA_DAY, day));
    }

    private void pickDate() {
        int[] d = Koyomi.ymd(selected);
        new DatePickerDialog(this, (v, y, m, dd) -> {
            selected = Koyomi.dayNo(y, m + 1, dd);
            year = y; month = m + 1;
            refresh();
        }, d[0], d[1] - 1, d[2]).show();
    }

    // ───────── MonthView から ─────────
    @Override
    public void onDayTap(int dayNo) {
        if (dayNo == selected) { newEventIfEmpty(dayNo); return; }
        selected = dayNo;
        int[] d = Koyomi.ymd(dayNo);
        if (d[1] != month) { year = d[0]; month = d[1]; refresh(); return; }
        mv.setSelected(dayNo);
        showDay();
    }

    /** 選んである日をもう一度押したら、予定を足す画面へ */
    private void newEventIfEmpty(int dayNo) { newEvent(dayNo); }

    @Override
    public void onDayLongPress(int dayNo) {
        selected = dayNo;
        mv.setSelected(dayNo);
        showDay();
        final boolean off = Store.offDays(this).contains(dayNo);
        final List<Alarm> ringing = new ArrayList<>();
        Set<Integer> offs = Store.offDays(this);
        for (Alarm a : Store.alarms(this)) if (a.enabled && a.days != 0 && a.skipReason(dayNo, offs) == null) ringing.add(a);
        List<String> items = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        items.add("予定を足す");
        acts.add(() -> newEvent(dayNo));
        if (off) {
            String lb = Store.offLabel(this, dayNo);
            items.add("「" + lb + "」の印を消す");
            acts.add(() -> { Store.setOffDay(this, dayNo, false); offChanged("休みの印を消しました"); });
        } else {
            items.add("休みにする（有給・会社の休みなど）");
            acts.add(() -> chooseOffKind(dayNo));
        }
        // 前もって「この日だけ」のアラームを仕掛ける（土曜に用事がある日など。同じ日に何個でも作れる）
        if (dayNo >= EventRepo.today()) {
            items.add("この日だけのアラームを作る");
            acts.add(() -> startActivity(new Intent(this, AlarmEditActivity.class).putExtra(AlarmEditActivity.EXTRA_DAY, dayNo)));
        }
        items.add("休みをまとめて登録する（年末年始・GW など）");
        acts.add(() -> startActivity(new Intent(this, OffDaysActivity.class).putExtra(OffDaysActivity.EXTRA_DAY, dayNo)));
        if (!ringing.isEmpty()) {
            items.add("この日だけアラームを休む（" + ringing.size() + "件）");
            acts.add(() -> {
                for (Alarm a : ringing) { a.skipOnce = dayNo; Store.putAlarm(this, a); }
                AlarmScheduler.rescheduleAll(this);
                Toast.makeText(this, Ui.md(dayNo) + "はアラームを鳴らしません", Toast.LENGTH_LONG).show();
            });
        }
        new AlertDialog.Builder(this)
                .setTitle(Ui.md(dayNo))
                .setItems(items.toArray(new String[0]), (dlg, which) -> acts.get(which).run())
                .show();
    }

    /** 休みの種類を選んで、その日を休みにする */
    private void chooseOffKind(int dayNo) {
        List<String> kinds = Store.offKinds(this);
        new AlertDialog.Builder(this).setTitle(Ui.md(dayNo) + "の休みの種類")
                .setItems(kinds.toArray(new String[0]), (d, w) -> {
                    Store.setOffDays(this, Collections.singletonList(dayNo), true, kinds.get(w));
                    offChanged(Ui.md(dayNo) + "を「" + kinds.get(w) + "」にしました。この日はアラームが鳴りません（アラームの設定で変えられます）");
                }).show();
    }

    private void offChanged(String msg) {
        AlarmScheduler.rescheduleAll(this);
        MonthWidget.updateAll(this);
        TodayWidget.updateAll(this);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        refresh();
    }

    @Override
    public void onSwipe(int dir) {
        month += dir;
        if (month > 12) { month = 1; year++; }
        if (month < 1) { month = 12; year--; }
        // 選んでいる日も同じ日付の月へ動かす（無い日は月末）
        int[] s = Koyomi.ymd(selected);
        int last = Koyomi.ymd(Koyomi.dayNo(month == 12 ? year + 1 : year, month == 12 ? 1 : month + 1, 1) - 1)[2];
        selected = Koyomi.dayNo(year, month, Math.min(s[2], last));
        refresh();
    }
}
