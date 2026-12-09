package jp.nippo.unkou;

// 自分専用お天気アプリ：気象庁と山梨県の公開データを読んで、関係地6か所と御坂峠ルートの値を文字で並べる（第1段階：画面は文字だけ）
//  データの形は 2026-12-06・12-08 に実物を開いて確かめた（指示書「自分専用お天気アプリ 指示書」のデータ源1・2）

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

public class Tenki {
    // 読む先（気象庁・山梨県）
    static final String FORECAST = "https://www.jma.go.jp/bosai/forecast/data/forecast/190000.json";
    static final String WARNING = "https://www.jma.go.jp/bosai/warning/data/r8/190000.json";
    static final String AMEDAS_TIME = "https://www.jma.go.jp/bosai/amedas/data/latest_time.txt";
    static final String AMEDAS_POINT = "https://www.jma.go.jp/bosai/amedas/data/point/%s/%s_%s.json";
    static final String ROAD = "https://www.pref.yamanashi.jp/dourokisei/kisei_data.json";
    // 日本道路交通情報センター（JARTIC）の「道路交通情報Now!!」が読んでいるデータ（2026-12-08 に山梨県の地図の画面で確かめた）
    //  target.json に最新の版（例 202612082032）→ その版の offer.json（何時現在か）と d/301/R19.json（山梨県の一般道の規制）
    static final String JARTIC_TARGET = "https://www.jartic.or.jp/d/traffic_info/r1/target.json";
    static final String JARTIC_OFFER = "https://www.jartic.or.jp/d/traffic_info/r1/%s/d/offer.json";
    static final String JARTIC_R19 = "https://www.jartic.or.jp/d/traffic_info/r1/%s/d/301/R19.json";

    // 関係地6か所（名前・市町村・気象庁の市町村コード・予報の地域コード・気温を見るアメダス・雪を見るアメダス）
    //  位置は市町村の単位だけを持つ（番地や緯度経度はアプリに入れない）
    static final String[][] PLACES = {
            {"実家", "韮崎市", "1920700", "190010", "49086", "49142"},
            {"自宅", "南アルプス市", "1920800", "190010", "49086", "49142"},
            {"会社", "甲斐市", "1921000", "190010", "49142", "49142"},
            {"車庫", "南アルプス市", "1920800", "190010", "49142", "49142"},
            {"積地", "笛吹市", "1921100", "190010", "49142", "49142"},
            {"卸地", "富士河口湖町", "1943000", "190020", "49251", "49251"},
    };
    static final String[] AMEDAS_IDS = {"49086", "49142", "49251"};
    static String amedasName(String id) {
        switch (id) { case "49086": return "韮崎"; case "49142": return "甲府"; case "49251": return "河口湖"; }
        return id;
    }
    static String areaName(String code) { return "190010".equals(code) ? "中・西部" : "190020".equals(code) ? "東部・富士五湖" : code; }

    // 警報・注意報の code と名前。気象庁の警報・注意報のページ（https://www.jma.go.jp/bosai/warning/）の中にある表から写した（2026-12-08）
    static final Map<String, String> KIND = new LinkedHashMap<>();
    static {
        String[] t = {"10", "レベル２大雨注意報", "12", "大雪注意報", "13", "風雪注意報", "14", "雷注意報", "15", "強風注意報", "16", "波浪注意報",
                "17", "融雪注意報", "19", "レベル２高潮注意報", "20", "濃霧注意報", "21", "乾燥注意報", "22", "なだれ注意報", "23", "低温注意報",
                "24", "霜注意報", "25", "着氷注意報", "26", "着雪注意報", "29", "レベル２土砂災害注意報", "32", "暴風雪特別警報",
                "33", "レベル５大雨特別警報", "35", "暴風特別警報", "36", "大雪特別警報", "37", "波浪特別警報", "38", "レベル５高潮特別警報",
                "39", "レベル５土砂災害特別警報", "43", "レベル４大雨危険警報", "48", "レベル４高潮危険警報", "49", "レベル４土砂災害危険警報",
                "03", "レベル３大雨警報", "09", "レベル３土砂災害警報", "08", "レベル３高潮警報", "05", "暴風警報", "02", "暴風雪警報",
                "06", "大雪警報", "07", "波浪警報"};
        for (int i = 0; i < t.length; i += 2) KIND.put(t[i], t[i + 1]);
    }
    static String kindName(String code) {
        String n = KIND.get(code);
        return n != null ? n : "不明な警報・注意報（code " + code + "）";
    }

