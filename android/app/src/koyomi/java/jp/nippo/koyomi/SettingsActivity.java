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

        f.addView(head("ウィジェット（ホーム画面に置く）"));
        TextView wm = Ui.button(this, "月のカレンダーを置く", Color.WHITE, Ui.PRIMARY);
        wm.setOnClickListener(v -> pin(MonthWidget.class));
        f.addView(wm);
        TextView wt = Ui.button(this, "今日（予定・アラーム）を置く", Color.WHITE, Ui.PRIMARY);
        wt.setOnClickListener(v -> pin(TodayWidget.class));
        f.addView(wt, Ui.lp(this, 8));

        f.addView(head("自分の占い（四柱推命）"));
        TextView fortune = Ui.button(this, "自分の占いを見る", Color.WHITE, Ui.PRIMARY);   // 長いと「る）」だけ次の行に残る（テスターの指摘 12/12）。生年月日と時刻は占いの画面で入れる
        fortune.setOnClickListener(v -> startActivity(new android.content.Intent(this, FortuneActivity.class)));
        f.addView(fortune);

        f.addView(head("週のはじまり"));
        f.addView(radios(new String[]{"日曜", "月曜"}, Store.mondayFirst(this) ? 1 : 0, i -> Store.setMondayFirst(this, i == 1)));

        f.addView(head("六曜（大安・仏滅など）"));
        f.addView(radios(new String[]{"全部出す", "大安と仏滅だけ", "出さない"}, Store.rokuyoMode(this), i -> Store.setRokuyoMode(this, i)));

        f.addView(head("旧暦"));
        Switch lunar = new Switch(this);
        lunar.setText("カレンダーに旧暦の日付を出す");
        lunar.setTextSize(16);
        lunar.setChecked(Store.showLunar(this));
        lunar.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        lunar.setOnCheckedChangeListener((v, on) -> { Store.setShowLunar(this, on); changed(); });
        f.addView(lunar);

        f.addView(head("吉日・凶日・月・季節"));
        f.addView(swi("吉日を出す（天赦日・一粒万倍日・寅の日・巳の日など）", Store.showKichi(this), on -> Store.setShowKichi(this, on)));
        f.addView(swi("凶日を出す（不成就日・三隣亡）", Store.showKyo(this), on -> Store.setShowKyo(this, on)));
        f.addView(swi("新月・上弦・満月・下弦の日に月の形を出す", Store.showMoon(this), on -> Store.setShowMoon(this, on)));
        f.addView(swi("二十四節気（立春・夏至・冬至など）を出す", Store.showSekki(this), on -> Store.setShowSekki(this, on)));
        TextView guide = Ui.button(this, "暦の言葉の意味を見る（大安・天赦日など）", Color.WHITE, Ui.PRIMARY);
        guide.setOnClickListener(v -> startActivity(new android.content.Intent(this, GuideActivity.class)));
        f.addView(guide, Ui.lp(this, 6));
        TextView moon = Ui.button(this, "月の満ち欠けを見る", Color.WHITE, Ui.PRIMARY);
        moon.setOnClickListener(v -> startActivity(new android.content.Intent(this, MoonActivity.class)));
        f.addView(moon, Ui.lp(this, 8));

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
                + "・六曜と旧暦は、国立天文台と同じ方法（太陽と月の位置）で計算しています。\n"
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
            Toast.makeText(this, "ホーム画面を長押し →「ウィジェット」→「ズバリ暦」から置いてください", Toast.LENGTH_LONG).show();
        }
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
