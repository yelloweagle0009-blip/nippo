package jp.nippo.koyomi;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Set;

/** アラームの一覧。オン／オフ、次に鳴る日、次に休む日（祝日など）が一目でわかる */
public class AlarmListActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.bar(this, "アラーム");
        TextView add = Ui.barButton(this, "＋ 足す");
        add.setOnClickListener(v -> startActivity(new Intent(this, AlarmEditActivity.class)));
        bar.addView(add);
        root.addView(bar);
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 12);
        list.setPadding(p, p / 2, p, p * 3);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
    }

    @Override protected void onResume() { super.onResume(); AlarmScheduler.rescheduleAll(this); show(); }

    private void show() {
        list.removeAllViews();
        warnings();
        TextView offBtn = Ui.button(this, "仕事の休みを登録する（有給・年末年始・GW など）", Color.WHITE, Ui.PRIMARY);
        offBtn.setTextSize(14);
        offBtn.setOnClickListener(v -> startActivity(new Intent(this, OffDaysActivity.class)));
        list.addView(offBtn, Ui.lp(this, 8));
        List<Alarm> alarms = Store.alarms(this);
        if (alarms.isEmpty()) {
            TextView t = Ui.text(this, "アラームはまだありません。\n右上の「＋ 足す」で作れます。\n\nはじめから「祝日は鳴らさない」「自分の休みの日は鳴らさない」になっています。", 16, Ui.SUB);
            t.setPadding(Ui.dp(this, 8), Ui.dp(this, 24), Ui.dp(this, 8), 0);
            list.addView(t);
            return;
        }
        Set<Integer> off = Store.offDays(this);
        for (Alarm a : alarms) list.addView(card(a, off));
    }

    private void warnings() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (!nm.areNotificationsEnabled()) {
            warn("通知が止められています。アラームの画面が出ないことがあります（押して許可する）", v -> {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                startActivity(i);
            });
        }
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            warn("画面が消えている時に、止めるボタンの画面を出す許可がありません（押して許可する）", v -> {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
            });
        }
        if (!AlarmScheduler.canExact(this)) {
            warn("時刻どおりに鳴らす許可がありません（押して許可する）", v -> {
                try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { Toast.makeText(this, "設定を開けませんでした", Toast.LENGTH_LONG).show(); }
            });
        }
    }

    private void warn(String s, View.OnClickListener l) {
        TextView t = Ui.bold(this, "⚠ " + s, 15, 0xFFB71C1C);
        t.setBackgroundColor(0xFFFFEBEE);
        int p = Ui.dp(this, 12);
        t.setPadding(p, p, p, p);
        t.setOnClickListener(l);
        list.addView(t, Ui.lp(this, 8));
    }

    private View card(Alarm a, Set<Integer> off) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 14);
        c.setPadding(p, Ui.dp(this, 10), p, Ui.dp(this, 12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(Ui.dp(this, 14));
        g.setStroke(Ui.dp(this, 1), 0xFFE0E0E0);
        c.setBackground(g);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView time = Ui.bold(this, Ui.hm(a.hour, a.minute), 42, a.enabled ? MonthView.INK : 0xFFBDBDBD);
        top.addView(time, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Switch sw = new Switch(this);
        sw.setChecked(a.enabled);
        sw.setScaleX(1.25f);
        sw.setScaleY(1.25f);
        sw.setOnCheckedChangeListener((v, on) -> {
            a.enabled = on;
            if (!on) AlarmScheduler.cancelSnooze(this, a.id);
            Store.putAlarm(this, a);
            AlarmScheduler.rescheduleAll(this);
            if (on) toastNext(a);
            show();
        });
        top.addView(sw);
        c.addView(top);

        String line = a.daysText();
        if (!a.label.isEmpty()) line = a.label + "　" + line;
        c.addView(Ui.text(this, line, 16, Ui.SUB));
        StringBuilder rules = new StringBuilder();
        if (a.days != 0) {
            if (a.skipHoliday) rules.append("祝日は休み");
            if (a.skipOffDay) rules.append(rules.length() > 0 ? "・" : "").append("自分の休みは休み");
            if (a.skipNewYear) rules.append(rules.length() > 0 ? "・" : "").append("年末年始は休み");
            if (rules.length() > 0) c.addView(Ui.text(this, rules.toString(), 13, Ui.PRIMARY));
        }

        if (a.enabled) {
            long now = System.currentTimeMillis();
            long snz = AlarmScheduler.snoozeAt(this, a.id);
            if (snz > now) c.addView(Ui.bold(this, "スヌーズ中：" + Ui.hm(snz) + " にもう一度鳴ります", 14, 0xFFE65100));
            long at = a.nextFire(now, off);
            if (at > 0) {
                int d = EventRepo.localDay(at);
                c.addView(Ui.bold(this, "次は " + Ui.shortMd(d) + " " + Ui.hm(at) + "（" + untilText(at - now) + "）", 15, MonthView.INK), Ui.lp(this, 6));
            } else c.addView(Ui.text(this, "鳴る日がありません", 15, MonthView.RED), Ui.lp(this, 6));
            // これから2週間で、本当なら鳴る曜日なのに休む日
            String skip = nextSkip(a, off, Store.offLabels(this));
            if (skip != null) c.addView(Ui.text(this, skip, 14, MonthView.RED));
        }

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        if (a.enabled && a.days != 0) {
            final int nextDay = a.nextFire(System.currentTimeMillis(), off) > 0 ? EventRepo.localDay(a.nextFire(System.currentTimeMillis(), off)) : 0;
            boolean skipping = a.skipOnce != 0 && a.skipOnce >= EventRepo.today();
            TextView once = Ui.button(this, skipping ? Ui.shortMd(a.skipOnce) + "の休みをやめる" : "次の1回だけ休む", Color.WHITE, skipping ? MonthView.RED : Ui.PRIMARY);
            once.setTextSize(14);
            once.setOnClickListener(v -> {
                if (skipping) a.skipOnce = 0; else if (nextDay != 0) a.skipOnce = nextDay;
                Store.putAlarm(this, a);
                AlarmScheduler.rescheduleAll(this);
                if (!skipping && nextDay != 0) Toast.makeText(this, Ui.md(nextDay) + "は鳴らしません", Toast.LENGTH_LONG).show();
                show();
            });
            btns.addView(once, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        c.addView(btns, Ui.lp(this, 8));
        c.setOnClickListener(v -> startActivity(new Intent(this, AlarmEditActivity.class).putExtra(AlarmEditActivity.EXTRA_ID, a.id)));
        LinearLayout.LayoutParams lp = Ui.lp(this, 10);
        c.setLayoutParams(lp);
        return c;
    }

    /** 次の2週間で休む日（曜日は鳴る日なのに祝日などで鳴らさない日）。無ければ null */
    static String nextSkip(Alarm a, Set<Integer> off, java.util.Map<Integer, String> labels) {
        if (a.days == 0) return null;
        int t = EventRepo.today();
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int d = t; d < t + 14 && n < 3; d++) {
            if ((a.days & (1 << Koyomi.weekday(d))) == 0) continue;
            String r = a.skipReason(d, off);
            if (r == null) continue;
            if ("自分の休み".equals(r) && labels.containsKey(d)) r = labels.get(d);
            if (d == t) {
                // 今日の時刻を過ぎていたら関係ないので出さない
                java.util.Calendar c = java.util.Calendar.getInstance();
                if (c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE) >= a.hour * 60 + a.minute) continue;
            }
            sb.append(sb.length() > 0 ? "、" : "お休み：").append(Ui.shortMd(d)).append(" ").append(r);
            n++;
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    static String untilText(long ms) {
        long m = (ms + 59_999) / 60_000;
        long h = m / 60;
        m %= 60;
        if (h >= 48) return (h / 24) + "日後";
        if (h == 0) return m + "分後";
        return h + "時間" + (m > 0 ? m + "分" : "") + "後";
    }

    private void toastNext(Alarm a) {
        long now = System.currentTimeMillis();
        long at = a.nextFire(now, Store.offDays(this));
        if (at > 0) Toast.makeText(this, Ui.shortMd(EventRepo.localDay(at)) + " " + Ui.hm(at) + " に鳴ります（" + untilText(at - now) + "）", Toast.LENGTH_LONG).show();
    }
}
