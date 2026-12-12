package jp.nippo.unkou;

// 自分専用お天気アプリ：気象庁と山梨県・JARTIC の公開データを読んで、関係地6か所と御坂峠ルートの値を並べ、赤・黄・緑・灰の4段階で判定する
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
            // ふだんの運行で寄る所（ハジメさんの地図リンク 2026-12-10。市町村コードは気象庁の area.json、アメダスは amedastable.json で一番近い甲府 49142）
            //  KFKマシンセンター：笛吹市境川町（甲府まで8.5km）／国母パナソニック（パナソニックコネクト甲府工場）：昭和町＝1938400・中北地域・中・西部（甲府まで5.1km）
            {"KFKマシンセンター", "笛吹市", "1921100", "190010", "49142", "49142"},
            {"国母パナソニック", "昭和町", "1938400", "190010", "49142", "49142"},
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

    // アメダスの最新時刻から、読むファイルの日付と3時間区切りの頭（00・03…21）を出す。back=1 なら1つ前の区切り、2 なら2つ前
    static String[] amedasFile(long latest, int back) { return amedasFile(latest - back * 3 * 3600_000L); }
    static String[] amedasFile(long latest) {
        String ymd = fmt("yyyyMMdd", latest);
        int h = Integer.parseInt(fmt("H", latest));
        return new String[]{ymd, String.format(Locale.US, "%02d", h / 3 * 3)};
    }

    // ===== 天気予報 =====
    static class Forecast { long report; Map<String, String[]> weathers = new LinkedHashMap<>(); Map<String, String> temps = new LinkedHashMap<>();
        Map<String, long[]> wtimes = new LinkedHashMap<>(); Map<String, String[]> wtext = new LinkedHashMap<>();
        Map<String, long[]> ptimes = new LinkedHashMap<>(); Map<String, String[]> pops = new LinkedHashMap<>(); }   // 6時間ごとの降水確率（時刻は区切りの始め）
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
            String[] lines = new String[w.length()], text = new String[w.length()]; long[] times = new long[w.length()];
            for (int k = 0; k < w.length(); k++) {
                times[k] = iso(td.getString(k)); text[k] = w.getString(k).replace("　", " ").trim();
                lines[k] = fmt("d日(E)", times[k]) + "　" + text[k];
            }
            r.weathers.put(code, lines); r.wtimes.put(code, times); r.wtext.put(code, text);
        }
        // 2つ目：6時間ごとの降水確率（0〜6時・6〜12時・12〜18時・18〜24時。2026-12-10 の版で確かめた：timeDefines は区切りの始めの時刻、pops は "%" の数字）
        if (ts.length() > 1) {
            JSONObject t1 = ts.getJSONObject(1);
            JSONArray td1 = t1.getJSONArray("timeDefines"), ar1 = t1.getJSONArray("areas");
            for (int i = 0; i < ar1.length(); i++) {
                JSONObject ar = ar1.getJSONObject(i);
                JSONArray pp = ar.optJSONArray("pops"); if (pp == null) continue;
                int n = Math.min(pp.length(), td1.length());
                long[] tm = new long[n]; String[] pv = new String[n];
                for (int k = 0; k < n; k++) { tm[k] = iso(td1.getString(k)); pv[k] = pp.getString(k); }
                r.ptimes.put(ar.getJSONObject("area").getString("code"), tm); r.pops.put(ar.getJSONObject("area").getString("code"), pv);
            }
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
    static class Warn { long report; Map<String, List<String>> byCity = new LinkedHashMap<>(); Map<String, List<String[]>> codes = new LinkedHashMap<>(); }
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
                List<String[]> cl = r.codes.get(city); if (cl == null) { cl = new ArrayList<>(); r.codes.put(city, cl); }
                JSONArray kinds = it.optJSONArray("kinds"); if (kinds == null) continue;
                for (int m = 0; m < kinds.length(); m++) {
                    JSONObject kd = kinds.getJSONObject(m);
                    String st = kd.optString("status"), code = kd.optString("code");
                    if (code.isEmpty() || "解除".equals(st) || "発表警報・注意報はなし".equals(st)) continue;
                    String s = kindName(code) + "（" + st + "）";
                    if (!l.contains(s)) { l.add(s); cl.add(new String[]{code, s}); }
                }
            }
        }
        return r;
    }

    // ===== アメダス =====
    static class Obs { String id; long tempTime, snowTime; String temp = "-", prec1h = "-", snow = "-", snow1h = "-", snow12h = "-"; boolean hasSnow;
        List<double[]> hourly = new ArrayList<>(); }   // 毎正時の行（時刻ミリ秒・気温・1時間降水量）。凍結の目安に使う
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
        addHourly(r, o);
        return r;
    }
    // 前の3時間区切りのファイルの毎正時の行も足す（直近6時間を見るため）
    static void addHourly(Obs r, JSONObject o) throws Exception {
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next(); if (!k.endsWith("0000")) continue;   // 毎正時（mm=00, ss=00）の行だけ
            JSONObject row = o.getJSONObject(k);
            double t = num(v(row, "temp")), pr = num(v(row, "precipitation1h"));
            long ms = amedasKey(k);
            boolean dup = false; for (double[] h : r.hourly) if (h[0] == ms) dup = true;
            if (!dup) r.hourly.add(new double[]{ms, t, pr});
        }
    }
    static double num(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return Double.NaN; } }

    // ===== 道路規制（山梨県） =====
    static class Road { long updated; List<String> items = new ArrayList<>(); List<RoadItem> list = new ArrayList<>(); int total; }
    // 規制1件。start・end は UNIX 秒×1000（kisei_data.json の start_time・end_time。end が空なら 0）
    //  2026-12-10 に実物で確かめた：富士山マラソンの県道707号は start_time が 12/13 9:00、end_time が 10:10 で、内容の「（09:00～10:10）」と同じ
    static class RoadItem { String rosen, naiyou, line; long start, end; boolean snow; double lat = Double.NaN, lng = Double.NaN; List<double[]> path = new ArrayList<>(); }
    // 規制の区間の線：kisei_data.json の epl は、Google の「エンコード済みポリライン」を Base64 にしたもの
    //  （2026-12-12 に実物で確かめた：県道707号 id 9152 の epl をほどくと14点で、最初の点と最後の点が start・end の座標と一致）
    static List<double[]> epl(String b64) {
        List<double[]> out = new ArrayList<>();
        if (b64 == null || b64.isEmpty()) return out;
        String s;
        try { s = new String(b64dec(b64), "US-ASCII"); } catch (Exception e) { return out; }
        int i = 0, lat = 0, lng = 0;
        try {
            while (i < s.length()) {
                int[] v = new int[2];
                for (int k = 0; k < 2; k++) {
                    int r = 0, sh = 0, b;
                    do { b = s.charAt(i++) - 63; r |= (b & 0x1f) << sh; sh += 5; } while (b >= 0x20);
                    v[k] = (r & 1) != 0 ? ~(r >> 1) : (r >> 1);
                }
                lat += v[0]; lng += v[1];
                out.add(new double[]{lat / 1e5, lng / 1e5});
            }
        } catch (Exception e) { /* 途中で切れていたら、そこまで */ }
        return out;
    }
    // Base64（Android 7 でも動くよう自分で書く。java.util.Base64 は Android 8 から）
    static byte[] b64dec(String s) {
        String A = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        int buf = 0, n = 0;
        for (char c : s.toCharArray()) {
            int v = A.indexOf(c == '-' ? '+' : c == '_' ? '/' : c);
            if (v < 0) continue;
            buf = (buf << 6) | v; n += 6;
            if (n >= 8) { n -= 8; o.write((buf >> n) & 0xff); }
        }
        return o.toByteArray();
    }
    // Google マップで、その場所を開く（アプリが入っていれば Google マップのアプリで開く）
    static String gmapUrl(double lat, double lng) {
        return String.format(java.util.Locale.US, "https://www.google.com/maps/search/?api=1&query=%.5f,%.5f", lat, lng);
    }
    // 目印を道の上に寄せる：県のデータの目印（icon）は道から外れて湖の上などに置かれていることがある（2026-12-12、県道707号 id 9150 の目印が
    //  河口湖大橋の横の湖の上だった）。区間の線のうち目印に一番近い点（線分の上に垂線を下ろした所）を返す。線が無ければ目印のまま
    static double[] snap(List<List<double[]>> paths, double lat, double lng) {
        if (Double.isNaN(lat) || Double.isNaN(lng)) return new double[]{lat, lng};
        double k = Math.cos(Math.toRadians(lat)), best = Double.MAX_VALUE; double[] out = {lat, lng};
        for (List<double[]> p : paths) for (int i = 0; i < p.size(); i++) {
            double[] a = p.get(i), b = i + 1 < p.size() ? p.get(i + 1) : a;
            double ax = a[1] * k, ay = a[0], bx = b[1] * k, by = b[0], px = lng * k, py = lat;
            double dx = bx - ax, dy = by - ay, L = dx * dx + dy * dy;
            double t = L == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / L));
            double qx = ax + t * dx, qy = ay + t * dy, d = (px - qx) * (px - qx) + (py - qy) * (py - qy);
            if (d < best) { best = d; out = new double[]{qy, qx / k}; }
        }
        return out;
    }
    // 線の真ん中あたりの点（線が無ければ null）
    static double[] mid(List<double[]> path) { return path.isEmpty() ? null : path.get(path.size() / 2); }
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
            if (!((routeName(rosen) && routeOk(rosen, lat, lng)) || (snow && area))) continue;
            StringBuilder s = new StringBuilder();
            s.append(rosen).append("：").append(naiyou).append("（").append(kubunName(x.optString("kubun"))).append("・").append(genin).append("）");
            String kaijo = x.optString("kaijo"); if (!kaijo.isEmpty()) s.append(" 解除予定 ").append(kaijo);
            String uk = x.optString("ukairo"); if (!uk.isEmpty()) s.append(" 迂回路 ").append(uk);
            r.items.add(s.toString());
            RoadItem ri = new RoadItem(); ri.rosen = rosen; ri.naiyou = naiyou; ri.line = s.toString(); ri.snow = snow;
            ri.start = (long) (num(x.optString("start_time")) * 1000); ri.end = (long) (num(x.optString("end_time")) * 1000);
            ri.path = epl(x.optString("epl"));
            JSONArray icon = x.optJSONArray("icon");   // 県の地図で目印を置いている所
            if (icon != null && icon.length() == 2) { ri.lat = icon.optDouble(0); ri.lng = icon.optDouble(1); }
            else if (!ri.path.isEmpty()) { double[] m = mid(ri.path); ri.lat = m[0]; ri.lng = m[1]; }
            else { ri.lat = lat; ri.lng = lng; }
            if (ri.start < 0) ri.start = 0; if (ri.end < 0) ri.end = 0;
            r.list.add(ri);
        }
        return r;
    }
    // 大型トラックの正式な運行ルート（ハジメさんの Google マップの画面 2026-12-13。42分・33.5km）
    //  行き（12時ごろ 積地を出て 13時半ごろ 卸地）：積地（笛吹市境川町石橋・KFK甲府南）→ 境川工業団地入口 → 県道34号（圭林バイパス・笛吹ライン）→ 広域農道 → 尾山
    //   → 県道34号（笛吹ライン）→ 下黒駒 → 若宮 → 国道137号（御坂みち・新御坂トンネル）→ 河口湖大橋 → 河口湖大橋北 → 県道707号 → 町役場前 → 県道714号
    //   → 白木里宮線 → 小立南 → 国道139号（富士パノラマライン・横町バイパス）→ 卸地（富士河口湖町勝山・牧野フライス）
    //  帰り（15時ごろ 卸地を出て 16時ごろ 積地）：同じ道を逆に
    static final String ROUTE_TEXT = "行き 境川→県道34号（圭林バイパス・笛吹ライン）→国道137号（御坂みち）→河口湖大橋→県道707号→県道714号→白木里宮線→国道139号（横町バイパス）→勝山／帰りは同じ道を逆に";
    // ふだんの1日の動き（ハジメさんの運行管理日報 2026-10-27 から）：8:00 車庫発 → KFKマシンセンター・国母パナソニック → 11:15 KFK甲府南（積地）
    //  → 12:00 発・峠を越えて 13:30 牧野フライス勝山（卸地）→ 15:05 発・峠を越えて 16:00 KFK甲府南 → 17:10 車庫。午後は牧野フライスの待ちで遅れ、車庫が18時過ぎになることもある
    static final String ROUTE_TIMES = "峠を通るのは 行き（境川→勝山）12時〜13時半ごろ・帰り（勝山→境川）15時〜16時ごろ（牧野フライスの待ちで遅れることあり）";
    //  305号は 2026-12-09 の画面で圭林バイパスの所に出ていた番号（12-13 の画面では34号と並んで出ている）。どちらも拾う
    static final String[] ROUTE_WORDS = {"137号", "１３７号", "139号", "１３９号", "707号", "７０７号", "714号", "７１４号", "34号", "３４号", "305号", "３０５号",
            "富士パノラマライン", "横町バイパス", "御坂みち", "圭林", "笛吹ライン", "白木里宮", "河口湖大橋"};
    // 番号の道は、前に別の数字が付いていないものだけ（「34号」が「134号」に当たらないように）
    static boolean routeName(String s) {
        for (String w : ROUTE_WORDS) for (int i = s.indexOf(w); i >= 0; i = s.indexOf(w, i + 1)) {
            char c = i > 0 ? s.charAt(i - 1) : ' ';
            if (Character.isDigit(w.charAt(0)) && Character.isDigit(c)) continue;
            return true;
        }
        return false;
    }
    // ルートが通る範囲（勝山〜河口湖〜御坂峠〜境川）。同じ番号の道でも、この外（本栖や富士吉田の先など）は外す
    static boolean routeArea(double lat, double lng) { return lat >= 35.46 && lat <= 35.66 && lng >= 138.60 && lng <= 138.80; }
    // 国道139号は、勝山から河口湖大橋の方（東）だけを通る。西の鳴沢村（道の駅なるさわ 東経138.69 あたり。2026-12-10 の JARTIC のデータの区間の端）は通らないので、
    //  139号は勝山（卸地 東経138.730）より東の東経138.72以上だけを拾う
    static final String[] R139 = {"139号", "１３９号", "富士パノラマライン", "横町バイパス"};
    static boolean routeOk(String road, double lat, double lng) {
        if (!routeArea(lat, lng)) return false;
        for (String w : R139) if (road.contains(w)) return lng >= 138.72;
        return true;
    }
    static double parse(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return Double.NaN; } }

    // ===== 道路交通情報（JARTIC、山梨県の一般道） =====
    //  拾うもの：正式ルートの道（ROUTE_WORDS）で、位置がルートの範囲（routeArea）にあるもの
    static class Jartic { long time; List<String> items = new ArrayList<>(); List<List<double[]>> paths = new ArrayList<>(); int total; }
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
                if (routeOk(road, pt.optDouble(1), pt.optDouble(0))) area = true;
            }
            if (!(routeName(road) && area)) continue;
            // 区間の線（geometry の MultiLineString。座標は 経度,緯度 の順）
            List<double[]> path = new ArrayList<>();
            JSONObject g = fs.getJSONObject(i).optJSONObject("geometry");
            JSONArray ls = g == null ? null : g.optJSONArray("coordinates");
            if (ls != null) for (int a = 0; a < ls.length(); a++) {
                JSONArray line = ls.optJSONArray(a); if (line == null) continue;
                for (int b = 0; b < line.length(); b++) { JSONArray pt = line.optJSONArray(b); if (pt != null) path.add(new double[]{pt.optDouble(1), pt.optDouble(0)}); }
            }
            if (path.isEmpty() && pts != null) for (int k = 0; k < pts.length(); k++) { JSONArray pt = pts.optJSONArray(k); if (pt != null) path.add(new double[]{pt.optDouble(1), pt.optDouble(0)}); }
            r.paths.add(path);
            r.items.add(road.replace("　", " ") + "：" + rd + "（" + p.optString("c") + "・" + p.optString("d") + "）" + p.optString("i"));
        }
        return r;
    }

    // ===== 判定（赤・黄・緑・灰） =====
    //  指示書「表示の判定ルール」のとおり。赤・黄に当てはまる理由を全部集め、一番重い色にする。
    //  赤・黄が無く、読めていない・古いデータがあるときは「灰」（緑にはしない）。
    static final int GRAY = 0, GREEN = 1, YELLOW = 2, RED = 3;
    static final String[] LEVEL_NAME = {"灰", "緑", "黄", "赤"};
    static final String[] LEVEL_WORD = {"取れていない", "特になし", "雪や凍結に注意", "規制・警報あり"};
    static final java.util.Set<String> RED_CODES = new java.util.HashSet<>(java.util.Arrays.asList("06", "02", "36", "32"));
    static final java.util.Set<String> YELLOW_CODES = new java.util.HashSet<>(java.util.Arrays.asList("12", "13", "22", "23", "25", "26"));
    // 凍結の目安（このアプリのために決めた数字で、気象庁の基準ではない）
    static final double ICE_TEMP = 1.0, ICE_PREC = 0.5;
    static class Judge {
        int level = GREEN; boolean hit; List<String> red = new ArrayList<>(), yellow = new ArrayList<>(), missing = new ArrayList<>();
        void r(String s) { if (!red.contains(s)) red.add(s); }
        void y(String s) { if (!yellow.contains(s)) yellow.add(s); }
        void m(String s) { if (!missing.contains(s)) missing.add(s); }
        Judge done() { level = !red.isEmpty() ? RED : !yellow.isEmpty() ? YELLOW : !missing.isEmpty() ? GRAY : GREEN; return this; }
        List<String> reasons() {
            List<String> l = new ArrayList<>(red); l.addAll(yellow);
            for (String x : missing) l.add("取れていない：" + x);
            return l;
        }
    }
    static String day(long ms) { return fmt("yyyyMMdd", ms); }
    // 1か所の判定。fresh* は「アプリが最近読めているか」（予報・警報は6時間以内、アメダスは観測時刻で見る）
    static Judge judgePlace(String[] pl, Forecast fc, boolean freshFc, Warn wn, boolean freshWn, Obs t, Obs sn, long now) {
        Judge j = new Judge();
        // 警報・注意報
        if (wn == null || !freshWn) j.m("警報・注意報");
        if (wn != null) {
            List<String[]> cl = wn.codes.get(pl[2]);
            if (cl == null) j.m("警報・注意報（" + pl[1] + "）");
            else for (String[] c : cl) {
                if (RED_CODES.contains(c[0])) j.r("警報：" + c[1]);
                else if (YELLOW_CODES.contains(c[0])) j.y("注意報：" + c[1]);
            }
        }
        // 予報文に「雪」（今日と明日）
        if (fc == null || !freshFc) j.m("天気予報");
        if (fc != null && fc.wtext.containsKey(pl[3])) {
            String today = day(now), tomorrow = day(now + 86400_000L);
            long[] tm = fc.wtimes.get(pl[3]); String[] tx = fc.wtext.get(pl[3]);
            for (int k = 0; k < tx.length; k++) {
                String d = day(tm[k]);
                if ((d.equals(today) || d.equals(tomorrow)) && tx[k].contains("雪")) j.y("予報に雪：" + fmt("d日(E)", tm[k]) + " " + tx[k]);
            }
        }
        // アメダス：気温・雨（観測が1時間以内）
        if (t == null || t.tempTime == 0 || now - t.tempTime > 3600_000L) j.m("アメダス " + amedasName(pl[4]) + "（気温・雨）");
        if (t != null) {
            double[] hit = null;
            for (double[] h : t.hourly) {
                if (h[0] <= t.tempTime - 6 * 3600_000L || h[0] > t.tempTime) continue;   // 直近6時間
                if (h[1] <= ICE_TEMP && h[2] >= ICE_PREC && (hit == null || h[0] > hit[0])) hit = h;
            }
            if (hit != null) j.y("凍結の目安：" + fmt("H時", (long) hit[0]) + " 気温" + numText(hit[1]) + "℃・降水" + numText(hit[2]) + "mm（" + amedasName(t.id) + "）");
        }
        // 雪（積雪計は毎正時だけ。2時間以内の観測を使う）
        if (sn == null || !sn.hasSnow || now - sn.snowTime > 2 * 3600_000L) j.m("アメダス " + amedasName(pl[5]) + "（雪）");
        if (sn != null && sn.hasSnow) {
            if (num(sn.snow) >= 1) j.y("積雪 " + sn.snow + "cm（" + amedasName(sn.id) + "）");
            if (num(sn.snow12h) >= 1) j.y("12時間降雪 " + sn.snow12h + "cm（" + amedasName(sn.id) + "）");
        }
        return j.done();
    }
    static String numText(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d); }
    // 御坂峠ルート：積地・卸地の判定と、ルート上の規制のうち一番重いもの
    static Judge judgeRoute(Judge tsumi, Judge oroshi, Road rd, boolean freshRd, Jartic jt, boolean freshJt, long now) {
        Judge j = new Judge();
        for (String s : tsumi.red) j.r("積地：" + s);
        for (String s : oroshi.red) j.r("卸地：" + s);
        if (rd == null || !freshRd) j.m("道路規制（山梨県）");
        if (rd != null) for (RoadItem ri : rd.list) {
            if (ri.end > 0 && ri.end <= now) continue;                       // 終わった規制
            if (ri.start > now) {                                             // これからの規制：24時間以内なら黄
                if (ri.start - now <= 86400_000L) j.y("予定：" + fmt("d日 H時mm分", ri.start) + "から " + ri.rosen + "：" + ri.naiyou);
                continue;
            }
            j.r((ri.snow ? "雪・凍結の規制：" : "規制：") + ri.rosen + "：" + ri.naiyou);
        }
        if (jt == null || !freshJt) j.m("道路交通情報（JARTIC）");
        if (jt != null) for (String s : jt.items) j.r("JARTIC：" + s);
        for (String s : tsumi.yellow) j.y("積地：" + s);
        for (String s : oroshi.yellow) j.y("卸地：" + s);
        for (String s : tsumi.missing) j.m("積地の" + s);
        for (String s : oroshi.missing) j.m("卸地の" + s);
        return j.done();
    }
    // 規制1件の今の状態（画面の一覧に付ける）
    static String roadState(RoadItem ri, long now) {
        if (ri.end > 0 && ri.end <= now) return "（終了予定を過ぎています）";
        if (ri.start > now) return "（" + fmt("M月d日 H時mm分", ri.start) + "から）";
        return "";
    }
}
