package jp.nippo.unkou;

// トラック道しるべ（試作）の画面
//  ・地図（地理院タイル）に今いる場所を出す。地図を長押しすると「目的地にする／通れない／注意／メモ」を選べる
//  ・「道順を作る」：車の大きさに合わせて、3m未満の道・一方通行の逆・大型車通行止め・高さ／重量制限・自分で書いた「通れない」を外した道順を作る
//    道幅ごとに色分けして描く（緑＝5.5m以上、黄＝3〜5.5m、灰＝幅が分からない）
//  ・「Google マップで出発」：道順の曲がり角を経由地（最大9か所）にして Google マップのナビを始め、同時に見張りを始める
//    見張りは、ルートから外れたら・細い道や通れない書き込みに近づいたら声で知らせる（MichiWatch）
//  ・位置は外に送らない。インターネットは地図の画像・地図の部品・住所検索だけ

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

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
                    JSONObject r = MichiCore.makeRoute(this, Double.parseDouble(oa[0]), Double.parseDouble(oa[1]), Double.parseDouble(da[0]), Double.parseDouble(da[1]));
                    MichiCore.log("試験|道順|" + r.optBoolean("ok") + "|" + r.optDouble("km") + "|" + r.optJSONArray("kmByWidth") + "|経由地" + (r.has("wps") ? r.getJSONArray("wps").length() : 0) + "|" + r.optString("msg"));
                    if (r.has("url")) MichiCore.log("試験|URL|" + r.getString("url").replace("?", " ").replace("&", " "));
                    js("showRoute(" + r + ")");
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

        @JavascriptInterface public void route(double dLat, double dLon) {
            bg.execute(() -> {
                try {
                    if (Double.isNaN(myLat)) { js("onRoute(" + new JSONObject().put("ok", false).put("msg", "今いる場所がまだ分かりません（GPS を待っています）") + ")"); return; }
                    js("onRoute(" + MichiCore.makeRoute(MichiActivity.this, myLat, myLon, dLat, dLon) + ")");
                } catch (Exception e) { js("onRoute({ok:false,msg:" + q(String.valueOf(e)) + "})"); }
            });
        }

        @JavascriptInterface public void routeFrom(double oLat, double oLon, double dLat, double dLon) {
            bg.execute(() -> {
                try { js("onRoute(" + MichiCore.makeRoute(MichiActivity.this, oLat, oLon, dLat, dLon) + ")"); }
                catch (Exception e) { js("onRoute({ok:false,msg:" + q(String.valueOf(e)) + "})"); }
            });
        }

        @JavascriptInterface public void go(String url) {
            ui.post(() -> {
                startWatch(false);
                Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                it.setPackage("com.google.android.apps.maps");
                try { startActivity(it); }
                catch (Exception e) { it.setPackage(null); startActivity(it); }
            });
        }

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
                        .put("avoidMotorway", p.getBoolean("avoidMotorway", true)).put("avoidNarrow", p.getBoolean("avoidNarrow", true)).toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void saveSettings(String json) {
            try {
                JSONObject o = new JSONObject(json);
                MichiCore.prefs(MichiActivity.this).edit()
                        .putFloat("width", (float) o.getDouble("width")).putFloat("height", (float) o.getDouble("height"))
                        .putFloat("weight", (float) o.getDouble("weight")).putBoolean("large", o.getBoolean("large"))
                        .putBoolean("avoidMotorway", o.getBoolean("avoidMotorway")).putBoolean("avoidNarrow", o.getBoolean("avoidNarrow")).apply();
            } catch (Exception e) { MichiCore.log("設定|失敗|" + e); }
        }

        /** 住所・施設名の検索（国土地理院の住所検索） */
        @JavascriptInterface public void search(String text) {
            bg.execute(() -> {
                try {
                    URL u = new URL("https://msearch.gsi.go.jp/address-search/AddressSearch?q=" + URLEncoder.encode(text, "UTF-8"));
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(10000); c.setReadTimeout(15000);
                    try (InputStream in = c.getInputStream()) {
                        ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        js("onSearch(" + new String(bo.toByteArray(), StandardCharsets.UTF_8) + ")");
                    }
                } catch (Exception e) { js("onSearch([])"); }
            });
        }
    }
}
