package jp.nippo.unkou;

// 気象庁・山梨県・JARTIC のデータを読む・アプリの中に保存する・判定する（画面・ホーム画面の小窓・朝の知らせで同じものを使う）
//  読み直す間隔：天気予報 30分、警報・注意報 10分、アメダス 10分、道路規制 10分、JARTIC 10分（これより頻繁に読まない）

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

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
import java.util.Map;

public class TenkiData {
    static final String TAG = "tenki";
    // ov＝天気概況、pb＝早期注意情報、tw＝2週間気温予報（甲府）。週間天気予報は fc の中にある
    static final String[] SRC = {"fc", "wn", "am", "rd", "jt", "ov", "pb", "tw"};
    static final int[] EVERY_MIN = {30, 10, 10, 10, 10, 30, 30, 60};
    static final Object LOCK = new Object();   // 画面・小窓・知らせが同時に読まないように

    final Context c;
    final SharedPreferences p;
    String testFail = "";   // 試験用：読み先をわざと失敗させる（例 "fc,wn,am,rd,jt"）

    TenkiData(Context c) { this.c = c.getApplicationContext(); p = this.c.getSharedPreferences("tenki", Context.MODE_PRIVATE); }

    File file(String key) { return new File(c.getFilesDir(), key + ".json"); }
    String load(String key) { try (InputStream in = new FileInputStream(file(key))) { return readAll(in); } catch (Exception e) { return null; } }
    void save(String key, String s) { try (FileOutputStream o = new FileOutputStream(file(key))) { o.write(s.getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {} }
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

    // 読み直しの時期が来たものだけ読み直す。now5=true（「読み直す」ボタン）なら、前に読んでから5分たったものを読み直す
    boolean refreshDue(boolean now5) {
        synchronized (LOCK) {
            boolean changed = false;
            long now = System.currentTimeMillis();
            for (int i = 0; i < SRC.length; i++) {
                String k = SRC[i];
                long last = p.getLong("try_" + k, 0);
                if (now - last < (now5 ? 5 : EVERY_MIN[i]) * 60_000L) continue;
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
    }
    String fetch(String k) throws Exception {
        if (java.util.Arrays.asList(testFail.split(",")).contains(k)) throw new Exception("試験のためわざと失敗");
        switch (k) {
            case "fc": { String s = get(Tenki.FORECAST); Tenki.forecast(s); return s; }
            case "wn": { String s = get(Tenki.WARNING); Tenki.warning(s); return s; }
            case "ov": { String s = get(Outlook.OVERVIEW); Outlook.overview(s); return s; }
            case "pb": { String s = get(Outlook.PROB); Outlook.prob(s); return s; }
            case "tw": { String s = get(Outlook.TWOWEEK); Outlook.two(s); return s; }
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

    static class Data {
        Tenki.Forecast fc; Tenki.Warn wn; Tenki.Road rd; Tenki.Jartic jt;
        Outlook.Week wk; Outlook.Overview ov; Outlook.Prob pb; Outlook.Two tw;
        Map<String, Tenki.Obs> obs = new java.util.HashMap<>();
        String err = "";
        long now;
        boolean fFc, fWn, fRd, fJt;
        Map<String, Tenki.Judge> place = new LinkedHashMap<>();
        Tenki.Judge route;
    }
    boolean fresh(String k, long now, long maxMs) { long ok = p.getLong("ok_" + k, 0); return ok > 0 && now - ok <= maxMs; }
    long lastOk() { long m = 0; for (String k : SRC) m = Math.max(m, p.getLong("ok_" + k, 0)); return m; }

    Data loadAll() {
        Data d = new Data();
        d.now = System.currentTimeMillis();
        try { String s = load("fc"); if (s != null) d.fc = Tenki.forecast(s); } catch (Exception e) { d.err += "天気予報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("fc"); if (s != null) d.wk = Outlook.week(s); } catch (Exception e) { d.err += "週間天気予報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("ov"); if (s != null) d.ov = Outlook.overview(s); } catch (Exception e) { d.err += "天気概況の読み取りに失敗：" + e + "\n"; }
        try { String s = load("pb"); if (s != null) d.pb = Outlook.prob(s); } catch (Exception e) { d.err += "早期注意情報の読み取りに失敗：" + e + "\n"; }
        try { String s = load("tw"); if (s != null) d.tw = Outlook.two(s); } catch (Exception e) { d.err += "2週間気温予報の読み取りに失敗：" + e + "\n"; }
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
}
