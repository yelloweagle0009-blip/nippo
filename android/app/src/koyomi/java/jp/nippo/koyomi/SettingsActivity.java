package jp.nippo.koyomi;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 設定：見た目・表示するカレンダー・祝日表の取り直し */
public class SettingsActivity extends Activity {
    static final String HOLIDAY_CSV = "https://www8.cao.go.jp/chosei/shukujitsu/syukujitsu.csv";
    private TextView holInfo;

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(Ui.bar(this, "設定"));
        ScrollView sv = new ScrollView(this);
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        f.setPadding(p, 0, p, p * 3);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        f.addView(head("色（気分で変える）"));
        f.addView(colorGrid());
        f.addView(Ui.text(this, "カレンダー・ボタン・今日の丸・言葉・ウィジェットの色が変わります。日曜・祝日の赤と土曜の青はそのままです。", 13, Ui.SUB), Ui.lp(this, 6));

        f.addView(head("ウィジェット（ホーム画面に置く）"));
        TextView wm = Ui.button(this, "月のカレンダーを置く", Color.WHITE, Ui.PRIMARY);
        wm.setOnClickListener(v -> pin(MonthWidget.class));
        f.addView(wm);
        TextView wt = Ui.button(this, "今日（予定・アラーム）を置く", Color.WHITE, Ui.PRIMARY);
        wt.setOnClickListener(v -> pin(TodayWidget.class));
        f.addView(wt, Ui.lp(this, 8));

        f.addView(head("お守りことば"));
        TextView favs = Ui.button(this, "お気に入りの言葉を読む", Color.WHITE, Ui.PRIMARY);
        favs.setOnClickListener(v -> showFavs());
        f.addView(favs);
        f.addView(Ui.text(this, "毎日の言葉は、ブッダ・孔子・老子・マルクス・アウレリウス・セネカ・フランクリン・新渡戸稲造など、偉人や古典の言葉を今の言葉に訳したもの（1,101本・3年分）です。著作権の切れた原典の本文で、言葉があることを確かめてから訳しています。言葉を押すと出典が見られます。", 13, Ui.SUB), Ui.lp(this, 6));

        f.addView(head("週のはじまり"));
        f.addView(radios(new String[]{"日曜", "月曜"}, Store.mondayFirst(this) ? 1 : 0, i -> Store.setMondayFirst(this, i == 1)));

        f.addView(head("季節"));
        f.addView(swi("二十四節気（立春・夏至・冬至など）を出す", Store.showSekki(this), on -> Store.setShowSekki(this, on)));

        f.addView(head("仕事の休み"));
        f.addView(Ui.text(this, "有給・会社の休み・年末年始・GW などを登録すると、アラームが鳴らなくなります（アラームごとに「自分の休みの日は鳴らさない」を切ることもできます）。", 14, Ui.SUB));
        TextView off = Ui.button(this, "仕事の休みを登録する", Ui.PRIMARY, Color.WHITE);
        off.setOnClickListener(v -> startActivity(new android.content.Intent(this, OffDaysActivity.class)));
        f.addView(off, Ui.lp(this, 6));

        f.addView(head("文字の大きさ"));
        f.addView(radios(new String[]{"小", "中", "大"}, Store.textSize(this), i -> Store.setTextSize(this, i)));

        f.addView(head("出すカレンダー"));
        TextView cals = Ui.button(this, "出すカレンダーを選ぶ", Color.WHITE, Ui.PRIMARY);
        cals.setOnClickListener(v -> pickCalendars());
        f.addView(cals);

        f.addView(head("祝日"));
        holInfo = Ui.text(this, "", 14, Ui.SUB);
        f.addView(holInfo);
        showHolInfo();
        TextView upd = Ui.button(this, "内閣府の祝日表を取り直す", Color.WHITE, Ui.PRIMARY);
        upd.setOnClickListener(v -> updateHolidays());
        f.addView(upd, Ui.lp(this, 8));

