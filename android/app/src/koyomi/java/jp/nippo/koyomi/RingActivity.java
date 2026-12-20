package jp.nippo.koyomi;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 鳴っている時の画面：大きな「止める」と「スヌーズ」。画面が消えていても、鍵がかかっていても出る */
public class RingActivity extends Activity {
    static final String ACTION_FINISH = "jp.nippo.koyomi.RING_FINISH";

    private final BroadcastReceiver fin = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { finish(); }
    };
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView clock;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (clock != null) clock.setText(Ui.hm(System.currentTimeMillis()));
            if (RingService.ringing == null) { finish(); return; }
            h.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(0xFF102027);
        getWindow().setNavigationBarColor(0xFF102027);

        Alarm a = RingService.ringing;
        if (a == null) { finish(); return; }
        Store.loadHolidays(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF102027);
        int p = Ui.dp(this, 24);
        root.setPadding(p, Ui.dp(this, 48), p, Ui.dp(this, 32));

        int d = EventRepo.today();
        String hol = Koyomi.holiday(d);
        TextView date = Ui.bold(this, Ui.md(d) + (hol != null ? "　" + hol : ""), 20, 0xFFB0BEC5);
        date.setGravity(Gravity.CENTER);
        root.addView(date);
        clock = Ui.bold(this, Ui.hm(System.currentTimeMillis()), 84, Color.WHITE);
        clock.setGravity(Gravity.CENTER);
        root.addView(clock);
        TextView lab = Ui.bold(this, a.label.isEmpty() ? "アラーム " + Ui.hm(a.hour, a.minute) : a.label, 24, 0xFFFFCC80);
        lab.setGravity(Gravity.CENTER);
        root.addView(lab);
        if (RingService.ringingSnooze > 0) {
            TextView n = Ui.text(this, "スヌーズ " + RingService.ringingSnooze + "回目", 16, 0xFFB0BEC5);
            n.setGravity(Gravity.CENTER);
            root.addView(n);
        }

        // 今日のお守りことば（起きてすぐ目に入るように）
        Kotoba.Word w = Kotoba.morning(d, Store.offDays(this).contains(d));
        android.util.Log.i("koyomi", "鳴る画面の言葉：" + w.line);
        TextView wl = Ui.bold(this, w.isQuote() ? "「" + w.line + "」" : w.line, 20, Color.WHITE);
        wl.setGravity(Gravity.CENTER);
        wl.setLineSpacing(0, 1.15f);
        wl.setPadding(0, Ui.dp(this, 28), 0, 0);
        root.addView(wl);
        if (w.isQuote()) {
            TextView cr = Ui.text(this, w.credit(), 14, 0xFFB0BEC5);
            cr.setGravity(Gravity.CENTER);
            root.addView(cr);
        }
        TextView wa = Ui.text(this, w.ask, 16, 0xFFCFD8DC);
        wa.setGravity(Gravity.CENTER);
        wa.setLineSpacing(0, 1.15f);
        wa.setPadding(0, Ui.dp(this, 8), 0, 0);
        if (!w.ask.isEmpty()) root.addView(wa);

        LinearLayout space = new LinearLayout(this);
        root.addView(space, new LinearLayout.LayoutParams(1, 0, 1));

        if (RingService.canSnooze()) {
            TextView snz = Ui.button(this, "スヌーズ（" + a.snoozeMin + "分後）", 0xFF37474F, Color.WHITE);
            snz.setTextSize(22);
            snz.setMinHeight(Ui.dp(this, 76));
            snz.setOnClickListener(v -> send(RingService.ACTION_SNOOZE));
            root.addView(snz, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        TextView stop = Ui.button(this, "止める", 0xFFE53935, Color.WHITE);
        stop.setTextSize(30);
        stop.setMinHeight(Ui.dp(this, 110));
        stop.setOnClickListener(v -> send(RingService.ACTION_STOP));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sl.topMargin = Ui.dp(this, 18);
        root.addView(stop, sl);
        setContentView(root);
        Ui.edge(this, 0xFF102027);

        IntentFilter f = new IntentFilter(ACTION_FINISH);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(fin, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(fin, f);
        h.post(tick);
    }

    private void send(String action) {
        startService(new Intent(this, RingService.class).setAction(action));
        // 止めたら鍵の画面を外す（鍵が無い場合だけ。鍵がある時はそのまま）
        if (Build.VERSION.SDK_INT >= 26 && RingService.ACTION_STOP.equals(action)) {
            KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null && !km.isKeyguardSecure()) km.requestDismissKeyguard(this, null);
        }
        finish();
    }

    /** 戻る釦では消さない（止めるかスヌーズを選ぶ） */
    @Override public void onBackPressed() { }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(tick);
        try { unregisterReceiver(fin); } catch (Exception ignore) { }
        super.onDestroy();
    }
}
