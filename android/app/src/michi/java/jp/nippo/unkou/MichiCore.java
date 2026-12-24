package jp.nippo.unkou;

// トラック道しるべ：画面と見張りで共有するもの（道のデータ・今の道順・書き込み・車の設定）

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import jp.michi.core.Graph;
import jp.michi.core.Router;
import jp.michi.core.Vehicle;

final class MichiCore {
    static final String TAG = "michi";
    static volatile Graph graph;
    static volatile String loadError;
    static volatile Router.Route route;          // 今の道順
    static volatile double destLat, destLon;
    static final Object LOCK = new Object();

    static Graph graph(Context c) {
        synchronized (LOCK) {
            if (graph == null && loadError == null) {
                long t0 = System.currentTimeMillis();
                try (InputStream in = c.getAssets().open("michi_yamanashi.bin")) {
                    graph = new Graph(in);
                    log("道のデータ|読んだ|" + graph.nNodes + "|" + graph.nEdges + "|" + (System.currentTimeMillis() - t0) + "ms");
                } catch (Exception e) {
                    loadError = String.valueOf(e);
                    log("道のデータ|読めない|" + e);
                }
            }
            return graph;
        }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("michi", Context.MODE_PRIVATE); }

    static Vehicle vehicle(Context c, Graph g) {
        SharedPreferences p = prefs(c);
        Vehicle v = new Vehicle();
        v.widthM = p.getFloat("width", 2.49f);
        v.heightM = p.getFloat("height", 3.8f);
        v.weightT = p.getFloat("weight", 20f);
        v.large = p.getBoolean("large", true);
        v.avoidMotorway = p.getBoolean("avoidMotorway", true);
        v.avoidNarrow = p.getBoolean("avoidNarrow", true);
        v.when = Calendar.getInstance();
        if (g != null) {
            try {
                JSONArray m = marks(c);
                for (int i = 0; i < m.length(); i++) {
                    JSONObject o = m.getJSONObject(i);
                    if ("block".equals(o.optString("type")))
                        v.blocked.addAll(g.edgesNear(o.getDouble("lat"), o.getDouble("lon"), 15));
                    else if ("avoid".equals(o.optString("type"))) {
                        int e = g.nearestEdge(o.getDouble("lat"), o.getDouble("lon"), 40);
                        if (e >= 0) v.blocked.addAll(g.roadChain(e, 3000));
                    }
                }
            } catch (Exception e) { log("書き込み|読めない|" + e); }
        }
        return v;
    }

