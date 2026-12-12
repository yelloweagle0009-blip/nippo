package jp.nippo.unkou;

// 雨雲レーダーと雪の分布図：気象庁の地図の画像（タイル）を読んで重ねる。下の地図は国土地理院の淡色地図
//  2026-12-10 に気象庁の「雨雲の動き」「今後の雪」の画面が裏で読み込んでいるものを開いて確かめた：
//   雨雲（降水の強さ）：jmatile/data/nowc/targetTimes_N1.json（実況、5分ごと・3時間分）・targetTimes_N2.json（予報、5分ごと・1時間先まで）
//     画像は nowc/{basetime}/none/{validtime}/surf/hrpns/{z}/{x}/{y}.png（z は10まで）。時刻は世界標準時（日本時間−9時間）
//   今後の雨（降水短時間予報・1時間雨量）：jmatile/data/rasrf/targetTimes.json（2026-12-13 に確かめた）。一番新しい10分ごとの発表に1〜6時間先（member immed）、
//     一番新しい毎正時の発表に7〜15時間先（member none）がある。画像は rasrf/{basetime}/{member}/{validtime}/surf/rasrf/{z}/{x}/{y}.png（z=10 まである）
//     色は雨雲と同じ8色（画像の画素で 242,242,255／160,210,255／33,140,255／0,65,255／250,245,0 を確かめた）。凡例も 1・5・10・20・30・50・80 mm で同じ
//   積雪の深さ：jmatile/data/snow/targetTimes.json（解析と6時間先までの予想、1時間ごと）・画像は snow/{basetime}/none/{validtime}/surf/snowd/{z}/{x}/{y}.png
//   色：画像の色は気象庁の「気象情報の配色に関する設定指針」（https://www.jma.go.jp/jma/kishou/info/colorguide/HPColorGuide_202007.pdf 表2-1）の8色だけで、
//     雨雲の画像に 242,242,255／160,210,255／33,140,255／0,65,255／250,245,0、雪の画像に 160,210,255／33,140,255／0,65,255 が入っていることを実物の画像で確かめた
//   使ってよいか：気象庁ホームページは「公共データ利用規約（第1.0版）」で、出典を書けば使える（https://www.jma.go.jp/jma/kishou/info/coment.html）
//     地理院タイルは、アプリの中でその場で読み込むなら出典の明示だけで申請は要らない（https://maps.gsi.go.jp/development/ichiran.html）

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

public class Radar {
    static final String N1 = "https://www.jma.go.jp/bosai/jmatile/data/nowc/targetTimes_N1.json";
    static final String N2 = "https://www.jma.go.jp/bosai/jmatile/data/nowc/targetTimes_N2.json";
    static final String RAIN_TILE = "https://www.jma.go.jp/bosai/jmatile/data/nowc/%s/none/%s/surf/hrpns/%d/%d/%d.png";
    static final String RASRF_TIMES = "https://www.jma.go.jp/bosai/jmatile/data/rasrf/targetTimes.json";
    static final String RASRF_TILE = "https://www.jma.go.jp/bosai/jmatile/data/rasrf/%s/%s/%s/surf/rasrf/%d/%d/%d.png";
    static final String SNOW_TIMES = "https://www.jma.go.jp/bosai/jmatile/data/snow/targetTimes.json";
    static final String SNOW_TILE = "https://www.jma.go.jp/bosai/jmatile/data/snow/%s/none/%s/surf/snowd/%d/%d/%d.png";
    static final String BASE_TILE = "https://cyberjapandata.gsi.go.jp/xyz/pale/%d/%d/%d.png";
    static final int MAX_Z = 10;   // 気象庁の雨雲・雪の画像は z=10 まで（画面を拡大しても z=10 の画像を読んでいた）

    // 色と区分（弱い順）。雨は mm/h、雪は cm
    static final int[] RAIN_RGB = {0xF2F2FF, 0xA0D2FF, 0x218CFF, 0x0041FF, 0xFAF500, 0xFF9900, 0xFF2800, 0xB40068};
    static final String[] RAIN_CAT = {"1未満", "1〜5", "5〜10", "10〜20", "20〜30", "30〜50", "50〜80", "80以上"};
    static final String[] RAIN_LABEL = {"1mm未満", "1〜5mm", "5〜10mm", "10〜20mm", "20〜30mm", "30〜50mm", "50〜80mm", "80mm以上"};
    // 雨の強さの言葉（気象庁「雨の強さと降り方」 https://www.jma.go.jp/jma/kishou/know/yougo_hp/amehyo.html 。10mm未満は言葉の決まりが無いので数字だけ）
    static final String[] RAIN_WORD = {"", "", "", "やや強い雨", "強い雨", "激しい雨", "非常に激しい雨", "猛烈な雨"};
    static final int[] SNOW_RGB = {0xA0D2FF, 0x218CFF, 0x0041FF, 0xFAF500, 0xFF9900, 0xFF2800, 0xB40068};
    static final String[] SNOW_CAT = {"5以下", "5〜20", "20〜50", "50〜100", "100〜150", "150〜200", "200以上"};
    static final String[] SNOW_LABEL = {"5cm以下", "5〜20cm", "20〜50cm", "50〜100cm", "100〜150cm", "150〜200cm", "200cm以上"};

