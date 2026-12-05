package jp.nippo.koyomi;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** 月の形を描く（月齢から、光っている側と欠けている側を描き分ける。日本から見た向き：満ちていくときは右側が光る） */
final class MoonDraw {
    private MoonDraw() {}

    static final double SYNODIC = 29.530588861;
    static final int LIGHT = 0xFFFFD54F, DARK = 0xFF455A64;

    static void draw(Canvas c, float cx, float cy, float r, double age) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(DARK);
        c.drawCircle(cx, cy, r, p);
        double ph = (age % SYNODIC) / SYNODIC;          // 0=新月, 0.5=満月
        double k = Math.cos(ph * 2 * Math.PI);           // 1=新月 … -1=満月
        float w = (float) (r * Math.abs(k));             // 明暗の境目の楕円の横半径
        boolean waxing = ph < 0.5;
        Path path = new Path();
        RectF circle = new RectF(cx - r, cy - r, cx + r, cy + r);
        RectF ell = new RectF(cx - w, cy - r, cx + w, cy + r);
        // 光っている側の半円
        path.arcTo(circle, -90, waxing ? 180 : -180, false);
        // 境目：半月より細いときは光の側へ、太いときは反対側へふくらむ
        boolean gibbous = k < 0;
        float sweep = waxing ? (gibbous ? 180 : -180) : (gibbous ? -180 : 180);
        path.arcTo(ell, 90, sweep, false);
        path.close();
        p.setColor(LIGHT);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, r / 10f));
        p.setColor(0x55000000);
        c.drawCircle(cx, cy, r, p);
    }

    /** ウィジェット用の小さな画像 */
    static Bitmap bitmap(int px, double age) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        draw(new Canvas(b), px / 2f, px / 2f, px / 2f - 1, age);
        return b;
    }

    /** 次の月相まで：{月相, 何日後}（30日以内に見つからなければ null） */
    static int[] nextPhase(int dayNo) {
        for (int d = dayNo + 1; d <= dayNo + 30; d++) {
            int[] p = Koyomi.phaseOn(d);
            if (p != null) return new int[]{p[0], d - dayNo};
        }
        return null;
    }
}
