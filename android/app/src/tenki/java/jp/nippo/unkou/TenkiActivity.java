package jp.nippo.unkou;

// 自分専用お天気アプリの画面
//  ①一覧：一番上に御坂峠ルートの色（赤・黄・緑・灰）と理由、その下に6か所のカード。色の横に必ず理由を文字で出す
//  ②③詳しい画面：カードを押すと、予報・警報・アメダス・道路規制をデータの時刻つきで出す（戻るボタンで①へ）
//  ・開いたとき、まずアプリの中に保存した前回の値を出し、それから読み直しの時期が来たものだけ読み直す
//  ・読み直す間隔：天気予報 30分、警報・注意報 10分、アメダス 10分、道路規制 10分、JARTIC 10分（これより頻繁に読まない）
//  ・位置情報（GPS）は使わない。通知は出さない

import android.app.Activity;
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
    static final String[] SRC = {"fc", "wn", "am", "rd", "jt"};
    static final int[] EVERY_MIN = {30, 10, 10, 10, 10};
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
    // 試験用：読み先をわざと失敗させる（例 "fc,wn,am,rd,jt"）。データが読めないときに「緑」ではなく「灰」になるかを試すため（指示書の第2段階の確かめ方）
    String testFail = "";

    int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("tenki", MODE_PRIVATE);
        if (getIntent() != null) {
            String f = getIntent().getStringExtra("test_fail"); if (f != null) testFail = f;
            detail = getIntent().getStringExtra("open");   // 試験で詳しい画面を開くため（"route" か地点の名前）
        }
        sv = new ScrollView(this); sv.setBackgroundColor(BG);
        box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(40));
        sv.addView(box); setContentView(sv);
        if (Build.VERSION.SDK_INT >= 35) box.setOnApplyWindowInsetsListener((v, ins) -> { android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(dp(14), dp(14) + s.top, dp(14), dp(40) + s.bottom); return ins; });
    }

    @Override protected void onResume() { super.onResume(); visible = true; render(); tick.run(); }
    @Override protected void onPause() { super.onPause(); visible = false; h.removeCallbacks(tick); }
    @Override public void onBackPressed() { if (detail != null) { detail = null; render(); sv.scrollTo(0, 0); } else super.onBackPressed(); }

    final Runnable tick = new Runnable() { public void run() {
        h.removeCallbacks(this);
        ex.execute(() -> { boolean changed = refreshDue(); h.post(() -> { if (changed) render(); }); });
        if (visible) h.postDelayed(this, 60_000);
    }};

    // ===== 読む・保存する =====
    File file(String key) { return new File(getFilesDir(), key + ".json"); }
    String load(String key) {
        try (InputStream in = new FileInputStream(file(key))) { return readAll(in); } catch (Exception e) { return null; }
    }
    void save(String key, String s) {
        try (FileOutputStream o = new FileOutputStream(file(key))) { o.write(s.getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
    }
    static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }
    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(20000);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code + " " + url);
            try (InputStream in = c.getInputStream()) { return readAll(in); }
        } finally { c.disconnect(); }
    }

    boolean refreshDue() {
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (int i = 0; i < SRC.length; i++) {
            String k = SRC[i];
            long last = p.getLong("try_" + k, 0);
            if (now - last < EVERY_MIN[i] * 60_000L) continue;
            p.edit().putLong("try_" + k, now).apply();
            try {
                String s = fetch(k);
                save(k, s);
                p.edit().putLong("ok_" + k, now).putBoolean("fail_" + k, false).apply();
                Log.i(TAG, "読んだ " + k);
            } catch (Exception e) {
                p.edit().putBoolean("fail_" + k, true).apply();
                Log.w(TAG, "読めなかった " + k + "：" + e);
            }
            changed = true;
        }
        return changed;
    }
    String fetch(String k) throws Exception {
        if (java.util.Arrays.asList(testFail.split(",")).contains(k)) throw new Exception("試験のためわざと失敗");
        switch (k) {
            case "fc": { String s = get(Tenki.FORECAST); Tenki.forecast(s); return s; }
            case "wn": { String s = get(Tenki.WARNING); Tenki.warning(s); return s; }
            case "rd": { String s = get(Tenki.ROAD); Tenki.road(s); return s; }
            case "jt": {
                // JARTIC の画面と同じく、時刻を付けて読む（付けないと、途中の置き場に残った古い版が返ることがある。2026-12-09 の試験で5分古い版が返った）
                String t = new JSONObject(get(Tenki.JARTIC_TARGET + "?_=" + System.currentTimeMillis())).getString("target");
                String offer = get(String.format(Tenki.JARTIC_OFFER, t)), body = get(String.format(Tenki.JARTIC_R19, t));
                Log.i(TAG, "JARTIC の版 " + t);
                Tenki.jartic(offer, body);
                JSONObject o = new JSONObject(); o.put("target", t); o.put("offer", offer); o.put("r19", body);
                return o.toString();
            }
            case "am": {
                String t = get(Tenki.AMEDAS_TIME).trim();
                long latest = Tenki.iso(t);
                if (latest == 0) throw new Exception("アメダスの最新時刻が読めない：" + t);
                JSONObject o = new JSONObject(); o.put("latest", t);
                for (String id : Tenki.AMEDAS_IDS) {
                    String[] f = Tenki.amedasFile(latest);
                    String s = get(String.format(Tenki.AMEDAS_POINT, id, f[0], f[1]));
                    Tenki.amedas(id, s);
                    o.put(id, s);
                    // 凍結の目安（直近6時間）のため、1つ前と2つ前の3時間区切りのファイルも読む
                    JSONArray prev = new JSONArray();
                    for (int back = 1; back <= 2; back++) { String[] g = Tenki.amedasFile(latest, back); prev.put(get(String.format(Tenki.AMEDAS_POINT, id, g[0], g[1]))); }
                    o.put(id + "_prev", prev);
                }
                return o.toString();
            }
        }
        throw new Exception("知らない読み先 " + k);
    }

    // ===== 読み込んだデータをまとめる =====
    static class Data {
        Tenki.Forecast fc; Tenki.Warn wn; Tenki.Road rd; Tenki.Jartic jt;
        Map<String, Tenki.Obs> obs = new java.util.HashMap<>();
        String err = "";
        long now;
        boolean fFc, fWn, fRd, fJt;
        Map<String, Tenki.Judge> place = new LinkedHashMap<>();
        Tenki.Judge route;
    }
    boolean fresh(String k, long now, long maxMs) { long ok = p.getLong("ok_" + k, 0); return ok > 0 && now - ok <= maxMs; }

    Data loadAll() {
        Data d = new Data();
        d.now = System.currentTimeMillis();
        try { String s = load("fc"); if (s != null) d.fc = Tenki.forecast(s); } catch (Exception e) { d.err += "天気予報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("wn"); if (s != null) d.wn = Tenki.warning(s); } catch (Exception e) { d.err += "警報・注意報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("rd"); if (s != null) d.rd = Tenki.road(s); } catch (Exception e) { d.err += "道路規制の読み取りに失敗：" + e + "\n"; }
        try { String s = load("jt"); if (s != null) { JSONObject o = new JSONObject(s); d.jt = Tenki.jartic(o.getString("offer"), o.getString("r19")); } } catch (Exception e) { d.err += "道路交通情報（JARTIC）の読み取りに失敗：" + e + "\n"; }
        try { String s = load("am"); if (s != null) { JSONObject o = new JSONObject(s);
            for (String id : Tenki.AMEDAS_IDS) if (o.has(id)) {
                Tenki.Obs ob = Tenki.amedas(id, o.getString(id));
                JSONArray prev = o.optJSONArray(id + "_prev");
                if (prev != null) for (int i = 0; i < prev.length(); i++) Tenki.addHourly(ob, new JSONObject(prev.getString(i)));
                d.obs.put(id, ob);
            } } }
        catch (Exception e) { d.err += "アメダスの読み取りに失敗：" + e + "\n"; }
        // 予報・警報は6時間、道路規制・JARTIC は1時間、アプリが読めていなければ「取れていない」（データ自体の時刻は、変化が無いと古いままのことがあるので使わない）
        d.fFc = fresh("fc", d.now, 6 * 3600_000L); d.fWn = fresh("wn", d.now, 6 * 3600_000L);
        d.fRd = fresh("rd", d.now, 3600_000L); d.fJt = fresh("jt", d.now, 3600_000L);
        for (String[] pl : Tenki.PLACES)
            d.place.put(pl[0], Tenki.judgePlace(pl, d.fc, d.fFc, d.wn, d.fWn, d.obs.get(pl[4]), d.obs.get(pl[5]), d.now));
        d.route = Tenki.judgeRoute(d.place.get("積地"), d.place.get("卸地"), d.rd, d.fRd, d.jt, d.fJt, d.now);
        return d;
    }

    // ===== 画面 =====
    String when(long ms) { return ms == 0 ? "?" : Tenki.fmt("d日 H時mm分", ms); }
    String stale(String k, long dataTime) {
        return p.getBoolean("fail_" + k, false) ? "　※" + Tenki.fmt("d日 H時mm分", dataTime) + "のデータ（更新できません）" : "";
    }

    void render() {
        Data d = loadAll();
        // 試験のため、全部の詳しい文字と判定をログに出す（画面に出すのは一覧か、押した所の詳しい画面）
        String full = fullText(d);
        for (String line : full.split("\n")) Log.i(TAG, "画面|" + line);
        Log.i(TAG, "判定の時刻|" + d.now);
        Log.i(TAG, "判定|御坂峠ルート|" + Tenki.LEVEL_NAME[d.route.level] + "|" + String.join("；", d.route.reasons()));
        for (Map.Entry<String, Tenki.Judge> e : d.place.entrySet())
            Log.i(TAG, "判定|" + e.getKey() + "|" + Tenki.LEVEL_NAME[e.getValue().level] + "|" + String.join("；", e.getValue().reasons()));
        Log.i(TAG, "画面おわり");

        box.removeAllViews();
        if (detail == null) list(d); else detailScreen(d, detail);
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
    void list(Data d) {
        box.addView(text("出発前の天気", 24, PURPLE, true));
        box.addView(text(Tenki.fmt("M月d日(E) H時mm分", d.now) + " 現在", 15, QUIET, false));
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

        // 8か所（積地・卸地を先に、次にふだん寄る所）
        String[] order = {"積地", "卸地", "KFKマシンセンター", "国母パナソニック", "車庫", "会社", "自宅", "実家"};
        for (String name : order) for (String[] pl : Tenki.PLACES) if (pl[0].equals(name)) box.addView(placeCard(d, pl), gap(10));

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
    View popStrip(Data d, String area, String label) {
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

    View placeCard(Data d, String[] pl) {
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
    void detailScreen(Data d, String what) {
        TextView back = text("‹ 一覧へ戻る", 17, PURPLE, true); back.setPadding(0, dp(4), 0, dp(10));
        back.setOnClickListener(v -> onBackPressed());
        box.addView(back);
        Tenki.Judge j; String title;
        StringBuilder sb = new StringBuilder();
        if ("route".equals(what)) {
            j = d.route; title = "御坂峠ルート";
            routeText(sb, d);
            sb.append("\n雪の分布図（気象庁「今後の雪」）は、まだこのアプリに入っていません。峠の雪は河口湖のアメダスと予報で見てください。\n");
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
        box.addView(sectioned(sb.toString()), gap(10));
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
    String sources(Data d) {
        StringBuilder s = new StringBuilder("データの時刻：");
        s.append("予報 ").append(d.fc == null ? "?" : when(d.fc.report) + "発表");
        s.append("／警報 ").append(d.wn == null ? "?" : when(d.wn.report) + "発表");
        Tenki.Obs k = d.obs.get("49142"); s.append("／アメダス ").append(k == null ? "?" : when(k.tempTime) + "観測");
        s.append("／JARTIC ").append(d.jt == null ? "?" : when(d.jt.time) + "現在");
        s.append("\n情報の元：気象庁（天気予報・警報・注意報・アメダス）、山梨県道路規制情報、日本道路交通情報センター（JARTIC）");
        return s.toString();
    }

    // ===== 詳しい文字（第1段階と同じ書き方。試験もこの文字で照らす） =====
    String fullText(Data d) {
        StringBuilder sb = new StringBuilder();
        sb.append("出発前の天気\n今 ").append(Tenki.fmt("M月d日 H時mm分", d.now)).append("\n");
        if (!d.err.isEmpty()) sb.append(d.err);
        sb.append("\n■ 御坂峠ルート（国道137号・新御坂トンネル）\n");
        routeText(sb, d);
        for (String[] pl : Tenki.PLACES) { sb.append("\n■ ").append(pl[0]).append("（").append(pl[1]).append("）\n"); placeText(sb, d, pl); }
        sb.append("\n情報の元：気象庁（天気予報・警報・注意報・アメダス）、山梨県道路規制情報、日本道路交通情報センター（JARTIC）\n");
        return sb.toString();
    }
    void routeText(StringBuilder sb, Data d) {
        sb.append("正式ルート：").append(Tenki.ROUTE_TEXT).append("\n");
        forecastLines(sb, d.fc, "190020", "49251");
        obsLines(sb, d.obs.get("49251"), d.obs.get("49251"));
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
    void placeText(StringBuilder sb, Data d, String[] pl) {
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
