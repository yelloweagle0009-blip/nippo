package jp.nippo.unkou;

// 雨雲（または積雪）の地図を描く：下に国土地理院の淡色地図、その上に気象庁の画像を少し透かして重ね、正式ルートの目印と凡例を描く

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

public class RadarView extends View {
    Radar.View view = Radar.FULL;
    Radar.Frame frame;
    boolean snow;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    final java.io.File cacheDir;
    Runnable onNeed;   // 足りない画像があるとき、読みに行ってもらう

    public RadarView(Context c) {
        super(c);
        cacheDir = c.getCacheDir();
        txt.setTypeface(Typeface.DEFAULT_BOLD); txt.setColor(0xFF1A1A1A);
        halo.setTypeface(Typeface.DEFAULT_BOLD); halo.setColor(0xFFFFFFFF); halo.setStyle(Paint.Style.STROKE);
    }
    float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    static final float LEGEND = 30;   // 凡例の帯の高さ（dp）

    @Override protected void onMeasure(int w, int h) {
        int W = MeasureSpec.getSize(w);
        double gw = Radar.px(view.e, view.z) - Radar.px(view.w, view.z), gh = Radar.py(view.s, view.z) - Radar.py(view.n, view.z);
        setMeasuredDimension(W, (int) (W * gh / gw + dp(LEGEND)));   // 地図の下に凡例の帯
    }

    // 今の表示に要る画像の URL（下の地図と、雨雲または雪）
    java.util.List<String> needed() {
        java.util.List<String> out = new java.util.ArrayList<>();
        int z = view.z;
        double x0 = Radar.px(view.w, z), x1 = Radar.px(view.e, z), y0 = Radar.py(view.n, z), y1 = Radar.py(view.s, z);
        for (int tx = (int) (x0 / 256); tx <= (int) (x1 / 256); tx++) for (int ty = (int) (y0 / 256); ty <= (int) (y1 / 256); ty++) out.add(Radar.baseUrl(z, tx, ty));
        if (frame != null) {
            int zr = Math.min(z, Radar.MAX_Z);
            double a0 = Radar.px(view.w, zr), a1 = Radar.px(view.e, zr), b0 = Radar.py(view.n, zr), b1 = Radar.py(view.s, zr);
            for (int tx = (int) (a0 / 256); tx <= (int) (a1 / 256); tx++) for (int ty = (int) (b0 / 256); ty <= (int) (b1 / 256); ty++)
                out.add(snow ? Radar.snowUrl(frame, zr, tx, ty) : Radar.rainUrl(frame, zr, tx, ty));
        }
        return out;
    }

