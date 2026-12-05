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
    private LinearLayout dayList;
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
        TextView prev = Ui.barButton(this, "◀");
        prev.setOnClickListener(v -> onSwipe(-1));
        title = Ui.bold(this, "", 21, Color.WHITE);
        title.setGravity(Gravity.CENTER);
        title.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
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
        root.addView(bar);

        mv = new MonthView(this);
        mv.setListener(this);
        root.addView(mv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 64));

        // 下：選んだ日の情報と予定
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFFF5F5F5);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 4));
        LinearLayout heads = new LinearLayout(this);
        heads.setOrientation(LinearLayout.VERTICAL);
        dayHead = Ui.bold(this, "", 19, Ui.SUB);
        daySub = Ui.text(this, "", 14, Ui.SUB);
        heads.addView(dayHead);
        heads.addView(daySub);
        head.addView(heads, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        // 長押しを知らなくても使えるように、同じ選択肢を釦でも出す
        TextView menu = Ui.button(this, "休み・アラーム", Color.WHITE, Ui.PRIMARY);
        menu.setTextSize(14);
        menu.setOnClickListener(v -> onDayLongPress(selected));
        head.addView(menu);
        TextView add = Ui.button(this, "＋予定", Ui.PRIMARY, Color.WHITE);
        add.setOnClickListener(v -> newEvent(selected));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        al.leftMargin = Ui.dp(this, 6);
        head.addView(add, al);
        panel.addView(head);
        ScrollView sv = new ScrollView(this);
        dayList = new LinearLayout(this);
        dayList.setOrientation(LinearLayout.VERTICAL);
        dayList.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 10));
        sv.addView(dayList);
        panel.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(panel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 36));
        setContentView(root);

        selected = getIntent().getIntExtra(EXTRA_DAY, EventRepo.today());
        int[] d = Koyomi.ymd(selected);
        year = d[0]; month = d[1];
        askPermissions();
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        if (in.hasExtra(EXTRA_DAY)) {
            selected = in.getIntExtra(EXTRA_DAY, EventRepo.today());
            int[] d = Koyomi.ymd(selected);
            year = d[0]; month = d[1];
            refresh();
        }
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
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
        title.setText(year + "年" + month + "月");
        mv.setMonth(year, month, Store.mondayFirst(this), Store.rokuyoMode(this), Store.showLunar(this), Store.textSize(this));
        mv.setSelected(selected);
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
        dayHead.setText(Ui.md(d));
        dayHead.setTextColor(Ui.dayColor(d));
        StringBuilder sb = new StringBuilder();
        sb.append(Koyomi.ROKUYO[Koyomi.rokuyo(d)]).append("　").append(Ui.lunarText(d));
        String hol = Koyomi.holiday(d);
        if (hol != null) sb.insert(0, hol + "　");
        if (Store.offDays(this).contains(d)) sb.append("　［自分の休み］");
        daySub.setText(sb.toString());
        dayList.removeAllViews();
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
        items.add("予定を足す");
        items.add(off ? "「自分の休み」の印を消す" : "「自分の休み」にする（アラームを鳴らさない）");
        if (!ringing.isEmpty()) items.add("この日だけアラームを休む（" + ringing.size() + "件）");
        new AlertDialog.Builder(this)
                .setTitle(Ui.md(dayNo))
                .setItems(items.toArray(new String[0]), (dlg, which) -> {
                    if (which == 0) newEvent(dayNo);
                    else if (which == 1) {
                        Store.setOffDay(this, dayNo, !off);
                        AlarmScheduler.rescheduleAll(this);
                        MonthWidget.updateAll(this);
                        Toast.makeText(this, off ? "休みの印を消しました" : "休みにしました。この日はアラームが鳴りません（設定で変えられます）", Toast.LENGTH_LONG).show();
                        refresh();
                    } else {
                        for (Alarm a : ringing) { a.skipOnce = dayNo; Store.putAlarm(this, a); }
                        AlarmScheduler.rescheduleAll(this);
                        Toast.makeText(this, Ui.md(dayNo) + "はアラームを鳴らしません", Toast.LENGTH_LONG).show();
                    }
                }).show();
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