        f.addView(head("広告"));
        TextView adInfo = Ui.text(this, "", 14, Ui.SUB);
        f.addView(adInfo);
        TextView noAds = Ui.button(this, "広告を消す（買い切り）", Ui.PRIMARY, Color.WHITE);
        // 「広告を消す」は、Play に商品が出ているときだけ見せる（商品を作るまでは、広告の説明だけ）
        final boolean[] sold = {false};
        Runnable showAd = () -> {
            boolean free = Store.adFree(this);
            if (Ads.off(this)) { adInfo.setText("この版（GitHub から入れた版）は広告を出しません。"); noAds.setVisibility(android.view.View.GONE); return; }
            adInfo.setText(free ? "広告を消す：買ってあります。広告は出ません。ありがとうございます。"
                    : sold[0] ? "カレンダーの画面の下に広告が出ます。「広告を消す」を一度買うと、ずっと出なくなります（同じ Google アカウントなら、入れ直しても戻ります）。"
                    : "カレンダーの画面の下に広告が出ます。");
            noAds.setVisibility(!free && sold[0] ? android.view.View.VISIBLE : android.view.View.GONE);
        };
        showAd.run();
        Pay.available(this, found -> runOnUiThread(() -> { sold[0] = found; showAd.run(); }));
        noAds.setOnClickListener(v -> Pay.buy(this, () -> runOnUiThread(showAd)));
        f.addView(noAds, Ui.lp(this, 6));

