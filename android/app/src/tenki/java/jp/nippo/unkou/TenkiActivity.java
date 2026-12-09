package jp.nippo.unkou;

// 自分専用お天気アプリの画面（第1段階：データを読む部分だけ。画面は文字だけ）
//  ・開いたとき、まずアプリの中に保存した前回の値を出し、それから読み直しの時期が来たものだけ読み直す
//  ・読み直す間隔：天気予報 30分、警報・注意報 10分、アメダス 10分、道路規制 10分（これより頻繁に読まない）
//  ・どの値にも「どのデータの何時の値か」を出す。読めなかったときは「○時○分のデータ（更新できません）」と出す
//  ・位置情報（GPS）は使わない。通知は出さない

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TenkiActivity extends Activity {
    static final String TAG = "tenki";
    // 読み直す間隔（分）
    static final String[] SRC = {"fc", "wn", "am", "rd", "jt"};
    static final int[] EVERY_MIN = {30, 10, 10, 10, 10};

    SharedPreferences p;
    TextView body;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService ex = Executors.newSingleThreadExecutor();
    boolean visible;

    int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("tenki", MODE_PRIVATE);
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(40)); box.setBackgroundColor(0xFFFFFFFF);
        sv.addView(box); setContentView(sv);
        if (Build.VERSION.SDK_INT >= 35) box.setOnApplyWindowInsetsListener((v, ins) -> { android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(dp(14), dp(14) + s.top, dp(14), dp(40) + s.bottom); return ins; });
        body = new TextView(this); body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16); body.setTextColor(0xFF1A1A1A);
        body.setLineSpacing(0, 1.15f); body.setTextIsSelectable(true);
        box.addView(body);
    }

    @Override protected void onResume() { super.onResume(); visible = true; render(); tick.run(); }
    @Override protected void onPause() { super.onPause(); visible = false; h.removeCallbacks(tick); }

    // 1分ごとに、読み直しの時期が来たものだけ読み直す（画面を出している間だけ）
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
                String[] f = Tenki.amedasFile(latest);
                JSONObject o = new JSONObject(); o.put("latest", t);
                for (String id : Tenki.AMEDAS_IDS) {
                    String s = get(String.format(Tenki.AMEDAS_POINT, id, f[0], f[1]));
                    Tenki.amedas(id, s);
                    o.put(id, s);
                }
                return o.toString();
            }
        }
        throw new Exception("知らない読み先 " + k);
    }

    // ===== 文字にする =====
    String when(long ms) { return ms == 0 ? "?" : Tenki.fmt("d日 H時mm分", ms); }
    String stale(String k, long dataTime) {
        return p.getBoolean("fail_" + k, false) ? "　※" + Tenki.fmt("d日 H時mm分", dataTime) + "のデータ（更新できません）" : "";
    }

    void render() {
        StringBuilder sb = new StringBuilder();
        sb.append("出発前の天気（文字だけの試しの画面）\n今 ").append(Tenki.fmt("M月d日 H時mm分", System.currentTimeMillis())).append("\n");
        Tenki.Forecast fc = null; Tenki.Warn wn = null; Tenki.Road rd = null; Tenki.Jartic jt = null;
        java.util.Map<String, Tenki.Obs> obs = new java.util.HashMap<>();
        String err = "";
        try { String s = load("fc"); if (s != null) fc = Tenki.forecast(s); } catch (Exception e) { err += "天気予報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("wn"); if (s != null) wn = Tenki.warning(s); } catch (Exception e) { err += "警報・注意報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("rd"); if (s != null) rd = Tenki.road(s); } catch (Exception e) { err += "道路規制の読み取りに失敗：" + e + "\n"; }
        try { String s = load("jt"); if (s != null) { JSONObject o = new JSONObject(s); jt = Tenki.jartic(o.getString("offer"), o.getString("r19")); } } catch (Exception e) { err += "道路交通情報（JARTIC）の読み取りに失敗：" + e + "\n"; }
        try { String s = load("am"); if (s != null) { JSONObject o = new JSONObject(s); for (String id : Tenki.AMEDAS_IDS) if (o.has(id)) obs.put(id, Tenki.amedas(id, o.getString(id))); } }
        catch (Exception e) { err += "アメダスの読み取りに失敗：" + e + "\n"; }
        if (!err.isEmpty()) sb.append(err);

        // 御坂峠ルート
        sb.append("\n■ 御坂峠ルート（国道137号・新御坂トンネル）\n");
        sb.append("正式ルート：").append(Tenki.ROUTE_TEXT).append("\n");
        forecastLines(sb, fc, "190020", "49251");
        obsLines(sb, obs.get("49251"), obs.get("49251"));
        sb.append("道路規制（山梨県）");
        if (rd == null) sb.append("：まだ読めていません\n");
        else {
            sb.append("　").append(when(rd.updated)).append(" 更新").append(stale("rd", rd.updated)).append("\n");
            if (rd.items.isEmpty()) sb.append("　正式ルート上の規制と、ルート周辺の雪・凍結の規制：なし（県の規制 全").append(rd.total).append("件のうち）\n");
            else for (String s : rd.items) sb.append("　・").append(s).append("\n");
        }
        sb.append("道路交通情報（JARTIC・山梨県の一般道）");
        if (jt == null) sb.append("：まだ読めていません\n");
        else {
            sb.append("　").append(when(jt.time)).append(" 現在").append(stale("jt", jt.time)).append("\n");
            if (jt.items.isEmpty()) sb.append("　正式ルート上の規制：なし（山梨県の規制 全").append(jt.total).append("件のうち）\n");
            else for (String s : jt.items) sb.append("　・").append(s).append("\n");
        }
        warnLines(sb, wn, "1943000", "富士河口湖町");

        // 関係地6か所
        for (String[] pl : Tenki.PLACES) {
            sb.append("\n■ ").append(pl[0]).append("（").append(pl[1]).append("）\n");
            warnLines(sb, wn, pl[2], pl[1]);
            forecastLines(sb, fc, pl[3], null);
            obsLines(sb, obs.get(pl[4]), obs.get(pl[5]));
        }
        sb.append("\n情報の元：気象庁（天気予報・警報・注意報・アメダス）、山梨県道路規制情報、日本道路交通情報センター（JARTIC）\n");
        String text = sb.toString();
        body.setText(text);
        for (String line : text.split("\n")) Log.i(TAG, "画面|" + line);
        Log.i(TAG, "画面おわり");
    }

    void forecastLines(StringBuilder sb, Tenki.Forecast fc, String area, String tempPoint) {
        sb.append("予報 ").append(Tenki.areaName(area));
        if (fc == null) { sb.append("：まだ読めていません\n"); return; }
        sb.append("　").append(when(fc.report)).append(" 発表").append(stale("fc", fc.report)).append("\n");
        String[] w = fc.weathers.get(area);
        if (w != null) for (String s : w) sb.append("　").append(s).append("\n");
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