    // 地図に出す目印（緯度経度は小数2桁＝約1kmに丸めた目安。家の場所は入れない）。峠と河口湖大橋は Google マップの地点
    static final String[][] MARKS = {
            {"積地", "35.61", "138.62"}, {"御坂峠", "35.559", "138.765"}, {"河口湖大橋", "35.512", "138.764"}, {"卸地", "35.48", "138.73"},
            {"国母", "35.62", "138.55"}, {"会社", "35.66", "138.51"}, {"車庫", "35.64", "138.49"}};
    // ルート上で「今とこれから」を数字で出す所
    static final String[] ROUTE_MARKS = {"積地", "御坂峠", "河口湖大橋", "卸地"};

    // 見る範囲（全体＝関係地すべて、ルート＝峠のまわり）
    static class View { String name; int z; double n, s, w, e; View(String name, int z, double n, double s, double w, double e) { this.name = name; this.z = z; this.n = n; this.s = s; this.w = w; this.e = e; } }
    static final View FULL = new View("全体", 10, 35.76, 35.44, 138.40, 138.82);
    static final View ROUTE = new View("ルート", 11, 35.645, 35.455, 138.58, 138.80);

    static double px(double lng, int z) { return (lng + 180) / 360 * 256 * (1 << z); }
    static double py(double lat, int z) { double r = Math.toRadians(lat); return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * 256 * (1 << z); }