    static final TimeZone JST = TimeZone.getTimeZone("Asia/Tokyo");
    static String fmt(String pattern, long ms) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.JAPAN); f.setTimeZone(JST); return f.format(new Date(ms));
    }
    // "2026-12-08T05:00:00+09:00" → ミリ秒
    static long iso(String s) {
        try { SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US); return f.parse(s).getTime(); }
        catch (Exception e) { return 0; }
    }
    // アメダスの行の名前 "20261208081000"（日本時間）→ ミリ秒
    static long amedasKey(String s) {
        try { SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US); f.setTimeZone(JST); return f.parse(s).getTime(); }
        catch (Exception e) { return 0; }
    }

    // アメダスの最新時刻から、読むファイルの日付と3時間区切りの頭（00・03…21）を出す
    static String[] amedasFile(long latest) {
        String ymd = fmt("yyyyMMdd", latest);
        int h = Integer.parseInt(fmt("H", latest));
        return new String[]{ymd, String.format(Locale.US, "%02d", h / 3 * 3)};
    }

    // ===== 天気予報 =====
    static class Forecast { long report; Map<String, List<String>> days = new LinkedHashMap<>(); Map<String, String[]> weathers = new LinkedHashMap<>(); Map<String, String> temps = new LinkedHashMap<>(); }
    static Forecast forecast(String body) throws Exception {
        JSONArray a = new JSONArray(body);
        JSONObject f = a.getJSONObject(0);
        Forecast r = new Forecast();
        r.report = iso(f.getString("reportDatetime"));
        JSONArray ts = f.getJSONArray("timeSeries");
        // 1つ目：天気の文（今日・明日…）
        JSONObject t0 = ts.getJSONObject(0);
        JSONArray td = t0.getJSONArray("timeDefines");
        JSONArray areas = t0.getJSONArray("areas");
        for (int i = 0; i < areas.length(); i++) {
            JSONObject ar = areas.getJSONObject(i);
            String code = ar.getJSONObject("area").getString("code");
            JSONArray w = ar.getJSONArray("weathers");
            String[] lines = new String[w.length()];
            for (int k = 0; k < w.length(); k++) lines[k] = fmt("d日(E)", iso(td.getString(k))) + "　" + w.getString(k).replace("　", " ").trim();
            r.weathers.put(code, lines);
        }
        // 3つ目：甲府・河口湖の気温。その日の 9時 の値が「日中の最高」、0時 の値が「朝の最低」（発表した日の朝の最低は、気象庁のページと同じく出さない）
        //  2026-12-08 5時発表の版で、気象庁のページ（今日：朝の最低 -・日中の最高 21／明日：11・12）と同じになることを確かめた
        if (ts.length() > 2) {
            JSONObject t2 = ts.getJSONObject(2);
            JSONArray td2 = t2.getJSONArray("timeDefines");
            String reportDay = fmt("yyyyMMdd", r.report);
            JSONArray ar2 = t2.getJSONArray("areas");
            for (int i = 0; i < ar2.length(); i++) {
                JSONObject ar = ar2.getJSONObject(i);
                String code = ar.getJSONObject("area").getString("code");
                JSONArray temps = ar.getJSONArray("temps");
                Map<String, String[]> byDay = new LinkedHashMap<>();
                for (int k = 0; k < td2.length() && k < temps.length(); k++) {
                    long t = iso(td2.getString(k));
                    String day = fmt("yyyyMMdd", t), hh = fmt("HH", t);
                    String[] mm = byDay.get(day); if (mm == null) { mm = new String[]{"-", "-", fmt("d日", t)}; byDay.put(day, mm); }
                    if ("09".equals(hh)) mm[1] = temps.getString(k);
                    else if ("00".equals(hh) && !day.equals(reportDay)) mm[0] = temps.getString(k);
                }
                StringBuilder sb = new StringBuilder();
                for (String[] mm : byDay.values()) { if (sb.length() > 0) sb.append("／"); sb.append(mm[2]).append(" 朝の最低 ").append(mm[0]).append("℃・日中の最高 ").append(mm[1]).append("℃"); }
                r.temps.put(code, sb.toString());
            }
        }
        return r;
    }

    // ===== 警報・注意報 =====
    static class Warn { long report; Map<String, List<String>> byCity = new LinkedHashMap<>(); }
    static Warn warning(String body) throws Exception {
        JSONArray a = new JSONArray(body);
        Warn r = new Warn();
        // 配列は情報の種類ごと（VPWW55 など）。全部を合わせて、市町村ごとに今出ているものを集める
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.getJSONObject(i);
            r.report = Math.max(r.report, iso(e.optString("reportDatetime")));
            JSONObject w = e.optJSONObject("warning"); if (w == null) continue;
            JSONArray c20 = w.optJSONArray("class20Items"); if (c20 == null) continue;
            for (int k = 0; k < c20.length(); k++) {
                JSONObject it = c20.getJSONObject(k);
                String city = it.optString("areaCode");
                List<String> l = r.byCity.get(city); if (l == null) { l = new ArrayList<>(); r.byCity.put(city, l); }
                JSONArray kinds = it.optJSONArray("kinds"); if (kinds == null) continue;
                for (int m = 0; m < kinds.length(); m++) {
                    JSONObject kd = kinds.getJSONObject(m);
                    String st = kd.optString("status"), code = kd.optString("code");
                    if (code.isEmpty() || "解除".equals(st) || "発表警報・注意報はなし".equals(st)) continue;
                    String s = kindName(code) + "（" + st + "）";
                    if (!l.contains(s)) l.add(s);
                }
            }
        }
        return r;
    }

    // ===== アメダス =====
    static class Obs { String id; long tempTime, snowTime; String temp = "-", prec1h = "-", snow = "-", snow1h = "-", snow12h = "-"; boolean hasSnow; }
    static String v(JSONObject row, String key) {
        JSONArray x = row.optJSONArray(key);
        if (x == null || x.isNull(0)) return "-";
        double d = x.optDouble(0);
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
    static Obs amedas(String id, String body) throws Exception {
        JSONObject o = new JSONObject(body);
        Obs r = new Obs(); r.id = id;
        String lastTemp = null, lastSnow = null;
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next(); JSONObject row = o.getJSONObject(k);
            if (row.has("temp") && (lastTemp == null || k.compareTo(lastTemp) > 0)) lastTemp = k;
            if (row.has("snow") && (lastSnow == null || k.compareTo(lastSnow) > 0)) lastSnow = k;
        }
        if (lastTemp != null) { JSONObject row = o.getJSONObject(lastTemp); r.tempTime = amedasKey(lastTemp); r.temp = v(row, "temp"); r.prec1h = v(row, "precipitation1h"); }
        if (lastSnow != null) { JSONObject row = o.getJSONObject(lastSnow); r.hasSnow = true; r.snowTime = amedasKey(lastSnow); r.snow = v(row, "snow"); r.snow1h = v(row, "snow1h"); r.snow12h = v(row, "snow12h"); }
        return r;
    }

    // ===== 道路規制（山梨県） =====
    static class Road { long updated; List<String> items = new ArrayList<>(); int total; }
    static final String[] SNOW_WORDS = {"雪", "凍結", "積雪", "チェーン", "スタッドレス"};
    static String kubunName(String k) {
        switch (k) { case "11": return "災害"; case "12": return "工事"; case "13": return "雨量規制"; case "14": return "冬期閉鎖"; case "15": return "イベント"; case "16": return "その他"; }
        return "区分" + k;
    }
    static Road road(String body) throws Exception {
        JSONArray a = new JSONArray(body);
        Road r = new Road();
        r.updated = a.getJSONObject(0).optLong("last_updated") * 1000L;
        r.total = a.length() - 1;
        for (int i = 1; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            String rosen = x.optString("rosen"), genin = x.optString("genin"), naiyou = x.optString("naiyou");
            boolean snow = false;
            for (String w : SNOW_WORDS) if (genin.contains(w) || naiyou.contains(w)) snow = true;
            double lat = parse(x.optString("lat")), lng = parse(x.optString("lng"));
            boolean area = routeArea(lat, lng);
            // 正式ルートの道（名前と位置の両方が合うもの）は原因を問わず全部、ほかの道はルートの範囲にある雪・凍結の規制だけ
            if (!((routeName(rosen) && area) || (snow && area))) continue;
            StringBuilder s = new StringBuilder();
            s.append(rosen).append("：").append(naiyou).append("（").append(kubunName(x.optString("kubun"))).append("・").append(genin).append("）");
            String kaijo = x.optString("kaijo"); if (!kaijo.isEmpty()) s.append(" 解除予定 ").append(kaijo);
            String uk = x.optString("ukairo"); if (!uk.isEmpty()) s.append(" 迂回路 ").append(uk);
            r.items.add(s.toString());
        }
        return r;
    }
    // 大型トラックの正式な運行ルート（ハジメさんの Google マップの画面 2026-12-09）
    //  卸地（富士河口湖町勝山）→ 富士パノラマライン・横町バイパス（国道139号）→ 県道707号 → 河口湖大橋 → 御坂みち（国道137号）
    //  → 圭林バイパス（地図の番号 305）→ 積地（笛吹市境川町石橋）
    static final String ROUTE_TEXT = "勝山→国道139号（富士パノラマライン）→県道707号→河口湖大橋→国道137号（御坂みち）→圭林バイパス（305）→境川";
    static final String[] ROUTE_WORDS = {"137号", "１３７号", "139号", "１３９号", "707号", "７０７号", "305号", "３０５号",
            "富士パノラマライン", "横町バイパス", "御坂みち", "圭林", "河口湖大橋"};
    static boolean routeName(String s) { for (String w : ROUTE_WORDS) if (s.contains(w)) return true; return false; }
    // ルートが通る範囲（勝山〜河口湖〜御坂峠〜境川）。同じ番号の道でも、この外（本栖や富士吉田の先など）は外す
    static boolean routeArea(double lat, double lng) { return lat >= 35.46 && lat <= 35.66 && lng >= 138.60 && lng <= 138.80; }
    static double parse(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return Double.NaN; } }

    // ===== 道路交通情報（JARTIC、山梨県の一般道） =====
    //  拾うもの：正式ルートの道（ROUTE_WORDS）で、位置がルートの範囲（routeArea）にあるもの
    static class Jartic { long time; List<String> items = new ArrayList<>(); int total; }
    static Jartic jartic(String offer, String body) throws Exception {
        Jartic r = new Jartic();
        JSONArray d = new JSONObject(offer).getJSONArray("D");
        java.util.Calendar c = java.util.Calendar.getInstance(JST); c.clear();
        c.set(d.getInt(0), d.getInt(1) - 1, d.getInt(2), d.getInt(3), d.getInt(4));
        r.time = c.getTimeInMillis();
        JSONArray fs = new JSONObject(body).getJSONArray("features");
        for (int i = 0; i < fs.length(); i++) {
            JSONObject p = fs.getJSONObject(i).getJSONObject("properties");
            String rd = p.optString("rd"), road = p.optString("r");
            if (rd.isEmpty()) continue;   // 規制の中身が無いもの（地図の目印だけ）は数えない
            r.total++;
            boolean area = false;
            JSONArray pts = p.optJSONArray("p");
            if (pts != null) for (int k = 0; k < pts.length(); k++) {
                JSONArray pt = pts.optJSONArray(k); if (pt == null) continue;
                if (routeArea(pt.optDouble(1), pt.optDouble(0))) area = true;
            }
            if (!(routeName(road) && area)) continue;
            r.items.add(road.replace("　", " ") + "：" + rd + "（" + p.optString("c") + "・" + p.optString("d") + "）" + p.optString("i"));
        }
        return r;
    }
}
