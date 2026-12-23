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
                }
            } catch (Exception e) { log("書き込み|読めない|" + e); }
        }
        return v;
    }

    static JSONArray marks(Context c) {
        try { return new JSONArray(prefs(c).getString("marks", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static void saveMarks(Context c, JSONArray a) { prefs(c).edit().putString("marks", a.toString()).apply(); }

    /** 道順を作って JSON にする（画面に描く線・経由地・Google マップの URL・道幅別の距離） */
    static JSONObject makeRoute(Context c, double oLat, double oLon, double dLat, double dLon) throws Exception {
        JSONObject out = new JSONObject();
        Graph g = graph(c);
        if (g == null) { out.put("ok", false); out.put("msg", "道のデータが読めません: " + loadError); return out; }
        Vehicle v = vehicle(c, g);
        long t0 = System.currentTimeMillis();
        int s = g.nearestNode(oLat, oLon, v), t = g.nearestNode(dLat, dLon, v);
        double ds = s < 0 ? 1e9 : Graph.meters(oLat, oLon, g.nodeLat[s] / 1e6, g.nodeLon[s] / 1e6);
        double dt = t < 0 ? 1e9 : Graph.meters(dLat, dLon, g.nodeLat[t] / 1e6, g.nodeLon[t] / 1e6);
        if (ds > 1500 || dt > 1500) {
            out.put("ok", false);
            out.put("msg", ds > 1500 ? "出発地が道のデータの範囲の外です（今は山梨県の甲府盆地・南アルプス市・御坂峠・河口湖の範囲だけ）"
                    : "目的地が道のデータの範囲の外です（今は山梨県の甲府盆地・南アルプス市・御坂峠・河口湖の範囲だけ）");
            return out;
        }
        Router.Route r = new Router(g).route(s, t, v);
        long ms = System.currentTimeMillis() - t0;
        if (r == null) { out.put("ok", false); out.put("msg", "この車の大きさで通れる道順が見つかりません"); return out; }
        route = r; destLat = dLat; destLon = dLon;
        double[] km = new double[6];
        for (int e : r.edges) km[Graph.u(g.eW[e])] += g.eLen10[e] / 10000.0;
        List<double[]> wps = Router.waypoints(r, 9);
        JSONArray line = new JSONArray();
        for (double[] p : r.line) line.put(new JSONArray().put(round(p[0])).put(round(p[1])));
        JSONArray wp = new JSONArray();
        for (double[] p : wps) wp.put(new JSONArray().put(round(p[0])).put(round(p[1])));
        // 道幅ごとに色分けして描くための区間
        JSONArray seg = new JSONArray();
        for (int i = 0; i < r.edges.size(); i++) {
            int e = r.edges.get(i);
            int st = g.eGeo[e], n = g.eGeoN[e];
            JSONArray pts = new JSONArray();
            for (int j = 0; j < n; j++) pts.put(new JSONArray().put(round(g.ptLat[st + j] / 1e6)).put(round(g.ptLon[st + j] / 1e6)));
            seg.put(new JSONObject().put("w", Graph.u(g.eW[e])).put("p", pts));
        }
        out.put("ok", true);
        out.put("km", round1(r.meters / 1000));
        out.put("ms", ms);
        out.put("kmByWidth", new JSONArray().put(round1(km[0])).put(round1(km[1])).put(round1(km[2])).put(round1(km[3])).put(round1(km[4])).put(round1(km[5])));
        out.put("line", line);
        out.put("seg", seg);
        out.put("wps", wp);
        out.put("url", Router.googleUrl(oLat, oLon, dLat, dLon, wps, false));
        out.put("blocked", v.blocked.size());
        log(String.format(Locale.ROOT, "道順|作った|%.1fkm|3-5.5m %.1fkm|経由地%d|%dms|通れない書き込みで外した区間%d",
                r.meters / 1000, km[2], wps.size(), ms, v.blocked.size()));
        return out;
    }

    static double round(double v) { return Math.round(v * 1e6) / 1e6; }
    static double round1(double v) { return Math.round(v * 10) / 10.0; }
    static void log(String s) { Log.i(TAG, s); }
}