    // ===== 時刻 =====
    // rasrf＝今後の雨（1時間雨量の予報）。member は画像の置き場所の名前
    static class Frame { String base, valid, member = "none"; long ms; boolean future, rasrf;
        String key() { return rasrf ? "rasrf." + member + "." + base : base; } }
    static long utc(String s) {
        try { SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.parse(s).getTime(); }
        catch (Exception e) { return 0; }
    }
    // 雨雲：実況は最新から2時間前まで10分ごと、予報は1時間先まで10分ごと（最新の実況も入れる）
    static List<Frame> rainFrames(String n1, String n2) throws Exception { return rainFrames(n1, n2, null); }
    // その先は「今後の雨」で15時間先まで1時間ごと
    static List<Frame> rainFrames(String n1, String n2, String rasrf) throws Exception {
        List<Frame> out = new ArrayList<>();
        JSONArray a = new JSONArray(n1);
        long latest = 0;
        for (int i = 0; i < a.length(); i++) latest = Math.max(latest, utc(a.getJSONObject(i).getString("validtime")));
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i); long t = utc(o.getString("validtime"));
            if (t != latest && (latest - t > 2 * 3600_000L || (latest - t) % 600_000L != 0)) continue;
            Frame f = new Frame(); f.base = o.getString("basetime"); f.valid = o.getString("validtime"); f.ms = t; out.add(f);
        }
        if (n2 != null) {
            JSONArray b = new JSONArray(n2);
            for (int i = 0; i < b.length(); i++) {
                JSONObject o = b.getJSONObject(i); long t = utc(o.getString("validtime"));
                if (t <= latest || (t - latest) % 600_000L != 0) continue;
                Frame f = new Frame(); f.base = o.getString("basetime"); f.valid = o.getString("validtime"); f.ms = t; f.future = true; out.add(f);
            }
        }
        long end = latest; for (Frame f : out) end = Math.max(end, f.ms);
        if (rasrf != null) out.addAll(rasrfFrames(rasrf, end));
        Collections.sort(out, (x, y) -> Long.compare(x.ms, y.ms));
        return out;
    }
    // 今後の雨：一番新しい発表（1〜6時間先）と、一番新しい毎正時の発表（7〜15時間先）。after より後の時刻だけ
    static List<Frame> rasrfFrames(String body, long after) throws Exception {
        JSONArray a = new JSONArray(body);
        String b1 = "", b2 = "";
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i); String bt = o.getString("basetime"), vt = o.getString("validtime");
            if (bt.equals(vt)) continue;   // 解析（実況）は使わない
            if ("immed".equals(o.optString("member")) && bt.compareTo(b1) > 0) b1 = bt;
            if ("none".equals(o.optString("member")) && bt.compareTo(b2) > 0) b2 = bt;
        }
        List<Frame> out = new ArrayList<>(); long end1 = after;
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i); String bt = o.getString("basetime"), vt = o.getString("validtime"), m = o.optString("member");
            if (bt.equals(vt) || !bt.equals(pass == 0 ? b1 : b2) || !m.equals(pass == 0 ? "immed" : "none")) continue;
            long t = utc(vt);
            if (t <= (pass == 0 ? after : end1)) continue;
            boolean dup = false; for (Frame f : out) if (f.ms == t) dup = true; if (dup) continue;
            Frame f = new Frame(); f.base = bt; f.valid = vt; f.member = m; f.ms = t; f.future = true; f.rasrf = true; out.add(f);
            if (pass == 0) end1 = Math.max(end1, t);
        }
        return out;
    }
    // 雪：一番新しい basetime の、今から6時間先まで（1時間ごと）と、過去3時間
    static List<Frame> snowFrames(String body, long now) throws Exception {
        List<Frame> out = new ArrayList<>();
        JSONArray a = new JSONArray(body);
        String newest = "";
        for (int i = 0; i < a.length(); i++) { String bt = a.getJSONObject(i).getString("basetime"); if (bt.compareTo(newest) > 0) newest = bt; }
        long bms = utc(newest);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String bt = o.getString("basetime"), vt = o.getString("validtime"); long t = utc(vt);
            boolean fc = !bt.equals(vt);
            if (fc && !bt.equals(newest)) continue;            // 予想は一番新しい発表だけ
            if (!fc && bms - t > 3 * 3600_000L) continue;      // 解析は3時間前まで
            Frame f = new Frame(); f.base = bt; f.valid = vt; f.ms = t; f.future = fc; out.add(f);
        }
        Collections.sort(out, (x, y) -> Long.compare(x.ms, y.ms));
        return out;
    }

    // ===== 色から区分 =====
    static int cat(int argb, int[] rgb) {
        if ((argb >>> 24) == 0) return -1;   // 透明＝雨（雪）なし
        int c = argb & 0xFFFFFF, best = -1, bd = Integer.MAX_VALUE;
        for (int i = 0; i < rgb.length; i++) {
            int dr = ((c >> 16) & 255) - ((rgb[i] >> 16) & 255), dg = ((c >> 8) & 255) - ((rgb[i] >> 8) & 255), db = (c & 255) - (rgb[i] & 255);
            int d = dr * dr + dg * dg + db * db; if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    // ===== 画像を読む（雨雲・雪はメモリに、下の地図は7日間ファイルに残す） =====
    static final Map<String, Bitmap> MEM = new LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 120; }
    };
    static Bitmap mem(String url) { synchronized (MEM) { return MEM.get(url); } }
    static Bitmap load(String url, File cacheDir) {
        Bitmap b = mem(url); if (b != null) return b;
        File f = null;
        if (cacheDir != null) {
            f = new File(cacheDir, url.replaceAll("[^A-Za-z0-9]", "_"));
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7 * 86400_000L) { b = BitmapFactory.decodeFile(f.getPath()); if (b != null) { synchronized (MEM) { MEM.put(url, b); } return b; } }
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(20000);
            try {
                if (c.getResponseCode() == 404) { b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }   // その場所の画像が無い＝何も無い
                else {
                    byte[] data; try (InputStream in = c.getInputStream()) { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n); data = o.toByteArray(); }
                    b = BitmapFactory.decodeByteArray(data, 0, data.length);
                    if (b != null && f != null) try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); } catch (Exception ignored) {}
                }
            } finally { c.disconnect(); }
        } catch (Exception e) { return null; }
        if (b != null) synchronized (MEM) { MEM.put(url, b); }
        return b;
    }
    static String rainUrl(Frame f, int z, int x, int y) {
        return f.rasrf ? String.format(Locale.US, RASRF_TILE, f.base, f.member, f.valid, z, x, y) : String.format(Locale.US, RAIN_TILE, f.base, f.valid, z, x, y);
    }
    static String snowUrl(Frame f, int z, int x, int y) { return String.format(Locale.US, SNOW_TILE, f.base, f.valid, z, x, y); }
    static String baseUrl(int z, int x, int y) { return String.format(Locale.US, BASE_TILE, z, x, y); }

    // ある地点の区分を読む（画像は z=10）。読めなければ -2
    static int at(Frame f, boolean snow, double lat, double lng) {
        double gx = px(lng, MAX_Z), gy = py(lat, MAX_Z);
        int tx = (int) (gx / 256), ty = (int) (gy / 256);
        String url = snow ? snowUrl(f, MAX_Z, tx, ty) : rainUrl(f, MAX_Z, tx, ty);
        Bitmap b = load(url, null);
        if (b == null) return -2;
        if (b.getWidth() < 256) return -1;
        int ix = (int) (gx - tx * 256), iy = (int) (gy - ty * 256);
        return cat(b.getPixel(Math.min(255, ix), Math.min(255, iy)), snow ? SNOW_RGB : RAIN_RGB);
    }
    static double[] mark(String name) { for (String[] m : MARKS) if (m[0].equals(name)) return new double[]{Double.parseDouble(m[1]), Double.parseDouble(m[2])}; return null; }
}
