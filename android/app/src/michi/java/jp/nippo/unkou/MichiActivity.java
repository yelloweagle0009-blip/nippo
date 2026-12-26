package jp.nippo.unkou;

// トラックみち（試作）の画面
//  ・地図（地理院タイル）に今いる場所を出す。地図を長押しすると「目的地にする／ここを通る／この道を通らない／場所を登録／通れない／注意／メモ」を選べる
//  ・目的地の探し方：登録した場所・最近の目的地・いつもの道／住所・地名（国土地理院）／会社・お店の名前（OpenStreetMap）／
//    Google マップで場所を開いて「共有」→ このアプリ（または Google マップのリンクを貼る）
//  ・経由地が無ければ道順の候補を最大3本出し、選べる。選んだ道順は「いつもの道」に保存できる
//  ・「道順を作る」：車の大きさに合わせて、3m未満の道・一方通行の逆・大型車通行止め・高さ／重量制限・自分で書いた「通れない」を外した道順を作る
//    道幅ごとに色分けして描く（緑＝5.5m以上、黄＝3〜5.5m、灰＝幅が分からない）
//  ・「Google マップで出発」：道順の曲がり角を経由地（最大9か所）にして Google マップのナビを始め、同時に見張りを始める
//    見張りは、ルートから外れたら・細い道や通れない書き込みに近づいたら声で知らせる（MichiWatch）
//  ・位置は外に送らない。インターネットは地図の画像・地図の部品・場所の検索（国土地理院・OpenStreetMap・Google マップのリンク）・候補の地名だけ

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MichiActivity extends Activity implements LocationListener {
    WebView web;
    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService bg = Executors.newSingleThreadExecutor();
    double myLat = Double.NaN, myLon = Double.NaN;
    boolean pageReady = false;
    Intent pending, lastHandled;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                MichiCore.log("画面|" + m.message()); return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Michi");
        setContentView(web);
        web.loadUrl("file:///android_asset/michi_map.html");
        bg.execute(() -> MichiCore.graph(this));   // 道のデータを先に読んでおく
        pending = getIntent();
        if (Build.VERSION.SDK_INT >= 23) {
            String[] want = Build.VERSION.SDK_INT >= 33
                    ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
            requestPermissions(want, 1);
        }
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); pending = i; if (pageReady) handleTest(); }

    /** Google マップなどから「共有」で届いた場所を目的地にする */
    boolean handleShare(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return false;
        String text = i.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) return true;
        MichiCore.log("共有|届いた|" + text.replaceAll("https?://\\S+", "(リンク)").replace("\n", " "));
        js("say('Google マップの場所を調べています…')");
        bg.execute(() -> {
            JSONObject g = MichiCore.fromGoogle(text);
            if (g != null && g.has("lat")) { js("shared(" + g.optDouble("lat") + "," + g.optDouble("lon") + "," + q(g.optString("name")) + ")"); return; }
            if (g != null) {
                // 位置がリンクに入っていなかった：名前・住所で探して、候補から選んでもらう
                String qy = g.optString("query"), nm = g.optString("name");
                JSONArray res = searchPlaces(qy);
                String used = qy;
                if (res.length() == 0 && !nm.isEmpty() && !nm.equals(qy)) { res = searchPlaces(nm); used = nm; }
                MichiCore.log("共有|名前で探した|" + used + "|" + res.length() + "件");
                js("document.getElementById('q').value=" + q(used) + ";document.getElementById('results').innerHTML='';onSearch(" + res + "," + q("Google マップのリンクに位置が入っていなかったので、「" + used + "」で探しました。合っているものを選んでください。") + ")");
                return;
            }
            String head = text.replaceAll("https?://\\S+", "（リンク）").replace("\n", " ").trim();
            if (head.length() > 60) head = head.substring(0, 60) + "…";
            js("say(" + q("⚠ 共有された文から場所が分かりませんでした（届いた文：" + head + "）。上の欄で名前や住所を入れて探してください。") + ")");
        });
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] r) { startLocation(); }

    @Override protected void onResume() { super.onResume(); startLocation(); }
    @Override protected void onPause() { super.onPause(); try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this); } catch (Exception ignore) { } }

    void startLocation() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            for (String pr : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (!lm.isProviderEnabled(pr)) continue;
                Location last = lm.getLastKnownLocation(pr);
                if (last != null && Double.isNaN(myLat)) onLocationChanged(last);
                lm.requestLocationUpdates(pr, 3000, 5, this);
            }
        } catch (SecurityException | IllegalArgumentException e) { MichiCore.log("位置|取れない|" + e); }
    }

    @Override
    public void onLocationChanged(Location l) {
        myLat = l.getLatitude(); myLon = l.getLongitude();
        js(String.format(Locale.ROOT, "onLoc(%.6f,%.6f,%.0f)", myLat, myLon, l.getAccuracy()));
    }
    @Override public void onStatusChanged(String p, int s, Bundle e) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    void js(String code) { ui.post(() -> { if (pageReady) web.evaluateJavascript(code, null); }); }

    static String q(String s) { return JSONObject.quote(s); }

    /** 試験用：起動の指示（test_origin・test_dest・test_mark・test_go）で、画面を触らずに道順を作る */
    void handleTest() {
        Intent i = pending; pending = null;
        if (i == null || i == lastHandled) return;
        lastHandled = i;
        if (handleShare(i)) return;
        String tj = i.getStringExtra("test_js");
        if (tj != null) { MichiCore.log("試験|画面の操作|" + tj.length()); js(tj); return; }
        String ts = i.getStringExtra("test_search");
        if (ts != null) { js("document.getElementById('q').value=" + q(ts) + ";doSearch()"); return; }
        String tav = i.getStringExtra("test_avoid");
        if (tav != null) {
            String[] a = tav.split(",");
            try {
                JSONArray m = MichiCore.marks(this);
                m.put(new JSONObject().put("lat", Double.parseDouble(a[0])).put("lon", Double.parseDouble(a[1])).put("type", "avoid").put("memo", "試験"));
                MichiCore.saveMarks(this, m);
                MichiCore.log("試験|通らない道|" + MichiCore.avoidLines(this).length() + "区間");
                js("loadMarks()");
            } catch (Exception e) { MichiCore.log("試験|通らない道失敗|" + e); }
        }
        if (i.getBooleanExtra("test_useroute", false)) { js("useRoute(lst('routes')[0])"); MichiCore.log("試験|いつもの道を使う|" + MichiCore.list(this, "routes").length() + "件"); }
        if (i.getBooleanExtra("test_clear_tracks", false)) MichiCore.clearTracks(this);
        String tt = i.getStringExtra("test_track");
        if (tt != null) {
            // 試験：走った跡を入れる（見張りが残すのと同じ形。10m おきに点を足す）
            double[] prev = null; int n = 0; boolean first = true;
            for (String q2 : tt.split(";")) {
                String[] xy = q2.split(","); double[] p = {Double.parseDouble(xy[0]), Double.parseDouble(xy[1])};
                if (prev != null) {
                    double dm = jp.michi.core.Graph.meters(prev[0], prev[1], p[0], p[1]); int k = Math.max(1, (int) (dm / 10));
                    for (int j = 1; j < k; j++) { MichiCore.addTrackPoint(this, prev[0] + (p[0] - prev[0]) * j / k, prev[1] + (p[1] - prev[1]) * j / k, false); n++; }
                }
                MichiCore.addTrackPoint(this, p[0], p[1], first); first = false; n++; prev = p;
            }
            MichiCore.log("試験|走った跡を入れた|" + n + "点");
        }
        if (i.getBooleanExtra("test_clear_marks", false)) { MichiCore.saveMarks(this, new JSONArray()); js("loadMarks()"); MichiCore.log("試験|書き込みを消した"); }
        String o = i.getStringExtra("test_origin"), d = i.getStringExtra("test_dest"), mk = i.getStringExtra("test_mark");
        if ("route".equals(mk) && MichiCore.route != null && MichiCore.route.line.size() > 3) {
            // 試験：今の道順の3分の1の所に「通れない」を書く
            double[] p = MichiCore.route.line.get(MichiCore.route.line.size() / 3);
            mk = p[0] + "," + p[1] + ",block";
        }
        if (mk != null && !"route".equals(mk)) {
            String[] a = mk.split(",");
            try {
                JSONArray m = MichiCore.marks(this);
                m.put(new JSONObject().put("lat", Double.parseDouble(a[0])).put("lon", Double.parseDouble(a[1])).put("type", a[2]).put("memo", "試験"));
                MichiCore.saveMarks(this, m);
                MichiCore.log("試験|書き込み|" + a[2]);
                js("loadMarks()");
            } catch (Exception e) { MichiCore.log("試験|書き込み失敗|" + e); }
        }
        if (o != null && d != null) {
            String[] oa = o.split(","), da = d.split(",");
            boolean go = i.getBooleanExtra("test_go", false);
            bg.execute(() -> {
                try {
                    JSONArray vias = new JSONArray();
                    String tv = i.getStringExtra("test_vias");
                    if (tv != null) for (String p : tv.split(";")) { String[] q2 = p.split(","); vias.put(new JSONArray().put(Double.parseDouble(q2[0])).put(Double.parseDouble(q2[1]))); }
                    JSONObject r = MichiCore.makeRoute(this, Double.parseDouble(oa[0]), Double.parseDouble(oa[1]), Double.parseDouble(da[0]), Double.parseDouble(da[1]), vias);
                    String tn = i.getStringExtra("test_near");
                    if (tn != null && r.optBoolean("ok")) {
                        String[] q3 = tn.split(",");
                        double la = Double.parseDouble(q3[0]), lo = Double.parseDouble(q3[1]);
                        java.util.List<jp.michi.core.Router.Route> cs = MichiCore.cands;
                        for (int k = 0; k < cs.size(); k++) {
                            double best = 1e9;
                            for (double[] p : cs.get(k).line) best = Math.min(best, jp.michi.core.Graph.meters(p[0], p[1], la, lo));
                            MichiCore.log(String.format(Locale.ROOT, "試験|近く|%d|%.0f", k + 1, best));
                        }
                    }
                    int sel = i.getIntExtra("test_select", 0);
                    if (sel > 0) MichiCore.select(sel);
                    MichiCore.log("試験|道順|" + r.optBoolean("ok") + "|" + r.optDouble("km") + "|" + r.optJSONArray("kmByWidth") + "|経由地" + (r.has("wps") ? r.getJSONArray("wps").length() : 0) + "|" + r.optString("msg"));
                    if (r.has("url")) MichiCore.log("試験|URL|" + r.getString("url").replace("?", " ").replace("&", " "));
                    js("setDest(" + da[0] + "," + da[1] + ",'試験の目的地',false)");
                    js("showRoute(" + r + "," + i.getIntExtra("test_select", 0) + ")");
                    String tsv = i.getStringExtra("test_saveroute");
                    if (tsv != null && r.optBoolean("ok")) js("saveRoute(" + q(tsv) + ")");
                    if (go && r.optBoolean("ok")) ui.post(() -> startWatch(true));
                } catch (Exception e) { MichiCore.log("試験|道順失敗|" + e); }
            });
        }
    }

    void startWatch(boolean test) {
        Intent w = new Intent(this, MichiWatch.class);
        w.putExtra("test", test);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(w); else startService(w);
    }

    class Bridge {
        @JavascriptInterface public void ready() {
            ui.post(() -> {
                pageReady = true;
                if (!Double.isNaN(myLat)) js(String.format(Locale.ROOT, "onLoc(%.6f,%.6f,0)", myLat, myLon));
                js("loadMarks()");
                handleTest();
            });
        }

        @JavascriptInterface public void route(double dLat, double dLon, String viasJson, String destName) { route2(Double.NaN, Double.NaN, dLat, dLon, viasJson, destName); }

        /** 出発地を決めて道順を作る（oLat が NaN なら今いる場所から） */
        @JavascriptInterface public void route2(double oLat, double oLon, double dLat, double dLon, String viasJson, String destName) {
            bg.execute(() -> {
                try {
                    boolean custom = !Double.isNaN(oLat);
                    if (!custom && Double.isNaN(myLat)) { js("onRoute(" + new JSONObject().put("ok", false).put("msg", "今いる場所がまだ分かりません（GPS を待っています）。地図を長押しして「ここから出発」を選ぶと、そこから作れます") + ")"); return; }
                    JSONObject r = MichiCore.makeRoute(MichiActivity.this, custom ? oLat : myLat, custom ? oLon : myLon, dLat, dLon, new JSONArray(viasJson), custom);
                    if (r.optBoolean("ok")) MichiCore.addHistory(MichiActivity.this, destName, dLat, dLon);
                    js("onRoute(" + r + ")");
                } catch (Exception e) { js("onRoute({ok:false,msg:" + q(String.valueOf(e)) + "})"); }
            });
        }

        @JavascriptInterface public void select(int i) { MichiCore.select(i); }

        @JavascriptInterface public String list(String key) { return MichiCore.list(MichiActivity.this, key).toString(); }

        /** 登録した場所・いつもの道を足す（key = places / routes） */
        @JavascriptInterface public void addTo(String key, String json) {
            try {
                JSONArray a = MichiCore.list(MichiActivity.this, key);
                a.put(new JSONObject(json));
                MichiCore.saveList(MichiActivity.this, key, a);
                MichiCore.log("保存|" + key + "|" + a.length() + "件");
            } catch (Exception e) { MichiCore.log("保存|失敗|" + e); }
        }

        @JavascriptInterface public void delFrom(String key, int idx) {
            JSONArray a = MichiCore.list(MichiActivity.this, key), n = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (i != idx) n.put(a.opt(i));
            MichiCore.saveList(MichiActivity.this, key, n);
        }

        @JavascriptInterface public String avoidLines() { return MichiCore.avoidLines(MichiActivity.this).toString(); }

        /** 走ったことのある道 {lines, km} */
        @JavascriptInterface public String knownLines() { return MichiCore.knownLines(MichiActivity.this).toString(); }

        @JavascriptInterface public void clearTracks() { MichiCore.clearTracks(MichiActivity.this); }

        @JavascriptInterface public void go(String url) {
            ui.post(() -> {
                startWatch(false);
                Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                it.setPackage("com.google.android.apps.maps");
                try { startActivity(it); }
                catch (Exception e) { it.setPackage(null); startActivity(it); }
            });
        }

        // 混雑チェック（Google の地図に、今の道順と交通情報を重ねる別の画面）
        @JavascriptInterface public void traffic() { ui.post(() -> startActivity(new Intent(MichiActivity.this, MichiTraffic.class))); }

        @JavascriptInterface public void stopWatch() { ui.post(() -> stopService(new Intent(MichiActivity.this, MichiWatch.class))); }

        @JavascriptInterface public String marks() { return MichiCore.marks(MichiActivity.this).toString(); }

        @JavascriptInterface public void addMark(double lat, double lon, String type, String memo) {
            try {
                JSONArray m = MichiCore.marks(MichiActivity.this);
                m.put(new JSONObject().put("lat", lat).put("lon", lon).put("type", type).put("memo", memo).put("t", System.currentTimeMillis()));
                MichiCore.saveMarks(MichiActivity.this, m);
            } catch (Exception e) { MichiCore.log("書き込み|失敗|" + e); }
        }

        @JavascriptInterface public void delMark(int idx) {
            JSONArray m = MichiCore.marks(MichiActivity.this), n = new JSONArray();
            for (int i = 0; i < m.length(); i++) if (i != idx) n.put(m.opt(i));
            MichiCore.saveMarks(MichiActivity.this, n);
        }

        @JavascriptInterface public String settings() {
            SharedPreferences p = MichiCore.prefs(MichiActivity.this);
            try {
                return new JSONObject().put("width", p.getFloat("width", 2.49f)).put("height", p.getFloat("height", 3.8f))
                        .put("weight", p.getFloat("weight", 20f)).put("large", p.getBoolean("large", true))
                        .put("avoidMotorway", p.getBoolean("avoidMotorway", true)).put("avoidNarrow", p.getBoolean("avoidNarrow", true))
                        .put("avoidSteep", p.getBoolean("avoidSteep", true)).put("preferKnown", p.getBoolean("preferKnown", true)).toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void saveSettings(String json) {
            try {
                JSONObject o = new JSONObject(json);
                MichiCore.prefs(MichiActivity.this).edit()
                        .putFloat("width", (float) o.getDouble("width")).putFloat("height", (float) o.getDouble("height"))
                        .putFloat("weight", (float) o.getDouble("weight")).putBoolean("large", o.getBoolean("large"))
                        .putBoolean("avoidMotorway", o.getBoolean("avoidMotorway")).putBoolean("avoidNarrow", o.getBoolean("avoidNarrow"))
                        .putBoolean("avoidSteep", o.optBoolean("avoidSteep", true)).putBoolean("preferKnown", o.optBoolean("preferKnown", true)).apply();
            } catch (Exception e) { MichiCore.log("設定|失敗|" + e); }
        }

        /**
         * 場所の検索。結果は [{title, sub, lat, lon, src}] で onSearch に返す
         *  ・Google マップのリンクを貼ったとき：リンクをたどって、その場所
         *  ・それ以外：住所・地名（国土地理院）と、会社・お店などの名前（OpenStreetMap の Nominatim。1回押すごとに1回だけ聞く）
         */
        @JavascriptInterface public void search(String text) {
            bg.execute(() -> {
                JSONArray out = new JSONArray();
                String note = "";
                try {
                    if (text.contains("google.") || text.contains("goo.gl")) {
                        JSONObject g = MichiCore.fromGoogle(text);
                        if (g != null && g.has("lat")) out.put(new JSONObject().put("title", g.getString("name")).put("sub", "Google マップのリンク")
                                .put("lat", g.getDouble("lat")).put("lon", g.getDouble("lon")).put("src", "google"));
                        else if (g != null) {
                            out = searchPlaces(g.optString("query"));
                            note = "Google マップのリンクに位置が入っていなかったので、「" + g.optString("query") + "」で探しました。";
                        }
                    } else out = searchPlaces(text);
                } catch (Exception e) { MichiCore.log("検索|失敗|" + e); }
                js("onSearch(" + out + "," + q(note) + ")");
            });
        }

        /** Google マップのアプリで探す（見つけたら［共有］→「トラックみち」で戻ってもらう） */
        @JavascriptInterface public void googleSearch(String text) {
            ui.post(() -> {
                try {
                    Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(text + " 山梨県", "UTF-8")));
                    it.setPackage("com.google.android.apps.maps");
                    try { startActivity(it); } catch (Exception e) { it.setPackage(null); startActivity(it); }
                    MichiCore.log("検索|Googleマップで探す|" + text);
                } catch (Exception e) { MichiCore.log("検索|Googleマップを開けない|" + e); }
            });
        }
    }

    /** 名前・住所で探す（住所・地名＝国土地理院、会社・お店など＝OpenStreetMap の Nominatim）。[{title, sub, lat, lon, src}] */
    JSONArray searchPlaces(String text) {
        JSONArray out = new JSONArray();
        if (text == null || text.trim().isEmpty()) return out;
        try {
            JSONArray a = new JSONArray(MichiCore.http("https://msearch.gsi.go.jp/address-search/AddressSearch?q=" + URLEncoder.encode(text, "UTF-8"), 10000));
            for (int i = 0; i < a.length() && i < 12; i++) {
                JSONObject f = a.getJSONObject(i);
                JSONArray c = f.getJSONObject("geometry").getJSONArray("coordinates");
                out.put(new JSONObject().put("title", f.getJSONObject("properties").optString("title")).put("sub", "住所・地名（国土地理院）")
                        .put("lat", c.getDouble(1)).put("lon", c.getDouble(0)).put("src", "gsi"));
            }
        } catch (Exception e) { MichiCore.log("検索|国土地理院|" + e); }
        try {
            // 山梨県のまわりを先に出す（viewbox は優先するだけで、外も出る）
            JSONArray a = new JSONArray(MichiCore.http("https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=jp&limit=10&accept-language=ja"
                    + "&viewbox=138.2,35.9,139.2,35.2&q=" + URLEncoder.encode(text, "UTF-8"), 10000));
            for (int i = 0; i < a.length(); i++) {
                JSONObject f = a.getJSONObject(i);
                String nm = f.optString("name");
                String disp = f.optString("display_name");
                if (nm.isEmpty()) nm = disp.split(",")[0];
                // 表示名は「名前, 道, 町, 市, 県, 郵便番号, 日本」の順なので、後ろを短くして添える
                String[] parts = disp.split(",\\s*");
                StringBuilder sub = new StringBuilder();
                for (int k = parts.length - 1; k >= 1 && sub.length() < 30; k--) {
                    String pp = parts[k].trim();
                    if (pp.equals("日本") || pp.matches("\\d{3}-\\d{4}")) continue;
                    sub.insert(0, pp + " ");
                }
                out.put(new JSONObject().put("title", nm).put("sub", sub.toString().trim() + "（OpenStreetMap）")
                        .put("lat", f.getDouble("lat")).put("lon", f.getDouble("lon")).put("src", "osm"));
            }
        } catch (Exception e) { MichiCore.log("検索|OpenStreetMap|" + e); }
        int gsi = 0, osm = 0;
        for (int i = 0; i < out.length(); i++) { String sc = out.optJSONObject(i).optString("src"); if (sc.equals("gsi")) gsi++; else if (sc.equals("osm")) osm++; }
        MichiCore.log("検索|結果|国土地理院" + gsi + "|OpenStreetMap" + osm + "|Google0");
        return out;
    }
}