    @Override protected void onDraw(Canvas c) {
        int W = getWidth(), H = (int) (getHeight() - dp(LEGEND));   // H は地図の高さ（その下が凡例）
        c.drawColor(0xFFEDEBF0);
        c.save(); c.clipRect(0, 0, W, H);
        boolean missing = false;
        // 下の地図
        int z = view.z;
        double x0 = Radar.px(view.w, z), x1 = Radar.px(view.e, z), y0 = Radar.py(view.n, z);
        float k = (float) (W / (x1 - x0));
        for (int tx = (int) (x0 / 256); tx <= (int) (x1 / 256); tx++) for (int ty = (int) (y0 / 256); ty <= (int) (Radar.py(view.s, z) / 256); ty++) {
            Bitmap b = Radar.mem(Radar.baseUrl(z, tx, ty));
            if (b == null) { missing = true; continue; }
            float L = (float) ((tx * 256 - x0) * k), T = (float) ((ty * 256 - y0) * k);
            p.setAlpha(255); c.drawBitmap(b, null, new RectF(L, T, L + 256 * k, T + 256 * k), p);
        }
        // 雨雲・雪（z=10 の画像を、見る範囲の縮尺に合わせて広げる）
        if (frame != null) {
            int zr = Math.min(z, Radar.MAX_Z); float f = 1 << (z - zr);
            double a0 = Radar.px(view.w, zr), b0 = Radar.py(view.n, zr);
            for (int tx = (int) (a0 / 256); tx <= (int) (Radar.px(view.e, zr) / 256); tx++) for (int ty = (int) (b0 / 256); ty <= (int) (Radar.py(view.s, zr) / 256); ty++) {
                Bitmap b = Radar.mem(snow ? Radar.snowUrl(frame, zr, tx, ty) : Radar.rainUrl(frame, zr, tx, ty));
                if (b == null) { missing = true; continue; }
                if (b.getWidth() < 256) continue;
                float L = (float) ((tx * 256 - a0) * f * k), T = (float) ((ty * 256 - b0) * f * k);
                p.setAlpha(200); c.drawBitmap(b, null, new RectF(L, T, L + 256 * f * k, T + 256 * f * k), p);
            }
        }
        // 正式ルートの目印（峠まわりは紫、ほかは灰）
        txt.setTextSize(dp(13)); halo.setTextSize(dp(13)); halo.setStrokeWidth(dp(3));
        for (String[] m : Radar.MARKS) {
            double lat = Double.parseDouble(m[1]), lng = Double.parseDouble(m[2]);
            float X = (float) ((Radar.px(lng, z) - x0) * k), Y = (float) ((Radar.py(lat, z) - y0) * k);
            if (X < 0 || Y < 0 || X > W || Y > H) continue;
            boolean route = java.util.Arrays.asList(Radar.ROUTE_MARKS).contains(m[0]);
            p.setAlpha(255); p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); c.drawCircle(X, Y, dp(7), p);
            p.setColor(route ? 0xFF5B2C83 : 0xFF6B6B6B); c.drawCircle(X, Y, dp(5), p);
            float tw = txt.measureText(m[0]); float tx = X + dp(8); if (tx + tw > W - dp(4)) tx = X - dp(8) - tw;
            c.drawText(m[0], tx, Y + dp(5), halo); c.drawText(m[0], tx, Y + dp(5), txt);
        }
        // 出典（左下）
        txt.setTextSize(dp(10)); halo.setTextSize(dp(10)); halo.setStrokeWidth(dp(3));
        String src = "出典：気象庁・地理院タイル（加工して表示）";
        c.drawText(src, dp(6), H - dp(6), halo); c.drawText(src, dp(6), H - dp(6), txt);
        c.restore();
        // 凡例（地図の下の帯。弱い→強いの順に左から）
        int[] rgb = snow ? Radar.SNOW_RGB : Radar.RAIN_RGB; String[] cat = snow ? Radar.SNOW_CAT : Radar.RAIN_CAT;
        float top = H, bw = (float) W / rgb.length;
        txt.setTextSize(dp(11));
        for (int i = 0; i < rgb.length; i++) {
            p.setAlpha(255); p.setStyle(Paint.Style.FILL); p.setColor(0xFF000000 | rgb[i]);
            c.drawRect(i * bw, top, (i + 1) * bw, top + dp(LEGEND), p);
            int r = (rgb[i] >> 16) & 255, g = (rgb[i] >> 8) & 255, b = rgb[i] & 255;
            boolean dark = r * 0.299 + g * 0.587 + b * 0.114 < 150;
            txt.setColor(dark ? 0xFFFFFFFF : 0xFF1A1A1A);
            String t = cat[i];
            float ts = dp(11); txt.setTextSize(ts);
            while (txt.measureText(t) > bw - dp(3) && ts > dp(7)) { ts -= dp(0.5f); txt.setTextSize(ts); }   // 枠に収まるまで字を小さく
            c.drawText(t, i * bw + (bw - txt.measureText(t)) / 2, top + dp(LEGEND) / 2 + ts / 3, txt);
        }
        txt.setColor(0xFF1A1A1A);
        if (missing && onNeed != null) onNeed.run();
    }
}