        f.addView(head("このアプリについて"));
        f.addView(Ui.text(this, "・予定は、スマホのカレンダー（Google カレンダーと同期しているもの）をそのまま読み書きします。ここで足した予定は Google カレンダーにも出ます。\n"
                + "・二十四節気と節分・彼岸・土用などの行事の日は、太陽の位置から計算しています。\n"
                + "・アラームは Android の目覚ましの仕組みで鳴らすので、電池の節約中でも時刻どおりに鳴ります。", 14, Ui.SUB));

        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
    }

    interface IntCb { void on(int i); }
    interface BoolCb { void on(boolean b); }

    private Switch swi(String text, boolean on, BoolCb cb) {
        Switch w = new Switch(this);
        w.setText(text);
        w.setTextSize(15);
        w.setChecked(on);
        w.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        w.setOnCheckedChangeListener((v, b) -> { cb.on(b); changed(); });
        return w;
    }

    private TextView head(String s) {
        TextView t = Ui.bold(this, s, 15, Ui.PRIMARY);
        t.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 4));
        return t;
    }

    /** 色の見本（丸）を5つずつ2段に並べる。押すとその色にして、ウィジェットも描き直す */
    private LinearLayout colorGrid() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        int now = Store.theme(this);
        int n = Theme.ALL.length + 1;   // 最後は「日替わり」
        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, Ui.lp(this, i == 0 ? 4 : 10));
            }
            final int choice = i == Theme.ALL.length ? Theme.DAILY : i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            TextView dot = new TextView(this);
            dot.setGravity(android.view.Gravity.CENTER);
            dot.setTextColor(Color.WHITE);
            dot.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20);
            dot.setText(choice == now ? "✓" : "");
            android.graphics.drawable.GradientDrawable g;
            if (choice == Theme.DAILY) {
                int[] cs = new int[Theme.ALL.length + 1];
                for (int k = 0; k < Theme.ALL.length; k++) cs[k] = Theme.ALL[k].primary;
                cs[Theme.ALL.length] = Theme.ALL[0].primary;
                g = new android.graphics.drawable.GradientDrawable();
                g.setColors(cs);
                g.setGradientType(android.graphics.drawable.GradientDrawable.SWEEP_GRADIENT);
            } else {
                g = new android.graphics.drawable.GradientDrawable();
                g.setColor(Theme.ALL[choice].primary);
            }
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            if (choice == now) g.setStroke(Ui.dp(this, 3), 0xFF212121);
            dot.setBackground(g);
            cell.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
            TextView name = Ui.text(this, Theme.label(choice), 12, choice == now ? 0xFF212121 : Ui.SUB);
            name.setGravity(android.view.Gravity.CENTER);
            name.setMaxLines(1);   // 「ラベンダー」が2行に割れないよう、1行に収める（入らなければ字を小さく）
            if (Build.VERSION.SDK_INT >= 26) name.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            else name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10);
            name.setPadding(0, Ui.dp(this, 3), 0, 0);
            cell.addView(name, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            cell.setContentDescription("色：" + Theme.label(choice) + (choice == now ? "（選んでいる）" : ""));
            cell.setOnClickListener(v -> {
                Store.setTheme(this, choice);
                android.util.Log.i("koyomi", "色を変えた：" + Theme.label(choice));
                MonthWidget.updateAll(this);
                TodayWidget.updateAll(this);
                recreate();
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        return grid;
    }

    private RadioGroup radios(String[] items, int sel, IntCb cb) {
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(items.length > 2 ? RadioGroup.VERTICAL : RadioGroup.HORIZONTAL);   // 3つ以上は縦に並べる（狭い画面ではみ出さないように）
        for (int i = 0; i < items.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setText(items[i]);
            r.setTextSize(16);
            r.setId(1000 + i);
            r.setPadding(0, Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
            g.addView(r);
        }
        g.check(1000 + sel);
        g.setOnCheckedChangeListener((gr, id) -> { cb.on(id - 1000); changed(); });
        return g;
    }

    private void changed() {
        MonthWidget.updateAll(this);
        TodayWidget.updateAll(this);
    }

    private void pin(Class<?> cls) {
        android.appwidget.AppWidgetManager m = android.appwidget.AppWidgetManager.getInstance(this);
        if (Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported()) {
            m.requestPinAppWidget(new android.content.ComponentName(this, cls), null, null);
        } else {
            Toast.makeText(this, "ホーム画面を長押し →「ウィジェット」→「お守りことば」から置いてください", Toast.LENGTH_LONG).show();
        }
    }

    private void showFavs() {
        List<String> ids = Store.favs(this);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String id : ids) {
            Kotoba.Word w = Kotoba.byId(id);
            if (w == null) continue;   // 以前の版の言葉（今はない）は出さない
            n++;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append("「").append(w.line).append("」\n").append(w.credit());
        }
        new AlertDialog.Builder(this).setTitle("お気に入りの言葉（" + n + "）")
                .setMessage(sb.length() > 0 ? sb.toString() : "まだありません。カレンダーの画面の「♡ お気に入り」で入れられます。")
                .setPositiveButton("閉じる", null).show();
    }

    private void pickCalendars() {
        List<EventRepo.Cal> list = EventRepo.calendars(this);
        if (list.isEmpty()) { Toast.makeText(this, "カレンダーが見つかりません（カレンダーの許可が要ります）", Toast.LENGTH_LONG).show(); return; }
        Set<String> hidden = Store.hiddenCalendars(this);
        String[] names = new String[list.size()];
        boolean[] on = new boolean[list.size()];
        for (int i = 0; i < list.size(); i++) {
            EventRepo.Cal c = list.get(i);
            names[i] = c.name + (c.account != null && !c.account.equals(c.name) ? "（" + c.account + "）" : "");
            on[i] = !hidden.contains(String.valueOf(c.id));
        }
        new AlertDialog.Builder(this).setTitle("出すカレンダー")
                .setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("決める", (d, w) -> {
                    Set<String> h = new HashSet<>();
                    for (int i = 0; i < list.size(); i++) if (!on[i]) h.add(String.valueOf(list.get(i).id));
                    Store.setHiddenCalendars(this, h);
                    changed();
                })
                .setNegativeButton("やめる", null).show();
    }

    private void showHolInfo() {
        int last = Koyomi.officialLastYear();
        long at = Store.sp(this).getLong("holiday_extra_at", 0);
        String s = "内閣府の祝日表：" + last + "年まで入っています。" + (last + 1) + "年からは、祝日の法律の決まり（春分・秋分は天文の計算）で出しています。";
        if (at > 0) s += "\n最後に取り直した日：" + new SimpleDateFormat("yyyy年M月d日", Locale.JAPAN).format(new Date(at));
        holInfo.setText(s);
    }

    private void updateHolidays() {
        Toast.makeText(this, "内閣府から取っています…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg;
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(HOLIDAY_CSV).openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(20000);
                try (InputStream in = con.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    String csv = new String(bo.toByteArray(), Charset.forName("Shift_JIS"));
                    int rows = Store.importHolidayCsv(this, csv);
                    msg = rows > 100 ? "取り直しました（" + rows + "日分）" : "表の形が違うので取り込みませんでした";
                }
            } catch (Exception e) {
                msg = "取れませんでした（" + e.getClass().getSimpleName() + "）";
            }
            final String m = msg;
            runOnUiThread(() -> {
                Toast.makeText(this, m, Toast.LENGTH_LONG).show();
                showHolInfo();
                AlarmScheduler.rescheduleAll(this);
                changed();
            });
        }).start();
    }
}
