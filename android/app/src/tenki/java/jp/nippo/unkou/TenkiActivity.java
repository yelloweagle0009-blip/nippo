package jp.nippo.unkou;

// 自分専用お天気アプリの画面
//  ①一覧：一番上に御坂峠ルートの色（赤・黄・緑・灰）と理由、その下に6か所のカード。色の横に必ず理由を文字で出す
//  ②③詳しい画面：カードを押すと、予報・警報・アメダス・道路規制をデータの時刻つきで出す（戻るボタンで①へ）
//  ・開いたとき、まずアプリの中に保存した前回の値を出し、それから読み直しの時期が来たものだけ読み直す
//  ・読み直す間隔：天気予報 30分、警報・注意報 10分、アメダス 10分、道路規制 10分、JARTIC 10分（これより頻繁に読まない）
//  ④雨雲レーダー・積雪：気象庁の地図の画像に正式ルートの目印を重ねる（一覧に小さく、押すと大きく・時間を動かせる）
//  ⑤設定：朝の知らせ（最初は切）、X を開くボタン、読み直すボタン
//  ・位置情報（GPS）は使わない。通知は設定で入れたときだけ

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TenkiActivity extends Activity {
    static final String TAG = "tenki";
    // 色（赤・黄・緑・灰は判定にだけ使う。ほかは会社の紫）
    static final int[] LV_COLOR = {0xFF8A8A8A, 0xFF2E7D32, 0xFFF2B705, 0xFFD32F2F};
    static final int[] LV_TEXT = {0xFFFFFFFF, 0xFFFFFFFF, 0xFF2B2100, 0xFFFFFFFF};
    static final int[] LV_TINT = {0xFFF0F0F0, 0xFFEAF5EA, 0xFFFFF6D6, 0xFFFDECEC};
    static final int PURPLE = 0xFF5B2C83, BG = 0xFFF3F0F7, INK = 0xFF1A1A1A, QUIET = 0xFF5F5A66;

    SharedPreferences p;
    LinearLayout box;
    ScrollView sv;
    String detail;   // 今出している詳しい画面（null なら一覧）
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService ex = Executors.newSingleThreadExecutor();
    boolean visible;
    boolean testRoadTop;
    TenkiData td;

    int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        td = new TenkiData(this); p = td.p;
        if (getIntent() != null) {
            // 試験用：読み先をわざと失敗させる（データが読めないときに「緑」ではなく「灰」になるかを試すため。指示書の第2段階の確かめ方）
            String f = getIntent().getStringExtra("test_fail"); if (f != null) td.testFail = f;
            detail = getIntent().getStringExtra("open");   // 試験で詳しい画面を開くため（"route"・"radar"・"settings" か地点の名前）
            if ("snow".equals(getIntent().getStringExtra("layer"))) showSnow = true;
            if ("route".equals(getIntent().getStringExtra("view"))) radarView = Radar.ROUTE;
            testRoadTop = getIntent().getBooleanExtra("test_road_top", false);
        }
        // 試験用：朝の知らせを入れて時刻を決める（分で渡す。例 390＝6:30）
        if (getIntent() != null && getIntent().hasExtra("test_morning_min"))
            p.edit().putBoolean("morning_on", true).putInt("morning_min", getIntent().getIntExtra("test_morning_min", 390)).apply();
        Morning.schedule(this);
        sv = new ScrollView(this); sv.setBackgroundColor(BG);
        box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(40));
        sv.addView(box); setContentView(sv);
        if (Build.VERSION.SDK_INT >= 35) box.setOnApplyWindowInsetsListener((v, ins) -> { android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(dp(14), dp(14) + s.top, dp(14), dp(40) + s.bottom); return ins; });
    }

    @Override protected void onResume() {
        super.onResume(); visible = true; render(); tick.run();
        Intent it = getIntent();
        // 試験用：朝の知らせを今すぐ出す／小窓の中身を作って文字をログに出す
        if (it != null && it.getBooleanExtra("test_notify", false)) { it.removeExtra("test_notify"); ex.execute(() -> Log.i(TAG, "知らせの試験：" + Morning.run(this, true))); }
        // 試験用：道路規制の n 番目の「Googleマップで見る」を押したのと同じことをする（開いた先をログで確かめる）
        if (it != null && it.hasExtra("test_gmap")) { int k = it.getIntExtra("test_gmap", 1); it.removeExtra("test_gmap"); ex.execute(() -> { TenkiData.Data dd = td.loadAll(); h.post(() -> { for (RoadRow r : roadRows(dd)) if (r.no == k && !Double.isNaN(r.lat)) openMap(Tenki.gmapUrl(r.lat, r.lng)); }); }); }
        if (it != null && it.hasExtra("test_x")) { int k = it.getIntExtra("test_x", 0); it.removeExtra("test_x"); openX(X_LINKS[k]); }
        if (it != null && it.getBooleanExtra("test_widget", false)) { it.removeExtra("test_widget"); ex.execute(() -> { TenkiData.Data d = td.loadAll(); h.post(() -> logWidget(d)); }); }
    }
    void logWidget(TenkiData.Data d) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        View v = TenkiWidget.build(this, d).apply(this, f);
        StringBuilder sb = new StringBuilder();
        for (int id : new int[]{R.id.w_title, R.id.w_word, R.id.w_reason, R.id.w_time}) sb.append(((TextView) v.findViewById(id)).getText()).append("|");
        Log.i(TAG, "小窓|" + sb);
    }
    @Override protected void onPause() { super.onPause(); visible = false; h.removeCallbacks(tick); }
    @Override public void onBackPressed() { if (detail != null) { detail = null; render(); sv.scrollTo(0, 0); } else super.onBackPressed(); }

    final Runnable tick = new Runnable() { public void run() {
        h.removeCallbacks(this);
        ex.execute(() -> { boolean changed = td.refreshDue(false); h.post(() -> { if (changed) render(); }); });
        loadRadar(false);
        if (visible) h.postDelayed(this, 60_000);
    }};
    void reload() {
        Log.i(TAG, "読み直すボタン");
        ex.execute(() -> { td.refreshDue(true); h.post(this::render); });
        loadRadar(true);
    }

    // ===== 画面 =====
    String when(long ms) { return ms == 0 ? "?" : Tenki.fmt("d日 H時mm分", ms); }
    String stale(String k, long dataTime) {
        return p.getBoolean("fail_" + k, false) ? "　※" + Tenki.fmt("d日 H時mm分", dataTime) + "のデータ（更新できません）" : "";
    }

    void render() {
        TenkiData.Data d = td.loadAll();
        // 試験のため、全部の詳しい文字と判定をログに出す（画面に出すのは一覧か、押した所の詳しい画面）
        String full = fullText(d);
        for (String line : full.split("\n")) Log.i(TAG, "画面|" + line);
        Log.i(TAG, "判定の時刻|" + d.now);
        Log.i(TAG, "判定|御坂峠ルート|" + Tenki.LEVEL_NAME[d.route.level] + "|" + String.join("；", d.route.reasons()));
        for (Map.Entry<String, Tenki.Judge> e : d.place.entrySet())
            Log.i(TAG, "判定|" + e.getKey() + "|" + Tenki.LEVEL_NAME[e.getValue().level] + "|" + String.join("；", e.getValue().reasons()));
        Log.i(TAG, "画面おわり");

        TenkiWidget.updateAll(this, d);
        box.removeAllViews(); radarViews.clear();
        if (detail == null) list(d);
        else if ("radar".equals(detail)) radarScreen();
        else if ("settings".equals(detail)) settingsScreen();
        else if ("outlook".equals(detail)) outlookScreen(d);
        else detailScreen(d, detail);
    }

    TextView text(CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.12f);
        return t;
    }
    GradientDrawable round(int fill, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(r)); return g; }
    LinearLayout.LayoutParams gap(int top) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top); return lp; }

    // ① 一覧
    void list(TenkiData.Data d) {
        LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL); top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tt = new LinearLayout(this); tt.setOrientation(LinearLayout.VERTICAL);
        tt.addView(text("出発前の天気", 24, PURPLE, true));
        long last = td.lastOk();
        tt.addView(text(Tenki.fmt("M月d日(E) H時mm分", d.now) + " 現在" + (last > 0 ? "\n最後に読んだ " + Tenki.fmt("H時mm分", last) : ""), 13, QUIET, false));
        top.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(button("読み直す", v -> reload()));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2); sp.leftMargin = dp(6);
        top.addView(button("設定", v -> open("settings")), sp);
        box.addView(top);
        if (!d.err.isEmpty()) box.addView(text(d.err.trim(), 14, LV_COLOR[Tenki.RED], false));

        // 御坂峠ルート（大きく）
        Tenki.Judge r = d.route;
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(0xFFFFFFFF, 18)); card.setElevation(dp(3)); card.setClipToOutline(true);
        LinearLayout band = new LinearLayout(this); band.setOrientation(LinearLayout.VERTICAL);
        band.setBackgroundColor(LV_COLOR[r.level]); band.setPadding(dp(18), dp(14), dp(18), dp(14));
        band.addView(text("御坂峠ルート", 17, LV_TEXT[r.level], true));
        band.addView(text("● " + Tenki.LEVEL_WORD[r.level], 30, LV_TEXT[r.level], true));
        card.addView(band);
        LinearLayout in = new LinearLayout(this); in.setOrientation(LinearLayout.VERTICAL); in.setPadding(dp(18), dp(12), dp(18), dp(14));
        reasons(in, r, 17);
        Tenki.Obs kw = d.obs.get("49251");
        if (kw != null) in.addView(lp(text("河口湖　" + kw.temp + "℃・雨 " + kw.prec1h + "mm・積雪 " + kw.snow + "cm", 17, INK, true), 10));
        in.addView(lp(popStrip(d, "190020", "東部・富士五湖"), 12));
        in.addView(lp(text(Tenki.ROUTE_TIMES, 13, QUIET, false), 6));
        in.addView(lp(text("国道137号 御坂みち（新御坂トンネル）ほか正式ルート", 13, QUIET, false), 4));
        in.addView(lp(text("押すと規制の一覧と予報 ›", 14, PURPLE, true), 8));
        card.addView(in);
        card.setOnClickListener(v -> open("route"));
        box.addView(card, gap(14));

        // 雨雲レーダーと雪の分布図（積雪の深さ）。どちらも小さく、押すと大きい画面
        box.addView(radarCard(false, 0), gap(10));
        box.addView(radarCard(false, 1), gap(10));
        // この先の天気（早期注意情報・週間天気予報・2週間気温予報）
        box.addView(outlookCard(d), gap(10));

        // 8か所（積地・卸地を先に、次にふだん寄る所）
        String[] order = {"積地", "卸地", "KFKマシンセンター", "国母パナソニック", "車庫", "会社", "自宅", "実家"};
        for (String name : order) for (String[] pl : Tenki.PLACES) if (pl[0].equals(name)) box.addView(placeCard(d, pl), gap(10));

        // X（旧ツイッター）で今の様子を見る
        LinearLayout xb = new LinearLayout(this); xb.setOrientation(LinearLayout.VERTICAL);
        xb.setBackground(round(0xFFFFFFFF, 14)); xb.setPadding(dp(14), dp(10), dp(14), dp(12));
        xb.addView(text("X（旧ツイッター）で今の様子を見る", 16, PURPLE, true));
        LinearLayout row = null;
        for (int i = 0; i < X_LINKS.length; i++) {
            if (i % 2 == 0) { row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); xb.addView(row, gap(6)); }
            final String[] x = X_LINKS[i];
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -2, 1); if (i % 2 == 1) bp.leftMargin = dp(6);
            row.addView(button(x[0], v -> openX(x)), bp);
        }
        box.addView(xb, gap(12));

        box.addView(lp(text("●の色：赤＝規制・警報あり　黄＝雪や凍結に注意　緑＝特になし　灰＝データが取れていない\n凍結の目安（気温1℃以下で1時間に0.5mm以上の降水）は、このアプリのために決めた数字で、気象庁の基準ではありません。\n運転してよいかはアプリでは決めません。", 13, QUIET, false), 16));
        box.addView(lp(text(sources(d), 12, QUIET, false), 10));
    }
    View lp(View v, int top) { v.setLayoutParams(gap(top)); return v; }

    // 見る日：18時までは今日、18時を過ぎたら明日（次の運行の日）
    long targetDay(long now) { return Integer.parseInt(Tenki.fmt("H", now)) < 18 ? now : now + 86400_000L; }
    // その日の 6時・12時・18時から始まる区切りの降水確率（無ければ null）
    String[] pops3(Tenki.Forecast fc, String area, long day) {
        if (fc == null || !fc.ptimes.containsKey(area)) return null;
        long[] pt = fc.ptimes.get(area); String[] pv = fc.pops.get(area);
        String d = Tenki.day(day); String[] out = new String[3]; boolean any = false;
        for (int k = 0; k < pt.length; k++) if (Tenki.day(pt[k]).equals(d)) {
            int hh = Integer.parseInt(Tenki.fmt("H", pt[k]));
            int i = hh == 6 ? 0 : hh == 12 ? 1 : hh == 18 ? 2 : -1;
            if (i >= 0) { out[i] = pv[k]; any = true; }
        }
        return any ? out : null;
    }
    static final String[] BLOCK = {"6〜12時", "12〜18時", "18〜24時"};
    // 降水確率を3つの箱で出す。峠を通る 12〜18時 の箱を紫の枠で目立たせる
    View popStrip(TenkiData.Data d, String area, String label) {
        LinearLayout all = new LinearLayout(this); all.setOrientation(LinearLayout.VERTICAL);
        long day = targetDay(d.now);
        all.addView(text(Tenki.fmt("d日(E)", day) + "の降水確率（" + label + "）", 14, QUIET, true));
        String[] p3 = pops3(d.fc, area, day);
        if (p3 == null) { all.addView(text("まだ読めていません", 14, QUIET, false)); return all; }
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            LinearLayout b = new LinearLayout(this); b.setOrientation(LinearLayout.VERTICAL); b.setGravity(Gravity.CENTER_HORIZONTAL);
            GradientDrawable g = round(i == 1 ? 0xFFF1EAF8 : 0xFFF6F5F8, 10);
            if (i == 1) g.setStroke(dp(2), PURPLE);
            b.setBackground(g); b.setPadding(dp(4), dp(6), dp(4), dp(6));
            b.addView(text(BLOCK[i] + (i == 1 ? "\n峠を通る" : "\n"), 12, i == 1 ? PURPLE : QUIET, i == 1));
            b.addView(text(p3[i] == null ? "－" : p3[i] + "%", 22, INK, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); if (i > 0) lp.leftMargin = dp(6);
            row.addView(b, lp);
        }
        all.addView(lp(row, 4));
        return all;
    }

    void reasons(LinearLayout to, Tenki.Judge j, float sp) {
        List<String> rs = j.reasons();
        if (rs.isEmpty()) { to.addView(text("当てはまる規制・警報・雪はありません", sp, INK, false)); return; }
        int shown = 0;
        for (String s : rs) {
            if (shown == 4) { to.addView(text("ほか " + (rs.size() - 4) + "件（押すと全部）", sp - 2, QUIET, false)); break; }
            TextView t = text("・" + s, sp, j.red.contains(s) ? LV_COLOR[Tenki.RED] : INK, j.red.contains(s));
            to.addView(t); shown++;
        }
    }

    View placeCard(TenkiData.Data d, String[] pl) {
        Tenki.Judge j = d.place.get(pl[0]);
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(round(0xFFFFFFFF, 14)); row.setElevation(dp(2)); row.setClipToOutline(true);
        View bar = new View(this); bar.setBackgroundColor(LV_COLOR[j.level]);
        row.addView(bar, new LinearLayout.LayoutParams(dp(10), -1));
        LinearLayout in = new LinearLayout(this); in.setOrientation(LinearLayout.VERTICAL); in.setPadding(dp(14), dp(10), dp(14), dp(12));
        row.addView(in, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout head = new LinearLayout(this); head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
        SpannableStringBuilder nm = new SpannableStringBuilder(pl[0]);
        int st = nm.length(); nm.append("　").append(pl[1]);
        nm.setSpan(new RelativeSizeSpan(0.7f), st, nm.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        nm.setSpan(new ForegroundColorSpan(QUIET), st, nm.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView name = text(nm, 21, INK, true);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView chip = text(Tenki.LEVEL_WORD[j.level], 14, LV_TEXT[j.level], true);
        chip.setBackground(round(LV_COLOR[j.level], 12)); chip.setPadding(dp(10), dp(4), dp(10), dp(4));
        head.addView(chip);
        in.addView(head);

        // 今日の天気（予報の1行目）と今の気温
        String wx = "予報：まだ読めていません";
        if (d.fc != null && d.fc.wtext.containsKey(pl[3])) {
            long[] tm = d.fc.wtimes.get(pl[3]); String[] tx = d.fc.wtext.get(pl[3]);
            String today = Tenki.day(d.now); int k = 0;
            for (int i = 0; i < tm.length; i++) if (Tenki.day(tm[i]).equals(today)) { k = i; break; }
            wx = (Tenki.day(tm[k]).equals(today) ? "今日 " : Tenki.fmt("d日 ", tm[k])) + tx[k];
        }
        in.addView(lp(text(wx, 16, INK, false), 4));
        Tenki.Obs t = d.obs.get(pl[4]), s = d.obs.get(pl[5]);
        StringBuilder ob = new StringBuilder();
        if (t != null) ob.append(Tenki.amedasName(t.id)).append(" ").append(t.temp).append("℃・雨 ").append(t.prec1h).append("mm");
        if (s != null && s.hasSnow) ob.append("・積雪 ").append(s.snow).append("cm");
        if (ob.length() > 0) in.addView(lp(text(ob.toString(), 16, INK, true), 2));
        String[] p3 = pops3(d.fc, pl[3], targetDay(d.now));
        if (p3 != null) {
            StringBuilder ps = new StringBuilder(Tenki.fmt("d日 ", targetDay(d.now)) + "降水確率 ");
            for (int i = 0; i < 3; i++) { if (i > 0) ps.append("・"); ps.append(BLOCK[i]).append(" ").append(p3[i] == null ? "－" : p3[i] + "%"); }
            in.addView(lp(text(ps.toString(), 14, QUIET, false), 2));
        }
        if (j.level != Tenki.GREEN) { LinearLayout rs = new LinearLayout(this); rs.setOrientation(LinearLayout.VERTICAL); reasons(rs, j, 14); in.addView(lp(rs, 6)); }
        row.setOnClickListener(v -> open(pl[0]));
        return row;
    }

    void open(String what) { detail = what; Log.i(TAG, "開いた " + what); render(); sv.scrollTo(0, 0); }

    // ②③ 詳しい画面
    void detailScreen(TenkiData.Data d, String what) {
        TextView back = text("‹ 一覧へ戻る", 17, PURPLE, true); back.setPadding(0, dp(4), 0, dp(10));
        back.setOnClickListener(v -> onBackPressed());
        box.addView(back);
        Tenki.Judge j; String title;
        StringBuilder sb = new StringBuilder();
        if ("route".equals(what)) {
            j = d.route; title = "御坂峠ルート";
            routeText(sb, d, false);   // 道路規制は文字ではなく地図のカードで出す（下）
        } else if (d.place.containsKey(what)) {
            j = d.place.get(what); title = what;
            for (String[] pl : Tenki.PLACES) if (pl[0].equals(what)) { title = pl[0] + "（" + pl[1] + "）"; placeText(sb, d, pl); }
        } else { detail = null; box.removeAllViews(); list(d); return; }
        LinearLayout head = new LinearLayout(this); head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(round(LV_COLOR[j.level], 16)); head.setPadding(dp(16), dp(12), dp(16), dp(12));
        head.addView(text(title, 18, LV_TEXT[j.level], true));
        head.addView(text("● " + Tenki.LEVEL_WORD[j.level], 26, LV_TEXT[j.level], true));
        box.addView(head);
        LinearLayout rs = new LinearLayout(this); rs.setOrientation(LinearLayout.VERTICAL);
        rs.setBackground(round(0xFFFFFFFF, 14)); rs.setPadding(dp(16), dp(12), dp(16), dp(12));
        List<String> all = j.reasons();
        if (all.isEmpty()) rs.addView(text("当てはまる規制・警報・雪はありません", 16, INK, false));
        for (String s : all) rs.addView(text("・" + s, 16, j.red.contains(s) ? LV_COLOR[Tenki.RED] : INK, j.red.contains(s)));
        box.addView(rs, gap(10));
        if ("route".equals(what)) {
            View rc = roadCard(d);
            box.addView(rc, gap(10));                                // 道路規制を地図で
            if (testRoadTop) { testRoadTop = false; h.postDelayed(() -> sv.scrollTo(0, rc.getTop()), 300); }   // 試験用：地図が画面の一番上に来るように動かす
            box.addView(radarCard(false, 1, Radar.ROUTE), gap(10));  // 雪の分布図（峠のまわりを大きく）
        }
        box.addView(sectioned(sb.toString()), gap(10));
    }

    // ===== 道路規制の地図（山梨県・JARTIC）。同じ中身の規制は1つの番号にまとめ、区間の線と番号の丸を地図に描く。番号ごとに Google マップで開くボタン =====
    static class RoadRow { int no; String text, state; int color; double lat = Double.NaN, lng = Double.NaN; java.util.List<java.util.List<double[]>> paths = new java.util.ArrayList<>(); }
    java.util.List<RoadRow> roadRows(TenkiData.Data d) {
        java.util.LinkedHashMap<String, RoadRow> m = new java.util.LinkedHashMap<>();
        if (d.rd != null) for (Tenki.RoadItem ri : d.rd.list) {
            RoadRow r = m.get(ri.line);
            if (r == null) {
                r = new RoadRow(); r.text = "山梨県：" + ri.line; r.state = Tenki.roadState(ri, d.now);
                boolean ended = ri.end > 0 && ri.end <= d.now, later = ri.start > d.now;
                r.color = ended ? 0xFF8A8A8A : later ? 0xFFE08600 : 0xFFD32F2F;
                r.lat = ri.lat; r.lng = ri.lng; m.put(ri.line, r);
            }
            if (!ri.path.isEmpty()) r.paths.add(ri.path);
        }
        if (d.jt != null) for (int i = 0; i < d.jt.items.size(); i++) {
            String t = d.jt.items.get(i);
            RoadRow r = m.get(t);
            java.util.List<double[]> pth = i < d.jt.paths.size() ? d.jt.paths.get(i) : new java.util.ArrayList<>();
            if (r == null) {
                r = new RoadRow(); r.text = "JARTIC：" + t; r.state = ""; r.color = 0xFFD32F2F;
                double[] mm = Tenki.mid(pth); if (mm != null) { r.lat = mm[0]; r.lng = mm[1]; }
                m.put(t, r);
            }
            if (!pth.isEmpty()) r.paths.add(pth);
        }
        java.util.List<RoadRow> out = new java.util.ArrayList<>(m.values());
        for (RoadRow r : out) { double[] q = Tenki.snap(r.paths, r.lat, r.lng); r.lat = q[0]; r.lng = q[1]; }   // 目印を道の上に
        for (int i = 0; i < out.size(); i++) out.get(i).no = i + 1;
        return out;
    }
    View roadCard(TenkiData.Data d) {
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(0xFFFFFFFF, 16)); card.setElevation(dp(2)); card.setClipToOutline(true);
        LinearLayout in = new LinearLayout(this); in.setOrientation(LinearLayout.VERTICAL); in.setPadding(dp(14), dp(10), dp(14), dp(6));
        in.addView(text("道路規制の地図（正式ルートのまわり）", 17, PURPLE, true));
        String times = "山梨県 " + (d.rd == null ? "まだ読めていません" : when(d.rd.updated) + "更新" + stale("rd", d.rd.updated))
                + "／JARTIC " + (d.jt == null ? "まだ読めていません" : when(d.jt.time) + "現在" + stale("jt", d.jt.time));
        in.addView(text(times, 13, QUIET, false));
        card.addView(in);
        java.util.List<RoadRow> rows = roadRows(d);
        RadarView map = new RadarView(this);
        map.view = fitView(rows); map.snow = false; map.frame = null; map.roads = new java.util.ArrayList<>();
        Log.i(TAG, "道路地図の範囲|" + map.view.z + "|" + map.view.n + "|" + map.view.s + "|" + map.view.w + "|" + map.view.e);
        for (RoadRow r : rows) {
            boolean first = true;
            for (java.util.List<double[]> pth : r.paths) {
                RadarView.Pin pn = new RadarView.Pin(); pn.no = r.no; pn.path = pth; pn.color = r.color;
                pn.lat = first ? r.lat : Double.NaN; pn.lng = r.lng; first = false;
                map.roads.add(pn);
            }
            if (r.paths.isEmpty()) { RadarView.Pin pn = new RadarView.Pin(); pn.no = r.no; pn.lat = r.lat; pn.lng = r.lng; pn.color = r.color; map.roads.add(pn); }
            Log.i(TAG, "道路地図|" + r.no + "|" + r.lat + "|" + r.lng + "|" + r.paths.size() + "|" + Integer.toHexString(r.color) + "|" + r.text);
            for (java.util.List<double[]> pth : r.paths) if (!pth.isEmpty())
                Log.i(TAG, "道路線|" + r.no + "|" + pth.size() + "|" + pth.get(0)[0] + "," + pth.get(0)[1] + "|" + pth.get(pth.size() - 1)[0] + "," + pth.get(pth.size() - 1)[1]);
        }
        map.onNeed = () -> need(map);
        radarViews.add(map);
        card.addView(map, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout below = new LinearLayout(this); below.setOrientation(LinearLayout.VERTICAL); below.setPadding(dp(14), dp(8), dp(14), dp(12));
        if (rows.isEmpty()) {
            int total = d.rd == null ? 0 : d.rd.total, jtTotal = d.jt == null ? 0 : d.jt.total;
            below.addView(text("正式ルート上の規制と、ルート周辺の雪・凍結の規制：なし（山梨県の規制 全" + total + "件・JARTIC 全" + jtTotal + "件のうち）", 15, INK, false));
        } else below.addView(text("線と丸の色：赤＝今かかっている　橙＝これから　灰＝終わったはず", 12, QUIET, false));
        for (RoadRow r : rows) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable g = round(0xFFF6F5F8, 12); g.setStroke(dp(1.5f), r.color); row.setBackground(g);
            row.setPadding(dp(12), dp(8), dp(12), dp(10));
            TextView t = text(r.no + "　" + r.text + r.state, 15, INK, false); t.setTextIsSelectable(true);
            row.addView(t);
            if (!Double.isNaN(r.lat)) {
                final String u = Tenki.gmapUrl(r.lat, r.lng);
                row.addView(lp(button("Googleマップで " + r.no + " の場所を見る", v -> openMap(u)), 6));
            }
            below.addView(row, gap(8));
        }
        card.addView(below);
        return card;
    }
    // 規制がある所に地図を寄せる（全部の区間と目印が入る範囲＋まわり。狭すぎるときは約4km四方まで広げ、縦横は 4:3 にそろえる）。規制が無ければルート全体
    Radar.View fitView(java.util.List<RoadRow> rows) {
        double n = -90, s = 90, w = 180, e = -180; boolean any = false;
        for (RoadRow r : rows) {
            java.util.List<double[]> pts = new java.util.ArrayList<>();
            for (java.util.List<double[]> pth : r.paths) pts.addAll(pth);
            if (!Double.isNaN(r.lat)) pts.add(new double[]{r.lat, r.lng});
            for (double[] q : pts) { if (Double.isNaN(q[0]) || Double.isNaN(q[1])) continue; any = true; n = Math.max(n, q[0]); s = Math.min(s, q[0]); e = Math.max(e, q[1]); w = Math.min(w, q[1]); }
        }
        if (!any) return Radar.ROUTE;
        double cy = (n + s) / 2, cx = (e + w) / 2;
        double hy = Math.max((n - s) / 2 * 1.35, 0.018), hx = Math.max((e - w) / 2 * 1.35, 0.022);
        double kx = Math.cos(Math.toRadians(cy));                       // 経度1度は緯度1度より短い
        if (hx * kx < hy * 4 / 3) hx = hy * 4 / 3 / kx; else hy = hx * kx * 3 / 4;   // 横:縦 = 4:3
        int z = 15;
        while (z > 9 && Radar.px(cx + hx, z) - Radar.px(cx - hx, z) > 900) z--;   // 地図の画像を読みすぎない大きさ
        return new Radar.View("規制", z, cy + hy, cy - hy, cx - hx, cx + hx);
    }
    void openMap(String u) {
        Log.i(TAG, "地図を開く " + u);
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))); }
        catch (Exception e) { android.widget.Toast.makeText(this, "開けるアプリがありません", android.widget.Toast.LENGTH_SHORT).show(); }
    }
    // 詳しい文字を、見出し（予報・警報・アメダス・道路規制など）ごとのカードに分ける。見出しの「　」より後ろ（発表時刻など）は小さく灰色で出す
    View sectioned(String s) {
        LinearLayout all = new LinearLayout(this); all.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = null;
        for (String line : s.split("\n")) {
            if (line.isEmpty()) continue;
            boolean body = line.startsWith("　");
            if (!body || card == null) {
                card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(round(0xFFFFFFFF, 14)); card.setPadding(dp(16), dp(10), dp(16), dp(12));
                all.addView(card, gap(all.getChildCount() == 0 ? 0 : 8));
            }
            if (!body) {
                int k = line.indexOf('　');
                String head = k > 0 ? line.substring(0, k) : line, sub = k > 0 ? line.substring(k + 1).trim() : "";
                card.addView(text(head, 16, PURPLE, true));
                if (!sub.isEmpty()) card.addView(text(sub, 13, sub.contains("更新できません") ? LV_COLOR[Tenki.RED] : QUIET, false));
                continue;
            }
            TextView t = text(line.trim(), 16, INK, false); t.setTextIsSelectable(true);
            card.addView(lp(t, 4));
        }
        return all;
    }
    String sources(TenkiData.Data d) {
        StringBuilder s = new StringBuilder("データの時刻：");
        s.append("予報 ").append(d.fc == null ? "?" : when(d.fc.report) + "発表");
        s.append("／警報 ").append(d.wn == null ? "?" : when(d.wn.report) + "発表");
        Tenki.Obs k = d.obs.get("49142"); s.append("／アメダス ").append(k == null ? "?" : when(k.tempTime) + "観測");
        s.append("／JARTIC ").append(d.jt == null ? "?" : when(d.jt.time) + "現在");
        s.append("\n情報の元：気象庁（天気予報・警報・注意報・アメダス・雨雲の動き・今後の雨・今後の雪・早期注意情報・週間天気予報・2週間気温予報・天気概況）、山梨県道路規制情報、日本道路交通情報センター（JARTIC）");
        return s.toString();
    }

    // ===== この先の天気 =====
    View outlookCard(TenkiData.Data d) {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(0xFFFFFFFF, 16)); c.setElevation(dp(2)); c.setPadding(dp(14), dp(10), dp(14), dp(12));
        c.addView(text("この先の天気（山梨県）", 17, PURPLE, true));
        // 警報級の可能性（[高][中] があれば赤で）
        if (d.pb == null) c.addView(lp(text("早期注意情報：まだ読めていません", 14, QUIET, false), 4));
        else if (d.pb.hits.isEmpty()) c.addView(lp(text("警報級の可能性［高］［中］：なし（" + Tenki.fmt("d日", d.pb.until - 1) + "まで）", 14, INK, false), 4));
        else for (String hh : d.pb.hits) c.addView(lp(text("警報級の可能性 " + hh, 15, LV_COLOR[Tenki.RED], true), 4));
        // 週間（1日1行）
        if (d.wk == null) c.addView(lp(text("週間天気予報：まだ読めていません", 14, QUIET, false), 6));
        else {
            c.addView(lp(text("週間天気予報　" + when(d.wk.report) + " 発表", 13, QUIET, false), 8));
            for (int i = 0; i < d.wk.days.length; i++) c.addView(lp(weekRow(d.wk, i), 3));
        }
        // 2週目（5日間平均）
        if (d.tw != null && !d.tw.wk2.isEmpty()) {
            c.addView(lp(text("2週間気温予報（甲府）　" + when(d.tw.report) + " 更新", 13, QUIET, false), 8));
            c.addView(lp(text(d.tw.wk2.get(0) + (d.tw.wk2.size() > 1 ? "\n" + d.tw.wk2.get(d.tw.wk2.size() - 1) : ""), 14, INK, false), 2));
        }
        c.addView(lp(text("押すと詳しく（2週間・天気概況・解説資料）›", 14, PURPLE, true), 8));
        c.setOnClickListener(v -> open("outlook"));
        return c;
    }
    // 週間の1日分：日付・天気・降水確率・気温を横に並べる
    View weekRow(Outlook.Week w, int i) {
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        boolean wkend = Tenki.fmt("E", w.days[i]).matches("土|日");
        row.addView(text(Tenki.fmt("d日(E)", w.days[i]), 15, wkend ? 0xFFC62828 : INK, true), new LinearLayout.LayoutParams(dp(74), -2));
        String code = w.codes[i];
        int col = code.startsWith("1") ? 0xFFE08600 : code.startsWith("3") ? 0xFF1565C0 : code.startsWith("4") ? 0xFF5E35B1 : 0xFF616161;
        row.addView(text(Outlook.telop(code), 15, col, true), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(text(w.pops[i].isEmpty() ? "－" : w.pops[i] + "%", 15, INK, false), new LinearLayout.LayoutParams(dp(48), -2));
        row.addView(text((w.tmin[i].isEmpty() ? "－" : w.tmin[i]) + "/" + (w.tmax[i].isEmpty() ? "－" : w.tmax[i]) + "℃", 15, INK, false), new LinearLayout.LayoutParams(dp(64), -2));
        return row;
    }
    void outlookScreen(TenkiData.Data d) {
        TextView back = text("‹ 一覧へ戻る", 17, PURPLE, true); back.setPadding(0, dp(4), 0, dp(10));
        back.setOnClickListener(v -> onBackPressed());
        box.addView(back);
        box.addView(text("この先の天気", 24, PURPLE, true));
        StringBuilder sb = new StringBuilder();
        Outlook.text(sb, d.pb, d.wk, d.tw, d.ov);
        box.addView(sectioned(sb.toString()), gap(10));
        box.addView(lp(button("2週間気温予報のページ（気象庁）を開く", v -> openMap(Outlook.TWOWEEK_PAGE)), 12));
        box.addView(lp(button("週間天気予報解説資料（気象庁・PDF）を開く", v -> openMap(Outlook.WEEK_PDF)), 8));
        box.addView(lp(text("週間天気予報の気温は甲府、2週間気温予報も甲府だけです（河口湖の2週間気温予報は気象庁にありません）。信頼度は3日目以降の雨の有無の予報の確かさで、A＝確度が高い・B＝確度がやや高い・C＝確度がやや低い（気象庁の説明）。週間の解説は全国向けの資料（PDF）です。", 13, QUIET, false), 10));
    }

    // ===== ボタン =====
    TextView button(String label, View.OnClickListener l) {
        TextView b = text(label, 15, PURPLE, true);
        GradientDrawable g = round(0xFFFFFFFF, 18); g.setStroke(dp(1.5f), PURPLE); b.setBackground(g);
        b.setGravity(Gravity.CENTER); b.setPadding(dp(12), dp(8), dp(12), dp(8)); b.setMinHeight(dp(44));
        b.setOnClickListener(l);
        return b;
    }

    // ===== X（旧ツイッター）：検索は「最新」の並び（f=live）。指示書のデータ源2のとおり =====
    static final String[][] X_LINKS = {
            {"御坂峠の今", "search", "御坂峠 OR 御坂トンネル OR 国道137号"}, {"河口湖の雪", "search", "河口湖 雪"},
            {"山梨県防災", "user", "bosaiyamanashi"}, {"甲府河川国道事務所", "user", "mlit_kofu"}, {"道路交通情報センター", "user", "jartic"}};
    static String xUrl(String[] x) {
        try { return "search".equals(x[1]) ? "https://x.com/search?q=" + java.net.URLEncoder.encode(x[2], "UTF-8") + "&f=live" : "https://x.com/" + x[2]; }
        catch (Exception e) { return "https://x.com/"; }
    }
    void openX(String[] x) {
        String u = xUrl(x);
        Log.i(TAG, "X を開く " + u);
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))); }
        catch (Exception e) { android.widget.Toast.makeText(this, "開けるアプリがありません", android.widget.Toast.LENGTH_SHORT).show(); }
    }

    // ===== 雨雲レーダー・積雪 =====
    final ExecutorService rx = Executors.newFixedThreadPool(3);   // 地図の画像を読む（データとは別の道）
    final java.util.Set<String> loading = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    final java.util.List<RadarView> radarViews = new java.util.ArrayList<>();
    java.util.List<Radar.Frame> rainF, snowF;
    int rainIdx = -1, snowIdx = -1;
    boolean showSnow;
    Radar.View radarView = Radar.FULL;
    long radarAt; boolean radarBusy; String radarErr;
    // ルート上の4か所の読み取り（雨：今・1時間先までの一番強い所、雪：今・6時間先までの一番深い所）
    final Map<String, int[]> readRain = new java.util.LinkedHashMap<>(), readSnow = new java.util.LinkedHashMap<>();
    final Map<String, Long> readRainAt = new java.util.HashMap<>(), readSnowAt = new java.util.HashMap<>();

    // 10分ごとに時刻の一覧を読み直し、ルート上の4か所の値を読み取る（force＝読み直すボタン・5分たっていれば）
    void loadRadar(boolean force) {
        long now = System.currentTimeMillis();
        if (radarBusy || now - radarAt < (force ? 5 : 10) * 60_000L) return;
        radarBusy = true;
        rx.execute(() -> {
            String err = null;
            try {
                String ras = null;
                try { ras = TenkiData.get(Radar.RASRF_TIMES); } catch (Exception e) { Log.w(TAG, "レーダー|今後の雨が読めなかった|" + e); }
                java.util.List<Radar.Frame> rf = Radar.rainFrames(TenkiData.get(Radar.N1), TenkiData.get(Radar.N2), ras);
                java.util.List<Radar.Frame> sf = Radar.snowFrames(TenkiData.get(Radar.SNOW_TIMES), now);
                // 雨：一番新しい実況と、その先1時間の予報
                Radar.Frame cur = null; for (Radar.Frame f : rf) if (!f.future) cur = f;
                Map<String, int[]> rr = new java.util.LinkedHashMap<>(); Map<String, Long> rra = new java.util.HashMap<>();
                for (String m : Radar.ROUTE_MARKS) {
                    double[] ll = Radar.mark(m);
                    int c0 = cur == null ? -2 : Radar.at(cur, false, ll[0], ll[1]), mx = c0; long mt = cur == null ? 0 : cur.ms;
                    if (cur != null) Log.i(TAG, "レーダー点|雨|" + m + "|" + cur.base + "/" + cur.valid + "|" + c0);
                    for (Radar.Frame f : rf) if (f.future) { int c = Radar.at(f, false, ll[0], ll[1]); Log.i(TAG, "レーダー点|雨|" + m + "|" + f.key() + "/" + f.valid + "|" + c); if (c > mx) { mx = c; mt = f.ms; } }
                    rr.put(m, new int[]{c0, mx}); rra.put(m, mt);
                    Log.i(TAG, "レーダー|雨|" + m + "|" + (cur == null ? "" : cur.base + "/" + cur.valid) + "|" + c0 + "|" + mx + "|" + mt);
                }
                // 雪：今に一番近い時刻と、その先6時間の予想
                Radar.Frame sc = null; for (Radar.Frame f : sf) if (f.ms <= now + 1800_000L) sc = f;
                Map<String, int[]> ss = new java.util.LinkedHashMap<>(); Map<String, Long> ssa = new java.util.HashMap<>();
                for (String m : Radar.ROUTE_MARKS) {
                    double[] ll = Radar.mark(m);
                    int c0 = sc == null ? -2 : Radar.at(sc, true, ll[0], ll[1]), mx = c0; long mt = sc == null ? 0 : sc.ms;
                    if (sc != null) Log.i(TAG, "レーダー点|雪|" + m + "|" + sc.base + "/" + sc.valid + "|" + c0);
                    for (Radar.Frame f : sf) if (sc != null && f.ms > sc.ms) { int c = Radar.at(f, true, ll[0], ll[1]); Log.i(TAG, "レーダー点|雪|" + m + "|" + f.base + "/" + f.valid + "|" + c); if (c > mx) { mx = c; mt = f.ms; } }
                    ss.put(m, new int[]{c0, mx}); ssa.put(m, mt);
                    Log.i(TAG, "レーダー|雪|" + m + "|" + (sc == null ? "" : sc.base + "/" + sc.valid) + "|" + c0 + "|" + mx + "|" + mt);
                }
                h.post(() -> {
                    rainF = rf; snowF = sf;
                    int ci = -1; for (int i = 0; i < rf.size(); i++) if (!rf.get(i).future) ci = i; rainIdx = ci;
                    int si = -1; for (int i = 0; i < sf.size(); i++) if (sf.get(i).ms <= now + 1800_000L) si = i; snowIdx = si;
                    readRain.clear(); readRain.putAll(rr); readRainAt.clear(); readRainAt.putAll(rra);
                    readSnow.clear(); readSnow.putAll(ss); readSnowAt.clear(); readSnowAt.putAll(ssa);
                    radarErr = null; radarAt = now; radarBusy = false;
                    Log.i(TAG, "レーダー|読んだ|雨 " + rf.size() + "枚・雪 " + sf.size() + "枚");
                    render();
                });
            } catch (Exception e) {
                String m = e.toString();
                h.post(() -> { radarErr = m; radarBusy = false; radarAt = now; Log.w(TAG, "レーダー|読めなかった|" + m); render(); });
            }
        });
    }
    Radar.Frame curFrame() { return curFrame(showSnow); }
    Radar.Frame curFrame(boolean showSnow) {
        if (showSnow) return snowF == null || snowIdx < 0 ? null : snowF.get(snowIdx);
        return rainF == null || rainIdx < 0 ? null : rainF.get(rainIdx);
    }
    RadarView newRadar(Radar.View v, boolean snow) {
        RadarView r = new RadarView(this);
        r.view = v; r.snow = snow; r.frame = curFrame(snow);
        r.onNeed = () -> need(r);
        radarViews.add(r);
        return r;
    }
    final Map<String, Long> failed = new java.util.concurrent.ConcurrentHashMap<>();   // 読めなかった画像は1分おいてから読み直す
    void need(RadarView r) {
        long now = System.currentTimeMillis();
        for (String u : r.needed()) {
            if (Radar.mem(u) != null) continue;
            Long f = failed.get(u); if (f != null && now - f < 60_000L) continue;
            if (!loading.add(u)) continue;
            rx.execute(() -> {
                if (Radar.load(u, u.contains("gsi.go.jp") ? getCacheDir() : null) == null) { failed.put(u, System.currentTimeMillis()); Log.w(TAG, "地図の画像が読めなかった " + u); }
                loading.remove(u);
                h.post(() -> { for (RadarView x : radarViews) x.invalidate(); });
            });
        }
    }
    String frameLabel(Radar.Frame f) { return frameLabel(f, showSnow); }
    String frameLabel(Radar.Frame f, boolean showSnow) {
        if (f == null) return "まだ読めていません";
        return Tenki.fmt("d日 H時mm分", f.ms) + (showSnow ? (f.future ? "の予想" : "の解析") : f.rasrf ? "までの1時間雨量の予報（今後の雨）" : (f.future ? "の予報" : "の実況"));
    }
    // 雨の予報が何時間先まであるか（今の実況から、一番先の予報まで）
    long rainHours() {
        Radar.Frame c = curFrame(false); if (c == null || rainF == null || rainF.isEmpty()) return 1;
        return Math.max(1, Math.round((rainF.get(rainF.size() - 1).ms - c.ms) / 3600_000.0));
    }
    String rainText(int c) { return c == -2 ? "読めない" : c < 0 ? "なし" : Radar.RAIN_LABEL[c] + (Radar.RAIN_WORD[c].isEmpty() ? "" : "（" + Radar.RAIN_WORD[c] + "）"); }
    String snowText(int c) { return c == -2 ? "読めない" : c < 0 ? "なし" : Radar.SNOW_LABEL[c]; }

    // 雨雲（または積雪）のカード。big=true は大きい画面（時間を動かせる）。mode：0＝雨雲だけ、1＝積雪だけ、-1＝切り替えのボタン付き
    View radarCard(boolean big, int mode) { return radarCard(big, mode, big ? radarView : Radar.FULL); }
    View radarCard(boolean big, int mode, Radar.View view) {
        final boolean showSnow = mode < 0 ? this.showSnow : mode == 1;
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(0xFFFFFFFF, 16)); card.setElevation(dp(2)); card.setClipToOutline(true);
        LinearLayout in = new LinearLayout(this); in.setOrientation(LinearLayout.VERTICAL); in.setPadding(dp(14), dp(10), dp(14), dp(6));
        if (mode < 0) {
            // 雨雲／積雪の切り替え
            LinearLayout tabs = new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL);
            tabs.addView(tab("雨雲レーダー", !showSnow, v -> { this.showSnow = false; render(); }), new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1); tp.leftMargin = dp(6);
            tabs.addView(tab("積雪の深さ", showSnow, v -> { this.showSnow = true; render(); }), tp);
            in.addView(tabs);
        } else in.addView(text(showSnow ? "雪の分布図（積雪の深さ）" : "雨雲レーダー", 17, PURPLE, true));
        Radar.Frame f = curFrame(showSnow);
        in.addView(lp(text(frameLabel(f, showSnow) + (radarErr != null ? "　※読めませんでした" : ""), 15, INK, true), mode < 0 ? 8 : 2));
        card.addView(in);
        RadarView r = newRadar(view, showSnow);
        card.addView(r, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout below = new LinearLayout(this); below.setOrientation(LinearLayout.VERTICAL); below.setPadding(dp(14), dp(8), dp(14), dp(12));
        below.addView(text(showSnow ? "色の意味：積雪の深さ（cm）" : "色の意味：1時間に降る雨の量（mm）", 12, QUIET, false));
        if (big) {
            // 時間を動かす
            java.util.List<Radar.Frame> fs = showSnow ? snowF : rainF;
            if (fs != null && !fs.isEmpty()) {
                android.widget.SeekBar sb = new android.widget.SeekBar(this);
                sb.setMax(fs.size() - 1); sb.setProgress(showSnow ? snowIdx : rainIdx);
                TextView lab = text(frameLabel(f, showSnow), 14, QUIET, false);
                sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(android.widget.SeekBar s, int i, boolean u) {
                        if (showSnow) snowIdx = i; else rainIdx = i;
                        r.frame = curFrame(showSnow); r.invalidate(); lab.setText(frameLabel(r.frame, showSnow));
                    }
                    public void onStartTrackingTouch(android.widget.SeekBar s) {}
                    public void onStopTrackingTouch(android.widget.SeekBar s) {}
                });
                below.addView(sb, gap(0));
                LinearLayout ends = new LinearLayout(this); ends.setOrientation(LinearLayout.HORIZONTAL);
                TextView l = text(Tenki.fmt("H:mm", fs.get(0).ms), 12, QUIET, false); ends.addView(l, new LinearLayout.LayoutParams(0, -2, 1));
                TextView rr = text(Tenki.fmt("H:mm", fs.get(fs.size() - 1).ms) + (showSnow ? "（予想）" : "（予報）"), 12, QUIET, false); ends.addView(rr);
                below.addView(ends);
                below.addView(lab);
                LinearLayout btns = new LinearLayout(this); btns.setOrientation(LinearLayout.HORIZONTAL);
                btns.addView(button("▶ 動かす", v -> play(sb, fs.size())), new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -2, 1); bp.leftMargin = dp(6);
                btns.addView(button(radarView == Radar.FULL ? "ルートを大きく" : "全体を見る", v -> { radarView = radarView == Radar.FULL ? Radar.ROUTE : Radar.FULL; render(); }), bp);
                below.addView(btns, gap(6));
            }
        }
        // ルート上の4か所の値
        Map<String, int[]> rd = showSnow ? readSnow : readRain; Map<String, Long> ra = showSnow ? readSnowAt : readRainAt;
        if (!rd.isEmpty()) {
            below.addView(lp(text(showSnow ? "ルート上の積雪（今 → 6時間先までで一番深い）" : "ルート上の雨（今 → " + rainHours() + "時間先までで一番強い）", 14, PURPLE, true), 6));
            for (String m : Radar.ROUTE_MARKS) {
                int[] v = rd.get(m); if (v == null) continue;
                String now = showSnow ? snowText(v[0]) : rainText(v[0]), mx = showSnow ? snowText(v[1]) : rainText(v[1]);
                boolean up = v[1] > v[0];
                LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(text(m, 15, INK, true), new LinearLayout.LayoutParams(dp(92), -2));
                row.addView(text("今 " + now + (up ? "\n→ " + Tenki.fmt("H:mm", ra.get(m)) + " " + mx : ""), 15, v[1] >= 3 ? LV_COLOR[Tenki.RED] : INK, up), new LinearLayout.LayoutParams(0, -2, 1));
                below.addView(row, gap(3));
            }
        }
        if (!big) below.addView(lp(text("押すと大きく・時間を動かせる ›", 14, PURPLE, true), 8));
        card.addView(below);
        if (!big) { View.OnClickListener go = v -> { this.showSnow = showSnow; open("radar"); }; card.setOnClickListener(go); r.setOnClickListener(go); }
        return card;
    }
    TextView tab(String label, boolean on, View.OnClickListener l) {
        TextView t = text(label, 15, on ? 0xFFFFFFFF : PURPLE, true);
        GradientDrawable g = round(on ? PURPLE : 0xFFFFFFFF, 16); g.setStroke(dp(1.5f), PURPLE); t.setBackground(g);
        t.setGravity(Gravity.CENTER); t.setPadding(dp(8), dp(8), dp(8), dp(8)); t.setMinHeight(dp(44));
        t.setOnClickListener(l);
        return t;
    }
    // 古い方から順に1枚ずつ見せる（1枚 0.7秒）
    void play(android.widget.SeekBar sb, int n) {
        for (int i = 0; i < n; i++) { final int k = i; h.postDelayed(() -> sb.setProgress(k), 700L * i); }
    }
    void radarScreen() {
        TextView back = text("‹ 一覧へ戻る", 17, PURPLE, true); back.setPadding(0, dp(4), 0, dp(10));
        back.setOnClickListener(v -> onBackPressed());
        box.addView(back);
        box.addView(radarCard(true, -1));
        box.addView(lp(text("雨雲：気象庁「雨雲の動き」（5分ごとの実況と1時間先までの予報）を10分おきに表示。その先は気象庁「今後の雨」（1時間雨量の予報）で15時間先まで1時間ごと。\n積雪：気象庁「今後の雪」（1時間ごとの解析と6時間先までの予想）。\n点の位置は約1kmの目安です。地図は国土地理院の淡色地図。", 13, QUIET, false), 10));
    }

    // ===== 設定（朝の知らせ） =====
    void settingsScreen() {
        TextView back = text("‹ 一覧へ戻る", 17, PURPLE, true); back.setPadding(0, dp(4), 0, dp(10));
        back.setOnClickListener(v -> onBackPressed());
        box.addView(back);
        box.addView(text("設定", 24, PURPLE, true));
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(0xFFFFFFFF, 14)); c.setPadding(dp(16), dp(12), dp(16), dp(14));
        c.addView(text("朝の知らせ", 18, INK, true));
        c.addView(text("決めた時刻に1回だけ、御坂峠ルートの判定を通知で知らせます。土日と祝日は知らせません。", 14, QUIET, false));
        boolean on = Morning.on(this);
        android.widget.Switch sw = new android.widget.Switch(this); sw.setText("朝の知らせを使う"); sw.setTextSize(16); sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, v) -> {
            p.edit().putBoolean("morning_on", v).apply();
            if (v && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
            Morning.schedule(this); render();
        });
        c.addView(sw, gap(8));
        int m = Morning.minute(this);
        LinearLayout tr = new LinearLayout(this); tr.setOrientation(LinearLayout.HORIZONTAL); tr.setGravity(Gravity.CENTER_VERTICAL);
        tr.addView(button("−10分", v -> setMinute(-10)));
        TextView tv = text(String.format(java.util.Locale.US, "%d:%02d", m / 60, m % 60), 28, INK, true); tv.setGravity(Gravity.CENTER);
        tr.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
        tr.addView(button("＋10分", v -> setMinute(10)));
        c.addView(tr, gap(10));
        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        android.widget.RadioButton r1 = new android.widget.RadioButton(this); r1.setText("黄・赤・灰のときだけ知らせる"); r1.setId(View.generateViewId()); r1.setTextSize(15);
        android.widget.RadioButton r2 = new android.widget.RadioButton(this); r2.setText("毎朝知らせる（緑でも）"); r2.setId(View.generateViewId()); r2.setTextSize(15);
        rg.addView(r1); rg.addView(r2);
        rg.check(Morning.always(this) ? r2.getId() : r1.getId());
        rg.setOnCheckedChangeListener((g, id) -> p.edit().putBoolean("morning_always", id == r2.getId()).apply());
        c.addView(rg, gap(8));
        long next = p.getLong("morning_next", 0);
        c.addView(lp(text(on && next > 0 ? "次の知らせ：" + Tenki.fmt("M月d日(E) H時mm分ごろ", next) : "今は切ってあります", 15, on ? PURPLE : QUIET, true), 8));
        c.addView(lp(button("今すぐ試しに知らせる", v -> ex.execute(() -> { String r = Morning.run(this, true); h.post(() -> android.widget.Toast.makeText(this, r, android.widget.Toast.LENGTH_SHORT).show()); })), 10));
        box.addView(c, gap(10));
        box.addView(lp(text("ホーム画面の小窓：ホーム画面を長押し →「ウィジェット」→「出発前の天気」の「御坂峠ルート」を置くと、アプリを開かなくても判定が見られます（30分ごとに読み直し）。", 14, QUIET, false), 12));
    }
    void setMinute(int d) {
        int m = (Morning.minute(this) + d + 24 * 60) % (24 * 60);
        p.edit().putInt("morning_min", m).apply();
        Morning.schedule(this); render();
    }

    // ===== 詳しい文字（第1段階と同じ書き方。試験もこの文字で照らす） =====
    String fullText(TenkiData.Data d) {
        StringBuilder sb = new StringBuilder();
        sb.append("出発前の天気\n今 ").append(Tenki.fmt("M月d日 H時mm分", d.now)).append("\n");
        if (!d.err.isEmpty()) sb.append(d.err);
        sb.append("\n■ 御坂峠ルート（国道137号・新御坂トンネル）\n");
        routeText(sb, d);
        for (String[] pl : Tenki.PLACES) { sb.append("\n■ ").append(pl[0]).append("（").append(pl[1]).append("）\n"); placeText(sb, d, pl); }
        sb.append("\n■ この先の天気\n");
        Outlook.text(sb, d.pb, d.wk, d.tw, d.ov);
        sb.append("\n情報の元：気象庁（天気予報・警報・注意報・アメダス・早期注意情報・週間天気予報・2週間気温予報・天気概況）、山梨県道路規制情報、日本道路交通情報センター（JARTIC）\n");
        return sb.toString();
    }
    void routeText(StringBuilder sb, TenkiData.Data d) { routeText(sb, d, true); }
    void routeText(StringBuilder sb, TenkiData.Data d, boolean roads) {
        sb.append("正式ルート：").append(Tenki.ROUTE_TEXT).append("\n");
        forecastLines(sb, d.fc, "190020", "49251");
        obsLines(sb, d.obs.get("49251"), d.obs.get("49251"));
        if (!roads) { warnLines(sb, d.wn, "1943000", "富士河口湖町"); return; }
        sb.append("道路規制（山梨県）");
        if (d.rd == null) sb.append("：まだ読めていません\n");
        else {
            sb.append("　").append(when(d.rd.updated)).append(" 更新").append(stale("rd", d.rd.updated)).append("\n");
            if (d.rd.list.isEmpty()) sb.append("　正式ルート上の規制と、ルート周辺の雪・凍結の規制：なし（県の規制 全").append(d.rd.total).append("件のうち）\n");
            else for (Tenki.RoadItem ri : d.rd.list) sb.append("　・").append(ri.line).append(Tenki.roadState(ri, d.now)).append("\n");
        }
        sb.append("道路交通情報（JARTIC・山梨県の一般道）");
        if (d.jt == null) sb.append("：まだ読めていません\n");
        else {
            sb.append("　").append(when(d.jt.time)).append(" 現在").append(stale("jt", d.jt.time)).append("\n");
            if (d.jt.items.isEmpty()) sb.append("　正式ルート上の規制：なし（山梨県の規制 全").append(d.jt.total).append("件のうち）\n");
            else for (String s : d.jt.items) sb.append("　・").append(s).append("\n");
        }
        warnLines(sb, d.wn, "1943000", "富士河口湖町");
    }
    void placeText(StringBuilder sb, TenkiData.Data d, String[] pl) {
        warnLines(sb, d.wn, pl[2], pl[1]);
        forecastLines(sb, d.fc, pl[3], null);
        obsLines(sb, d.obs.get(pl[4]), d.obs.get(pl[5]));
    }

    void forecastLines(StringBuilder sb, Tenki.Forecast fc, String area, String tempPoint) {
        sb.append("予報 ").append(Tenki.areaName(area));
        if (fc == null) { sb.append("：まだ読めていません\n"); return; }
        sb.append("　").append(when(fc.report)).append(" 発表").append(stale("fc", fc.report)).append("\n");
        String[] w = fc.weathers.get(area);
        if (w != null) for (String s : w) sb.append("　").append(s).append("\n");
        long[] pt = fc.ptimes.get(area); String[] pv = fc.pops.get(area);
        if (pt != null) {
            sb.append("　降水確率：");
            for (int k = 0; k < pt.length; k++) { if (k > 0) sb.append("／"); sb.append(Tenki.fmt("d日 H時〜 ", pt[k])).append(pv[k]).append("%"); }
            sb.append("\n");
        }
        if (tempPoint != null && fc.temps.containsKey(tempPoint)) sb.append("　").append(Tenki.amedasName(tempPoint)).append("の気温：").append(fc.temps.get(tempPoint)).append("\n");
    }
    void obsLines(StringBuilder sb, Tenki.Obs t, Tenki.Obs s) {
        if (t == null) { sb.append("アメダス：まだ読めていません\n"); return; }
        sb.append("アメダス ").append(Tenki.amedasName(t.id)).append("　").append(when(t.tempTime)).append(" 観測").append(stale("am", t.tempTime)).append("\n");
        sb.append("　気温 ").append(t.temp).append("℃・1時間降水量 ").append(t.prec1h).append("mm\n");
        if (s == null || !s.hasSnow) { sb.append("雪：まだ読めていません\n"); return; }
        sb.append("雪 ").append(Tenki.amedasName(s.id)).append("　").append(when(s.snowTime)).append(" 観測").append(stale("am", s.snowTime)).append("\n");
        sb.append("　積雪 ").append(s.snow).append("cm・1時間降雪量 ").append(s.snow1h).append("cm・12時間降雪量 ").append(s.snow12h).append("cm\n");
    }
    void warnLines(StringBuilder sb, Tenki.Warn wn, String city, String cityName) {
        sb.append("警報・注意報 ").append(cityName);
        if (wn == null) { sb.append("：まだ読めていません\n"); return; }
        List<String> l = wn.byCity.get(city);
        sb.append("　").append(when(wn.report)).append(" 発表").append(stale("wn", wn.report)).append("\n");
        if (l == null) sb.append("　（この市町村のデータがありません）\n");
        else if (l.isEmpty()) sb.append("　なし\n");
        else for (String s : l) sb.append("　・").append(s).append("\n");
    }
}
