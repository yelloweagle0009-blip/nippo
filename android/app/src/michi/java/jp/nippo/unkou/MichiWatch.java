package jp.nippo.unkou;

// トラック道しるべ：走行中の見張り（Google マップのナビの後ろで動く）
//  ・道順から 60m 以上離れた位置が2回続いたら「ルートから外れました」と声で知らせる
//  ・今いる道が 3m未満・大型車通行止め・高さ制限（車より低い）なら声で知らせる
//  ・自分で書いた「通れない」「注意」の地点の 200m 手前で知らせる（メモがあれば読み上げる）
//  ・走った跡を残す（次に道順を作るとき、走ったことのある道を最優先にする）
//  ・同じ知らせは 60 秒に1回まで。通知の「やめる」で止まる。目的地の 100m 以内に入ったら自分で止まる

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jp.michi.core.Graph;
import jp.michi.core.Router;
import jp.michi.core.Vehicle;

public class MichiWatch extends Service implements LocationListener {
    TextToSpeech tts;
    boolean ttsReady;
    int offCount;
    final Map<String, Long> lastSaid = new HashMap<>();
    Vehicle vehicle;
    final Handler h = new Handler(Looper.getMainLooper());

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        if (i != null && "stop".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel("watch", "走行中の見張り", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, MichiWatch.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "watch") : new Notification.Builder(this);
        Notification n = nb.setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("道しるべが見張っています")
                .setContentText("ルートから外れたら・細い道に近づいたら声で知らせます")
                .addAction(new Notification.Action.Builder(null, "やめる", stop).build())
                .setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        else startForeground(7, n);
        tts = new TextToSpeech(this, st -> { ttsReady = st == TextToSpeech.SUCCESS; if (ttsReady) tts.setLanguage(Locale.JAPAN); });
        Graph g = MichiCore.graph(this);
        vehicle = MichiCore.vehicle(this, g);
        MichiCore.log("見張り|始めた");
        if (i != null && i.getBooleanExtra("test", false)) h.postDelayed(this::selfTest, 1500);
        else startGps();
        return START_STICKY;
    }

    void startGps() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try { ((LocationManager) getSystemService(LOCATION_SERVICE)).requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 0, this); }
        catch (Exception e) { MichiCore.log("見張り|GPS取れない|" + e); }
    }

    @Override
    public void onDestroy() {
        try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this); } catch (Exception ignore) { }
        if (tts != null) tts.shutdown();
        MichiCore.log("見張り|止めた");
        super.onDestroy();
    }

    double tLat = Double.NaN, tLon = Double.NaN; boolean newTrip = true;

    @Override public void onLocationChanged(Location l) {
        // 走った跡を残す（精度30m以内で、前の点から10m以上動いたとき）。次に道順を作るとき、走ったことのある道を優先する
        if (!l.hasAccuracy() || l.getAccuracy() <= 30) {
            if (Double.isNaN(tLat) || Graph.meters(tLat, tLon, l.getLatitude(), l.getLongitude()) >= 10) {
                MichiCore.addTrackPoint(this, l.getLatitude(), l.getLongitude(), newTrip);
                newTrip = false; tLat = l.getLatitude(); tLon = l.getLongitude();
            }
        }
        check(l.getLatitude(), l.getLongitude());
    }
    @Override public void onStatusChanged(String p, int s, Bundle e) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    /** 1つの位置について見張る。言ったことを返す（試験用） */
    String check(double lat, double lon) {
        StringBuilder said = new StringBuilder();
        Router.Route r = MichiCore.route;
        Graph g = MichiCore.graph;
        if (r != null && Graph.meters(lat, lon, MichiCore.destLat, MichiCore.destLon) < 100) {
            say("arrive", "目的地の近くです。見張りを終わります", said);
            h.postDelayed(this::stopSelf, 4000);
            return said.toString();
        }
        if (r != null) {
            double d = distToLine(r.line, lat, lon);
            if (d > 60) { if (++offCount >= 2) say("off", "道しるべのルートから外れました", said); }
            else offCount = 0;
        }
        if (g != null) {
            int e = g.nearestEdge(lat, lon, 20);
            if (e >= 0) {
                int w = Graph.u(g.eW[e]);
                if (w == Graph.W_LT3) say("narrow", "この道は幅3メートル未満です", said);
                int hh = Graph.u(g.eH[e]);
                if (hh > 0 && hh / 10.0 < vehicle.heightM + 0.05) say("height", String.format(Locale.JAPAN, "高さ制限 %.1fメートルの道です", hh / 10.0), said);
                if (g.eBan[e] > 0 && !vehicle.allows(g, e) && Graph.u(g.eW[e]) != Graph.W_LT3) say("ban", "大型車が通れない規制の道です", said);
            }
        }
        JSONArray m = MichiCore.marks(this);
        for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.optJSONObject(i);
            if (o == null) continue;
            String type = o.optString("type");
            if (!"block".equals(type) && !"caution".equals(type)) continue;
            if (Graph.meters(lat, lon, o.optDouble("lat"), o.optDouble("lon")) < 200) {
                String memo = o.optString("memo");
                say("mark" + i, ("block".equals(type) ? "この先、通れない書き込みがあります" : "この先、注意の書き込みがあります")
                        + (memo.isEmpty() || "試験".equals(memo) ? "" : "。" + memo), said);
            }
        }
        return said.toString();
    }

    void say(String key, String text, StringBuilder said) {
        long now = System.currentTimeMillis();
        Long last = lastSaid.get(key);
        if (last != null && now - last < 60000) return;
        lastSaid.put(key, now);
        said.append(text).append("／");
        MichiCore.log("見張り|声|" + text);
        if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_ADD, null, key);
    }

    static double distToLine(List<double[]> line, double lat, double lon) {
        double k = 111320 * Math.cos(Math.toRadians(lat)), best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < line.size(); i++) {
            double[] a = line.get(i), b = line.get(i + 1);
            double ax = (a[1] - lon) * k, ay = (a[0] - lat) * 110540, bx = (b[1] - lon) * k, by = (b[0] - lat) * 110540;
            double vx = bx - ax, vy = by - ay, l2 = vx * vx + vy * vy;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * vx + ay * vy) / l2));
            best = Math.min(best, Math.hypot(ax + t * vx, ay + t * vy));
        }
        return best;
    }

    /** 試験：道順の上→道順から200m離れた所（2回）→道順の上、の順に位置を入れて、言ったことを記録する */
    void selfTest() {
        Router.Route r = MichiCore.route;
        if (r == null || r.line.size() < 10) { MichiCore.log("試験|見張り|道順が無い"); return; }
        double[] p = r.line.get(r.line.size() / 3);
        String a = check(p[0], p[1]);
        String b1 = check(p[0] + 0.002, p[1] + 0.002);
        String b2 = check(p[0] + 0.002, p[1] + 0.002);
        offCount = 0;
        String c = check(p[0], p[1]);
        MichiCore.log("試験|見張り|上=" + a + "|離れ1=" + b1 + "|離れ2=" + b2 + "|戻り=" + c);
    }
}