    static JSONArray marks(Context c) {
        try { return new JSONArray(prefs(c).getString("marks", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static void saveMarks(Context c, JSONArray a) { prefs(c).edit().putString("marks", a.toString()).apply(); }

    static volatile List<Router.Route> cands = new ArrayList<>();   // 道順の候補（選んだものが route）
    static volatile double origLat, origLon;

    /**
     * 道順を作って JSON にする。経由地が無ければ候補を最大3本、経由地があれば経由地を順に通る1本。
     * 候補ごとに、画面に描く線・道幅ごとの区間・Google マップの経由地と URL・道幅別の距離・どこを通るか（地名）
     */
    static JSONObject makeRoute(Context c, double oLat, double oLon, double dLat, double dLon, JSONArray vias) throws Exception {
        JSONObject out = new JSONObject();
        Graph g = graph(c);
        if (g == null) { out.put("ok", false); out.put("msg", "道のデータが読めません: " + loadError); return out; }
        Vehicle v = vehicle(c, g);
        long t0 = System.currentTimeMillis();
        int nv = vias == null ? 0 : vias.length();
        int[] nodes = new int[nv + 2];
        double[][] pts = new double[nv + 2][];
        pts[0] = new double[]{oLat, oLon};
        for (int i = 0; i < nv; i++) pts[i + 1] = new double[]{vias.getJSONArray(i).getDouble(0), vias.getJSONArray(i).getDouble(1)};
        pts[nv + 1] = new double[]{dLat, dLon};
        String[] what = new String[nv + 2];
        what[0] = "出発地"; what[nv + 1] = "目的地";
        for (int i = 1; i <= nv; i++) what[i] = "経由地" + i;
        for (int i = 0; i < pts.length; i++) {
            nodes[i] = g.nearestNode(pts[i][0], pts[i][1], v);
            double d = nodes[i] < 0 ? 1e9 : Graph.meters(pts[i][0], pts[i][1], g.nodeLat[nodes[i]] / 1e6, g.nodeLon[nodes[i]] / 1e6);
            if (d > 1500) {
                out.put("ok", false);
                out.put("msg", what[i] + "が道のデータの範囲の外です（今は山梨県の甲府盆地・南アルプス市・御坂峠・河口湖の範囲だけ）");
                return out;
            }
        }
        Router router = new Router(g);
        List<Router.Route> list = new ArrayList<>();
        if (nv == 0) list.addAll(router.alternatives(nodes[0], nodes[1], v, 3));
        else { Router.Route r = router.routeVia(nodes, v); if (r != null) list.add(r); }
        long ms = System.currentTimeMillis() - t0;
        if (list.isEmpty()) { out.put("ok", false); out.put("msg", "この車の大きさで通れる道順が見つかりません" + (v.blocked.isEmpty() ? "" : "（「通れない」「この道を通らない」の書き込みも外しています）")); return out; }
        cands = list; route = list.get(0); destLat = dLat; destLon = dLon; origLat = oLat; origLon = oLon;
        JSONArray arr = new JSONArray();
        String[] labels = labels(g, router, list);
        for (int ci = 0; ci < list.size(); ci++) {
            Router.Route r = list.get(ci);
            JSONObject o = new JSONObject();
            double[] km = new double[6];
            for (int e : r.edges) km[Graph.u(g.eW[e])] += g.eLen10[e] / 10000.0;
            List<double[]> wps = Router.waypoints(r, 9);
            JSONArray line = new JSONArray();
            for (double[] p : r.line) line.put(new JSONArray().put(round(p[0])).put(round(p[1])));
            JSONArray wp = new JSONArray();
            for (double[] p : wps) wp.put(new JSONArray().put(round(p[0])).put(round(p[1])));
            JSONArray seg = new JSONArray();
            for (int i = 0; i < r.edges.size(); i++) {
                int e = r.edges.get(i);
                int st = g.eGeo[e], n = g.eGeoN[e];
                JSONArray ps = new JSONArray();
                for (int j = 0; j < n; j++) ps.put(new JSONArray().put(round(g.ptLat[st + j] / 1e6)).put(round(g.ptLon[st + j] / 1e6)));
                seg.put(new JSONObject().put("w", Graph.u(g.eW[e])).put("p", ps));
            }
            o.put("km", round1(r.meters / 1000));
            o.put("kmByWidth", new JSONArray().put(round1(km[0])).put(round1(km[1])).put(round1(km[2])).put(round1(km[3])).put(round1(km[4])).put(round1(km[5])));
            o.put("line", line); o.put("seg", seg); o.put("wps", wp);
            o.put("url", Router.googleUrl(oLat, oLon, dLat, dLon, wps, false));
            o.put("label", labels[ci]);
            arr.put(o);
            log(String.format(Locale.ROOT, "候補|%d|%.1fkm|3-5.5m %.1fkm|経由地%d|%s", ci + 1, r.meters / 1000, km[2], wps.size(), labels[ci]));
        }
        JSONObject first = arr.getJSONObject(0);
        out.put("ok", true);
        out.put("ms", ms);
        out.put("cands", arr);
        out.put("vias", nv);
        out.put("blocked", v.blocked.size());
        // 1本目の中身（試験と古い画面のため）
        out.put("km", first.get("km")); out.put("kmByWidth", first.get("kmByWidth")); out.put("wps", first.get("wps")); out.put("url", first.get("url"));
        log(String.format(Locale.ROOT, "道順|作った|%.1fkm|3-5.5m %.1fkm|経由地%d|%dms|通れない書き込みで外した区間%d|候補%d本|自分の経由地%d",
                route.meters / 1000, first.getJSONArray("kmByWidth").getDouble(2), first.getJSONArray("wps").length(), ms, v.blocked.size(), list.size(), nv));
        return out;
    }

    /** 候補を選ぶ（見張りもこの道順を見る） */
    static void select(int i) {
        List<Router.Route> l = cands;
        if (i >= 0 && i < l.size()) { route = l.get(i); log("候補|選んだ|" + (i + 1)); }
    }

    /** 候補ごとに「どこを通るか」：ほかの候補と重ならない部分の真ん中の地名（国土地理院の住所変換） */
    static String[] labels(Graph g, Router router, List<Router.Route> list) {
        String[] out = new String[list.size()];
        for (int ci = 0; ci < list.size(); ci++) {
            Router.Route r = list.get(ci);
            java.util.HashSet<Integer> other = new java.util.HashSet<>();
            for (int k = 0; k < list.size(); k++) if (k != ci) other.addAll(list.get(k).edges);
            double total = 0;
            for (int e : r.edges) if (!other.contains(e)) total += g.eLen10[e] / 10.0;
            int pick = -1;
            if (total > 0) {
                double acc = 0;
                for (int e : r.edges) {
                    if (other.contains(e)) continue;
                    acc += g.eLen10[e] / 10.0;
                    if (acc >= total / 2) { pick = e; break; }
                }
            } else if (!r.edges.isEmpty()) pick = r.edges.get(r.edges.size() / 2);
            out[ci] = "";
            if (pick >= 0) {
                int p = g.eGeo[pick] + g.eGeoN[pick] / 2;
                String name = placeName(g.ptLat[p] / 1e6, g.ptLon[p] / 1e6);
                if (name != null && !name.isEmpty()) out[ci] = name + "を通る";
            }
        }
        return out;
    }

    // 山梨県の市町村コード（国土地理院の地図の市町村一覧 muni.js で確かめた 27市町村）
    static final String[][] MUNI = {
            {"19201", "甲府市"}, {"19202", "富士吉田市"}, {"19204", "都留市"}, {"19205", "山梨市"}, {"19206", "大月市"},
            {"19207", "韮崎市"}, {"19208", "南アルプス市"}, {"19209", "北杜市"}, {"19210", "甲斐市"}, {"19211", "笛吹市"},
            {"19212", "上野原市"}, {"19213", "甲州市"}, {"19214", "中央市"}, {"19346", "市川三郷町"}, {"19364", "早川町"},
            {"19365", "身延町"}, {"19366", "南部町"}, {"19368", "富士川町"}, {"19384", "昭和町"}, {"19422", "道志村"},
            {"19423", "西桂町"}, {"19424", "忍野村"}, {"19425", "山中湖村"}, {"19429", "鳴沢村"}, {"19430", "富士河口湖町"},
            {"19442", "小菅村"}, {"19443", "丹波山村"}};

    /** 緯度経度 → 「市町村＋町名」（国土地理院の逆ジオコーダー。取れなければ null） */
    static String placeName(double lat, double lon) {
        try {
            String js = http(String.format(Locale.ROOT, "https://mreversegeocoder.gsi.go.jp/reverse-geocoder/LonLatToAddress?lat=%.6f&lon=%.6f", lat, lon), 6000);
            JSONObject r = new JSONObject(js).getJSONObject("results");
            String cd = r.optString("muniCd"), town = r.optString("lv01Nm");
            String city = "";
            for (String[] m : MUNI) if (m[0].equals(cd)) city = m[1];
            if ("－".equals(town) || "-".equals(town)) town = "";
            return city + town;
        } catch (Exception e) { log("地名|取れない|" + e); return null; }
    }

    static String http(String url, int timeout) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(timeout); c.setReadTimeout(timeout);
        c.setRequestProperty("User-Agent", "TruckMichishirube/0.7 (Android; personal use)");
        c.setRequestProperty("Accept-Language", "ja");
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    // ───────── 登録した場所・最近の目的地・いつもの道（スマホの中だけに保存） ─────────
    static JSONArray list(Context c, String key) {
        try { return new JSONArray(prefs(c).getString(key, "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    static void saveList(Context c, String key, JSONArray a) { prefs(c).edit().putString(key, a.toString()).apply(); }

    /** 最近の目的地に足す（同じ場所は上に移す。20件まで） */
    static void addHistory(Context c, String name, double lat, double lon) {
        try {
            JSONArray h = list(c, "history"), n = new JSONArray();
            n.put(new JSONObject().put("name", name).put("lat", round(lat)).put("lon", round(lon)));
            for (int i = 0; i < h.length() && n.length() < 20; i++) {
                JSONObject o = h.getJSONObject(i);
                if (Graph.meters(o.getDouble("lat"), o.getDouble("lon"), lat, lon) > 30) n.put(o);
            }
            saveList(c, "history", n);
        } catch (Exception e) { log("最近|失敗|" + e); }
    }

    /** 「この道を通らない」で外す道の線（地図に赤い点線で描く） */
    static JSONArray avoidLines(Context c) {
        JSONArray out = new JSONArray();
        Graph g = graph(c);
        if (g == null) return out;
        try {
            JSONArray m = marks(c);
            for (int i = 0; i < m.length(); i++) {
                JSONObject o = m.getJSONObject(i);
                if (!"avoid".equals(o.optString("type"))) continue;
                int e0 = g.nearestEdge(o.getDouble("lat"), o.getDouble("lon"), 40);
                if (e0 < 0) continue;
                for (int e : g.roadChain(e0, 3000)) {
                    JSONArray ps = new JSONArray();
                    for (int j = 0; j < g.eGeoN[e]; j++) { int p = g.eGeo[e] + j; ps.put(new JSONArray().put(round(g.ptLat[p] / 1e6)).put(round(g.ptLon[p] / 1e6))); }
                    out.put(ps);
                }
            }
        } catch (Exception e) { log("通らない道|描けない|" + e); }
        return out;
    }

    // ───────── Google マップの場所（共有・リンク）から緯度経度を取り出す ─────────
    static final java.util.regex.Pattern URL_RE = java.util.regex.Pattern.compile("https?://[^\\s]+");

    /** 文の中の Google マップのリンクをたどって {lat, lon, name} にする。取れなければ null */
    static JSONObject fromGoogle(String text) {
        try {
            java.util.regex.Matcher m = URL_RE.matcher(text);
            if (!m.find()) return null;
            String url = m.group();
            String name = text.replace(url, "").trim();
            int nl = name.indexOf('\n'); if (nl > 0) name = name.substring(0, nl).trim();
            for (int hop = 0; hop < 6; hop++) {
                JSONObject got = parseGoogle(url);
                if (got != null) {
                    if (got.optString("name").isEmpty() && !name.isEmpty()) got.put("name", name);
                    if (got.optString("name").isEmpty()) got.put("name", "Google マップの場所");
                    log("Google|取れた|" + got.getDouble("lat") + "|" + got.getDouble("lon") + "|" + got.getString("name"));
                    return got;
                }
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) TruckMichishirube/0.7");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                c.disconnect();
                log("Google|たどる|" + code + "|" + (loc == null ? "-" : loc.replaceAll("[?&].*", "")));
                if (loc == null) break;
                if (loc.startsWith("/")) loc = new java.net.URL(new java.net.URL(url), loc).toString();
                if (loc.contains("consent.google.") && loc.contains("continue=")) {
                    String cont = loc.substring(loc.indexOf("continue=") + 9);
                    int amp = cont.indexOf('&'); if (amp > 0) cont = cont.substring(0, amp);
                    loc = java.net.URLDecoder.decode(cont, "UTF-8");
                }
                url = loc;
            }
        } catch (Exception e) { log("Google|失敗|" + e); }
        return null;
    }

    static final java.util.regex.Pattern G_34 = java.util.regex.Pattern.compile("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)");
    static final java.util.regex.Pattern G_AT = java.util.regex.Pattern.compile("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)");
    static final java.util.regex.Pattern G_Q = java.util.regex.Pattern.compile("[?&](?:q|query|destination|ll|daddr)=(-?\\d+\\.\\d+)(?:,|%2C)(-?\\d+\\.\\d+)");
    static final java.util.regex.Pattern G_NAME = java.util.regex.Pattern.compile("/maps/place/([^/@?]+)");

    /** Google マップの URL の中に書かれた緯度経度（場所の印 !3d!4d → 地図の中心 @ → q= の順）。無ければ null */
    static JSONObject parseGoogle(String url) throws Exception {
        java.util.regex.Matcher m;
        double lat = Double.NaN, lon = Double.NaN;
        if ((m = G_34.matcher(url)).find() || (m = G_Q.matcher(url)).find() || (m = G_AT.matcher(url)).find()) {
            lat = Double.parseDouble(m.group(1)); lon = Double.parseDouble(m.group(2));
        }
        if (Double.isNaN(lat) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
        String name = "";
        java.util.regex.Matcher nm = G_NAME.matcher(url);
        if (nm.find()) name = java.net.URLDecoder.decode(nm.group(1).replace("+", " "), "UTF-8");
        return new JSONObject().put("lat", lat).put("lon", lon).put("name", name);
    }

    static double round(double v) { return Math.round(v * 1e6) / 1e6; }
    static double round1(double v) { return Math.round(v * 10) / 10.0; }
    static void log(String s) { Log.i(TAG, s); }
}
