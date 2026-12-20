package jp.nippo.koyomi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.util.Set;

/** アラーム1つの設定。下に「これから2週間で鳴る日・休む日」を出して、設定の結果がすぐわかるようにする */
public class AlarmEditActivity extends Activity {
    static final String EXTRA_ID = "id";
    /** カレンダーから「この日だけのアラーム」を作るとき、その日（日の番号） */
    static final String EXTRA_DAY = "day";
    static final int PICK_SOUND = 11;

    static final int[] SNOOZE = {1, 3, 5, 10, 15, 20, 30};
    static final int[] SNOOZE_MAX = {0, 1, 2, 3, 5, 10};
    static final String[] SNOOZE_MAX_T = {"何回でも", "1回まで", "2回まで", "3回まで", "5回まで", "10回まで"};
    static final int[] RING = {1, 3, 5, 10, 15, 30};
    static final int[] RAMP = {0, 10, 30, 60};
    static final String[] RAMP_T = {"最初から決めた音量", "10秒で大きくする", "30秒で大きくする", "1分で大きくする"};

    private Alarm a;
    private boolean isNew;
    private TimePicker tp;
    private final TextView[] dayBtn = new TextView[7];
    private Switch swHol, swOff, swNY, swVib;
    private EditText label;
    private Spinner spSnz, spSnzMax, spRing, spRamp;
    private SeekBar vol;
    private TextView soundBtn, dateBtn;
    private LinearLayout preview;

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        int id = getIntent().getIntExtra(EXTRA_ID, -1);
        a = id >= 0 ? Store.alarm(this, id) : null;
        isNew = a == null;
        if (isNew) {
            a = new Alarm(); a.id = Store.newAlarmId(this);
            int day = getIntent().getIntExtra(EXTRA_DAY, 0);
            if (day > 0) { a.days = 0; a.date = day; }   // 日付を決めた1回だけ
        }
        if (b != null) { try { a = Alarm.fromJson(new org.json.JSONObject(b.getString("a"))); } catch (Exception ignore) { } }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.bar(this, isNew ? "アラームを作る" : "アラームを直す");
        if (!isNew) {
            TextView del = Ui.barButton(this, "消す");
            del.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage("このアラームを消しますか？")
                    .setPositiveButton("消す", (d, w) -> {
                        AlarmScheduler.cancel(this, a.id);
                        AlarmScheduler.cancelSnooze(this, a.id);
                        Store.removeAlarm(this, a.id);
                        AlarmScheduler.rescheduleAll(this);
                        finish();
                    }).setNegativeButton("やめる", null).show());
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
        f.setPadding(p, 0, p, p * 3);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        tp = new TimePicker(this);
        tp.setIs24HourView(true);
        if (Build.VERSION.SDK_INT >= 23) { tp.setHour(a.hour); tp.setMinute(a.minute); }
        tp.setOnTimeChangedListener((v, h, m) -> { a.hour = h; a.minute = m; updatePreview(); });
        f.addView(tp, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 曜日
        f.addView(head("鳴らす曜日"));
        LinearLayout days = new LinearLayout(this);
        days.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 7; i++) {
            final int w = i;
            TextView t = Ui.bold(this, Ui.WD[i], 17, Color.WHITE);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(Ui.dp(this, 46));
            t.setOnClickListener(v -> { a.days ^= (1 << w); a.date = 0; paintDays(); updatePreview(); });
            dayBtn[i] = t;
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1);
            l.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            days.addView(t, l);
        }
        f.addView(days);
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        String[] pn = {"月〜金", "毎日", "土・日", "1回だけ"};
        int[] pv = {0b0111110, 0b1111111, 0b1000001, 0};
        for (int i = 0; i < pn.length; i++) {
            final int v0 = pv[i];
            TextView t = Ui.button(this, pn[i], Color.WHITE, Ui.PRIMARY);
            t.setTextSize(14);
            t.setOnClickListener(v -> { a.days = v0; a.date = 0; paintDays(); updatePreview(); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            l.setMargins(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), 0);
            presets.addView(t, l);
        }
        f.addView(presets);
        // 日付を決めて1回だけ（前もって「〇日の土曜は用事があるから早起き」などを仕掛けておける）
        dateBtn = Ui.button(this, "", Color.WHITE, Ui.PRIMARY);
        dateBtn.setTextSize(15);
        dateBtn.setOnClickListener(v -> pickDate());
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dl.setMargins(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), 0);
        f.addView(dateBtn, dl);

        // 休む日
        f.addView(head("鳴らさない日"));
        swHol = sw("祝日は鳴らさない（振替休日・国民の休日も）", a.skipHoliday, f);
        swOff = sw("自分の休みの日は鳴らさない（カレンダーで日付を長押しして印を付けた日）", a.skipOffDay, f);
        swNY = sw("年末年始（12/29〜1/3）は鳴らさない", a.skipNewYear, f);

        f.addView(head("名前（なくてもよい）"));
        label = new EditText(this);
        label.setHint("例：仕事、早番");
        label.setText(a.label);
        label.setSingleLine(true);
        f.addView(label);

        // 音
        f.addView(head("音"));
        soundBtn = Ui.button(this, "", Color.WHITE, MonthView.INK);
        soundBtn.setOnClickListener(v -> pickSound());
        f.addView(soundBtn);
        paintSound();
        f.addView(Ui.text(this, "音量", 14, Ui.SUB), Ui.lp(this, 10));
        vol = new SeekBar(this);
        vol.setMax(100);
        vol.setProgress(a.volume);
        vol.setMinimumHeight(Ui.dp(this, 40));
        f.addView(vol);
        spRamp = spinner(RAMP_T, idx(RAMP, a.rampSec, 2));
        f.addView(spRamp);
        swVib = sw("バイブレーションも", a.vibrate, f);
        f.addView(Ui.text(this, "鳴り続ける長さ（止めなかったら自動で止まる）", 14, Ui.SUB), Ui.lp(this, 10));
        String[] ringT = new String[RING.length];
        for (int i = 0; i < RING.length; i++) ringT[i] = RING[i] + "分";
        spRing = spinner(ringT, idx(RING, a.ringMin, 3));
        f.addView(spRing);

        // スヌーズ
        f.addView(head("スヌーズ"));
        String[] snzT = new String[SNOOZE.length];
        for (int i = 0; i < SNOOZE.length; i++) snzT[i] = SNOOZE[i] + "分後にもう一度";
        spSnz = spinner(snzT, idx(SNOOZE, a.snoozeMin, 2));
        f.addView(spSnz);
        spSnzMax = spinner(SNOOZE_MAX_T, idx(SNOOZE_MAX, a.snoozeMax, 3));
        f.addView(spSnzMax);

        TextView test = Ui.button(this, "▶ 試しに鳴らす（今すぐ）", Color.WHITE, Ui.PRIMARY);
        test.setOnClickListener(v -> testRing());
        f.addView(test, Ui.lp(this, 18));

        f.addView(head("これから2週間（この設定で）"));
        preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.VERTICAL);
        f.addView(preview);

        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
        paintDays();
        updatePreview();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        collect();
        try { out.putString("a", a.toJson().toString()); } catch (Exception ignore) { }
    }

    private TextView head(String s) {
        TextView t = Ui.bold(this, s, 15, Ui.PRIMARY);
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 4));
        return t;
    }

    private Switch sw(String s, boolean on, LinearLayout f) {
        Switch w = new Switch(this);
        w.setText(s);
        w.setTextSize(16);
        w.setChecked(on);
        w.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        w.setOnCheckedChangeListener((CompoundButton v, boolean c) -> { collect(); updatePreview(); });
        f.addView(w);
        return w;
    }

    private Spinner spinner(String[] items, int sel) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        s.setSelection(sel);
        s.setMinimumHeight(Ui.dp(this, 48));
        return s;
    }

    static int idx(int[] arr, int v, int def) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return def;
    }

    private void paintDays() {
        for (int i = 0; i < 7; i++) {
            boolean on = (a.days & (1 << i)) != 0;
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            int c = i == 0 ? MonthView.RED : i == 6 ? MonthView.BLUE : Ui.PRIMARY;
            if (on) g.setColor(c); else { g.setColor(Color.WHITE); g.setStroke(Ui.dp(this, 1), 0xFFBDBDBD); }
            dayBtn[i].setBackground(g);
            dayBtn[i].setTextColor(on ? Color.WHITE : c);
        }
        boolean rep = a.days != 0;
        if (swHol != null) { swHol.setEnabled(rep); swOff.setEnabled(rep); swNY.setEnabled(rep); }
        if (dateBtn != null) {
            boolean on = !rep && a.date != 0;
            dateBtn.setText(on ? "📅 " + Ui.md(a.date) + "だけ鳴らす（押すと日付を変える）" : "📅 日付を決めて1回だけ鳴らす");
            GradientDrawable g = new GradientDrawable();
            g.setColor(on ? Ui.PRIMARY : Color.WHITE); g.setCornerRadius(Ui.dp(this, 10));
            if (!on) g.setStroke(Ui.dp(this, 1), 0xFFBDBDBD);
            dateBtn.setBackground(g);
            dateBtn.setTextColor(on ? Color.WHITE : Ui.PRIMARY);
        }
    }

    private void paintSound() {
        String name = "スマホのアラーム音";
        if (!a.sound.isEmpty()) {
            try {
                Ringtone r = RingtoneManager.getRingtone(this, Uri.parse(a.sound));
                if (r != null) name = r.getTitle(this);
            } catch (Exception ignore) { }
        }
        soundBtn.setText("♪ " + name);
    }

    private void pickSound() {
        Intent i = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "アラームの音")
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, a.sound.isEmpty() ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) : Uri.parse(a.sound));
        try { startActivityForResult(i, PICK_SOUND); }
        catch (Exception e) { Toast.makeText(this, "音を選ぶ画面を開けませんでした", Toast.LENGTH_LONG).show(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_SOUND && res == RESULT_OK && data != null) {
            Uri u = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            Uri def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            a.sound = (u == null || u.equals(def)) ? "" : u.toString();
            paintSound();
        }
    }

    /** 画面の値を a に入れる */
    private void collect() {
        if (tp == null) return;
        if (Build.VERSION.SDK_INT >= 23) { a.hour = tp.getHour(); a.minute = tp.getMinute(); }
        a.skipHoliday = swHol.isChecked();
        a.skipOffDay = swOff.isChecked();
        a.skipNewYear = swNY.isChecked();
        a.vibrate = swVib.isChecked();
        a.label = label.getText().toString().trim();
        a.volume = Math.max(5, vol.getProgress());
        a.rampSec = RAMP[Math.max(0, spRamp.getSelectedItemPosition())];
        a.ringMin = RING[Math.max(0, spRing.getSelectedItemPosition())];
        a.snoozeMin = SNOOZE[Math.max(0, spSnz.getSelectedItemPosition())];
        a.snoozeMax = SNOOZE_MAX[Math.max(0, spSnzMax.getSelectedItemPosition())];
    }

    /** 日付を選ぶ（今日より前は選べない） */
    private void pickDate() {
        int base = a.date != 0 ? a.date : EventRepo.today() + 1;
        int[] ymd = Koyomi.ymd(base);
        android.app.DatePickerDialog dp = new android.app.DatePickerDialog(this, (v, y, m, d) -> {
            a.days = 0; a.date = Koyomi.dayNo(y, m + 1, d);
            paintDays(); updatePreview();
        }, ymd[0], ymd[1] - 1, ymd[2]);
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0); c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0);
        dp.getDatePicker().setMinDate(c.getTimeInMillis());
        dp.show();
    }

    private void updatePreview() {
        if (preview == null || swHol == null) return;
        preview.removeAllViews();
        Set<Integer> off = Store.offDays(this);
        int t = EventRepo.today();
        long now = System.currentTimeMillis();
        long next = a.nextFire(now, off);
        int nextDay = next > 0 ? EventRepo.localDay(next) : -1;
        if (a.days == 0) {
            if (a.date != 0 && next <= 0) preview.addView(Ui.bold(this, Ui.md(a.date) + " " + Ui.hm(a.hour, a.minute) + " はもう過ぎています。日付か時刻を変えてください", 16, MonthView.RED));
            else preview.addView(Ui.bold(this, next > 0 ? (a.date != 0 ? "日付を決めた1回だけ：" : "1回だけ：") + Ui.md(nextDay) + " " + Ui.hm(a.hour, a.minute) + " に鳴ります" : "", 16, MonthView.INK));
            if (a.date != 0) preview.addView(Ui.text(this, "祝日や自分の休みの日でも鳴ります。鳴ったあとは自動で切れます。同じ日に何回も鳴らしたいときは、時刻を変えてもう1つ作ってください。", 14, Ui.SUB));
            return;
        }
        for (int d = t; d < t + 14; d++) {
            String r = a.skipReason(d, off);
            if ("自分の休み".equals(r)) r = Store.offLabel(this, d);
            boolean ring = r == null;
            if (d == t && ring) {
                // 今日の時刻を過ぎていれば今日は鳴らない
                java.util.Calendar c = java.util.Calendar.getInstance();
                if (c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE) >= a.hour * 60 + a.minute) { ring = false; r = "時刻を過ぎた"; }
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            TextView dt = Ui.text(this, Ui.shortMd(d), 15, Ui.dayColor(d));
            row.addView(dt, new LinearLayout.LayoutParams(Ui.dp(this, 96), LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView st;
            if (ring) st = Ui.bold(this, "🔔 " + Ui.hm(a.hour, a.minute) + " に鳴る" + (d == nextDay ? "（次）" : ""), 15, MonthView.INK);
            else if ("曜日".equals(r)) st = Ui.text(this, "－", 15, 0xFFBDBDBD);
            else st = Ui.text(this, "お休み（" + r + "）", 15, MonthView.RED);
            row.addView(st);
            preview.addView(row);
        }
    }

    private void save() {
        collect();
        if (a.days == 0) a.skipOnce = 0; else a.date = 0;
        a.enabled = true;
        AlarmScheduler.cancelSnooze(this, a.id);
        Store.putAlarm(this, a);
        AlarmScheduler.rescheduleAll(this);
        long now = System.currentTimeMillis();
        long at = a.nextFire(now, Store.offDays(this));
        if (at > 0) Toast.makeText(this, Ui.shortMd(EventRepo.localDay(at)) + " " + Ui.hm(at) + " に鳴ります（" + AlarmListActivity.untilText(at - now) + "）", Toast.LENGTH_LONG).show();
        else Toast.makeText(this, "保存しました（鳴る日がありません）", Toast.LENGTH_LONG).show();
        finish();
    }

    /** 今の設定（保存前でも）の音で、すぐ鳴らしてみる（保存はしない。スヌーズは無し、1分で止まる） */
    private void testRing() {
        collect();
        Alarm t = Alarm.fromJson(safeJson(a));
        t.label = "試し：" + (a.label.isEmpty() ? "アラーム" : a.label);
        t.ringMin = 1;
        Intent s = new Intent(this, RingService.class).putExtra(RingService.EXTRA_TEST, safeJson(t).toString());
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
    }

    static org.json.JSONObject safeJson(Alarm a) {
        try { return a.toJson(); } catch (Exception e) { return new org.json.JSONObject(); }
    }
}
