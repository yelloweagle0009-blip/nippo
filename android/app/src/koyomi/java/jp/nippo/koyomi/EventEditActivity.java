package jp.nippo.koyomi;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** 予定を足す／直す／消す。スマホのカレンダー（Google カレンダーと同期）に書く */
public class EventEditActivity extends Activity {
    static final String EXTRA_EVENT = "eventId", EXTRA_DAY = "day";

    static final int[] REMIND = {-1, 0, 5, 10, 15, 30, 60, 120, 1440};
    static final String[] REMIND_T = {"通知なし", "始まる時", "5分前", "10分前", "15分前", "30分前", "1時間前", "2時間前", "1日前"};
    static final String[] REPEAT = {"", "FREQ=DAILY", "FREQ=WEEKLY", "FREQ=MONTHLY", "FREQ=YEARLY"};
    static final String[] REPEAT_T = {"くり返さない", "毎日", "毎週", "毎月", "毎年"};

    private EventRepo.Ev ev;
    private EditText title, place, memo;
    private Switch allDay;
    private TextView sDate, sTime, eDate, eTime;
    private Spinner calSp, remSp, repSp;
    private List<EventRepo.Cal> cals = new ArrayList<>();
    private int startDay, endDay, sMin, eMin; // 時刻は0時からの分
    private String origRule = "";

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        long id = getIntent().getLongExtra(EXTRA_EVENT, 0);
        int day = getIntent().getIntExtra(EXTRA_DAY, EventRepo.today());
        if (id != 0) ev = EventRepo.load(this, id);
        boolean isNew = ev == null;
        if (isNew) {
            ev = new EventRepo.Ev();
            ev.title = "";
            Calendar now = Calendar.getInstance();
            int h = Math.min(22, now.get(Calendar.HOUR_OF_DAY) + 1);
            startDay = endDay = day;
            sMin = h * 60; eMin = sMin + 60;
        } else {
            startDay = ev.startDay; endDay = ev.endDay;
            if (ev.allDay) { sMin = 9 * 60; eMin = 10 * 60; }
            else { sMin = minOfDay(ev.begin); eMin = minOfDay(ev.end); endDay = EventRepo.localDay(ev.end); if (endDay < startDay) endDay = startDay; }
            origRule = ev.rrule == null ? "" : ev.rrule;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.bar(this, isNew ? "予定を足す" : "予定を直す");
        if (!isNew) {
            TextView del = Ui.barButton(this, "消す");
            del.setOnClickListener(v -> confirmDelete());
            bar.addView(del);
        }
        TextView save = Ui.barButton(this, "保存");
        save.setOnClickListener(v -> save());
        bar.addView(save);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        f.setPadding(p, p / 2, p, p * 2);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        title = edit("題名（例：通院、〇〇さんと食事）", ev.title, false);
        f.addView(title, Ui.lp(this, 8));

        allDay = new Switch(this);
        allDay.setText("終日");
        allDay.setTextSize(17);
        allDay.setChecked(!isNew && ev.allDay);
        allDay.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        allDay.setOnCheckedChangeListener((v, on) -> updateTimes());
        f.addView(allDay, Ui.lp(this, 12));

        f.addView(Ui.text(this, "はじまり", 13, Ui.SUB), Ui.lp(this, 10));
        LinearLayout r1 = row();
        sDate = Ui.button(this, "", Color.WHITE, MonthView.INK);
        sTime = Ui.button(this, "", Color.WHITE, MonthView.INK);
        r1.addView(sDate, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3));
        r1.addView(sTime, weightLp(2));
        f.addView(r1);
        f.addView(Ui.text(this, "おわり", 13, Ui.SUB), Ui.lp(this, 10));
        LinearLayout r2 = row();
        eDate = Ui.button(this, "", Color.WHITE, MonthView.INK);
        eTime = Ui.button(this, "", Color.WHITE, MonthView.INK);
        r2.addView(eDate, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3));
        r2.addView(eTime, weightLp(2));
        f.addView(r2);

        sDate.setOnClickListener(v -> pickDay(true));
        eDate.setOnClickListener(v -> pickDay(false));
        sTime.setOnClickListener(v -> pickTime(true));
        eTime.setOnClickListener(v -> pickTime(false));

        f.addView(Ui.text(this, "くり返し", 13, Ui.SUB), Ui.lp(this, 14));
        int ri = 0;
        for (int i = 1; i < REPEAT.length; i++) if (origRule.startsWith(REPEAT[i])) ri = i;
        String[] rt = REPEAT_T;
        if (!origRule.isEmpty() && ri == 0) {
            // この画面で選べない決まり（例：1時間ごと）→「今の決まりのまま」を足して選んでおく
            rt = java.util.Arrays.copyOf(REPEAT_T, REPEAT_T.length + 1);
            rt[REPEAT_T.length] = "今の決まりのまま";
            ri = REPEAT_T.length;
        }
        repSp = spinner(rt);
        repSp.setSelection(ri);
        f.addView(repSp);
        if (!origRule.isEmpty() && (ri >= REPEAT.length || !origRule.equals(REPEAT[ri]))) {
            f.addView(Ui.text(this, "（細かいくり返しの決まり「" + origRule + "」が付いています。ここで変えなければそのまま残します）", 12, Ui.SUB));
        }
        if (!origRule.isEmpty())
            f.addView(Ui.text(this, "くり返しの予定です。保存・消すは、くり返し全部に効きます", 13, MonthView.RED), Ui.lp(this, 4));

        f.addView(Ui.text(this, "通知", 13, Ui.SUB), Ui.lp(this, 14));
        remSp = spinner(REMIND_T);
        int rem = isNew ? 10 : EventRepo.reminderOf(this, ev.eventId);
        int remIdx = 0;
        for (int i = 0; i < REMIND.length; i++) if (REMIND[i] == rem) remIdx = i;
        remSp.setSelection(remIdx);
        f.addView(remSp);

        f.addView(Ui.text(this, "カレンダー", 13, Ui.SUB), Ui.lp(this, 14));
        for (EventRepo.Cal c : EventRepo.calendars(this)) if (c.writable) cals.add(c);
        List<String> names = new ArrayList<>();
        int ci = 0;
        long want = isNew ? Store.writeCalendar(this) : ev.calendarId;
        for (int i = 0; i < cals.size(); i++) {
            EventRepo.Cal c = cals.get(i);
            names.add(c.name + (c.account != null && !c.account.equals(c.name) ? "（" + c.account + "）" : ""));
            if (c.id == want) ci = i;
        }
        if (cals.isEmpty()) names.add("書き込めるカレンダーがありません");
        calSp = spinner(names.toArray(new String[0]));
        calSp.setSelection(ci);
        f.addView(calSp);

        place = edit("場所", ev.location, false);
        f.addView(place, Ui.lp(this, 14));
        memo = edit("メモ", ev.description, true);
        f.addView(memo, Ui.lp(this, 10));

        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
        updateTimes();
        if (isNew) title.requestFocus();
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private LinearLayout.LayoutParams weightLp(int w) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w);
        l.leftMargin = Ui.dp(this, 8);
        return l;
    }

    private EditText edit(String hint, String v, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(v == null ? "" : v);
        e.setTextSize(17);
        e.setInputType(InputType.TYPE_CLASS_TEXT | (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (multi) e.setMinLines(3);
        return e;
    }

    private Spinner spinner(String[] items) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setMinimumHeight(Ui.dp(this, 48));
        return s;
    }

    static int minOfDay(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    private void updateTimes() {
        boolean ad = allDay.isChecked();
        sDate.setText(Ui.ymdText(startDay));
        eDate.setText(Ui.ymdText(endDay));
        sDate.setTextColor(Ui.dayColor(startDay));
        eDate.setTextColor(Ui.dayColor(endDay));
        sTime.setText(Ui.hm(sMin / 60, sMin % 60));
        eTime.setText(Ui.hm(eMin / 60, eMin % 60));
        sTime.setVisibility(ad ? android.view.View.GONE : android.view.View.VISIBLE);
        eTime.setVisibility(ad ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    private void pickDay(boolean start) {
        int[] d = Koyomi.ymd(start ? startDay : endDay);
        new DatePickerDialog(this, (v, y, m, dd) -> {
            int n = Koyomi.dayNo(y, m + 1, dd);
            if (start) { int len = endDay - startDay; startDay = n; endDay = n + len; }
            else { endDay = Math.max(startDay, n); }
            updateTimes();
        }, d[0], d[1] - 1, d[2]).show();
    }

    private void pickTime(boolean start) {
        int m = start ? sMin : eMin;
        new TimePickerDialog(this, (v, h, mi) -> {
            int t = h * 60 + mi;
            if (start) {
                int len = (endDay - startDay) * 1440 + eMin - sMin;
                sMin = t;
                long e = (long) startDay * 1440 + sMin + Math.max(0, len);
                endDay = (int) (e / 1440); eMin = (int) (e % 1440);
            } else {
                eMin = t;
                if (endDay == startDay && eMin <= sMin) endDay = startDay + 1; // 0時をまたぐ
            }
            updateTimes();
        }, m / 60, m % 60, true).show();
    }

    private void save() {
        String t = title.getText().toString().trim();
        if (t.isEmpty()) { title.setError("題名を入れてください"); return; }
        if (cals.isEmpty()) { Toast.makeText(this, "書き込めるカレンダーがありません（Google アカウントのカレンダーを同期してください）", Toast.LENGTH_LONG).show(); return; }
        EventRepo.Cal cal = cals.get(Math.max(0, calSp.getSelectedItemPosition()));
        ev.title = t;
        ev.location = place.getText().toString().trim();
        ev.description = memo.getText().toString();
        ev.allDay = allDay.isChecked();
        ev.calendarId = cal.id;
        ev.startDay = startDay;
        ev.endDay = endDay;
        if (!ev.allDay) {
            ev.begin = EventRepo.startOfDay(startDay) + sMin * 60_000L;
            ev.end = EventRepo.startOfDay(endDay) + eMin * 60_000L;
            if (ev.end <= ev.begin) { Toast.makeText(this, "おわりが、はじまりより前になっています", Toast.LENGTH_LONG).show(); return; }
        }
        int ri = repSp.getSelectedItemPosition();
        if (ri >= REPEAT.length) ev.rrule = origRule;
        else if (ri == 0) ev.rrule = "";
        else if (origRule.startsWith(REPEAT[ri])) ev.rrule = origRule;  // 細かい決まりはそのまま
        else ev.rrule = REPEAT[ri];
        int rem = REMIND[Math.max(0, remSp.getSelectedItemPosition())];
        long id = EventRepo.save(this, ev, rem);
        if (id < 0) { Toast.makeText(this, "保存できませんでした", Toast.LENGTH_LONG).show(); return; }
        Store.setWriteCalendar(this, cal.id);
        MonthWidget.updateAll(this);
        TodayWidget.updateAll(this);
        Toast.makeText(this, "保存しました", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void confirmDelete() {
        String msg = origRule.isEmpty() ? "「" + ev.title + "」を消しますか？" : "くり返しの予定「" + ev.title + "」を、くり返し全部まとめて消しますか？";
        new AlertDialog.Builder(this).setMessage(msg + "\n（Google カレンダーからも消えます）")
                .setPositiveButton("消す", (d, w) -> {
                    if (EventRepo.delete(this, ev.eventId)) {
                        MonthWidget.updateAll(this);
                        TodayWidget.updateAll(this);
                        Toast.makeText(this, "消しました", Toast.LENGTH_SHORT).show();
                        finish();
                    } else Toast.makeText(this, "消せませんでした", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("やめる", null).show();
    }
}
