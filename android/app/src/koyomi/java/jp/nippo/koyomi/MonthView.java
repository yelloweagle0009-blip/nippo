package jp.nippo.koyomi;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 1か月の表。日曜と祝日は赤、土曜は青。六曜・祝日名・予定・自分の休みを1マスに描く */
public class MonthView extends View {
    public interface Listener {
        void onDayTap(int dayNo);
        void onDayLongPress(int dayNo);
        void onSwipe(int dir); // +1 次の月, -1 前の月
    }

    public static final int RED = 0xFFD32F2F, BLUE = 0xFF1565C0, INK = 0xFF212121, GRAY = 0xFF9E9E9E,
            LINE = 0xFFE0E0E0, TODAY = 0xFFFF7043, SEL = 0x2242A5F5, OFF = 0x1A43A047, HOLBG = 0x12D32F2F, TAIAN = 0xFFC2185B;

    private int year, month;
    private int firstDay;          // 表の左上の日（日の番号）
    private int selected = -1, today;
    private boolean mondayFirst;
    private int rokuyoMode;
    private boolean showLunar;
    private float scale = 1f;
    private boolean showKichi = true, showKyo = false, showMoon = true, showSekki = true;
    private Map<Integer, List<EventRepo.Ev>> events = Collections.emptyMap();
    private Set<Integer> offDays = Collections.emptySet();
    private Map<Integer, String> offLabels = Collections.emptyMap();
    /** 休みの登録画面で選んでいる日 */
    private Set<Integer> picked = Collections.emptySet();
    private Listener listener;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector gd;
    private final float dp;

    public MonthView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                int d = dayAt(e.getX(), e.getY());
                if (d >= 0 && listener != null) listener.onDayTap(d);
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                int d = dayAt(e.getX(), e.getY());
                if (d >= 0 && listener != null) listener.onDayLongPress(d);
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || b == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (Math.abs(dx) > Math.abs(dy) * 1.3 && Math.abs(dx) > 60 * dp) { if (listener != null) listener.onSwipe(dx < 0 ? 1 : -1); return true; }
                if (Math.abs(dy) > Math.abs(dx) * 1.3 && Math.abs(dy) > 80 * dp) { if (listener != null) listener.onSwipe(dy < 0 ? 1 : -1); return true; }
                return false;
            }
        });
    }

    public void setListener(Listener l) { listener = l; }

    public void setMonth(int y, int m, boolean monFirst, int rokuyo, boolean lunar, int textSize) {
        year = y; month = m; mondayFirst = monFirst; rokuyoMode = rokuyo; showLunar = lunar;
        scale = textSize == 0 ? 0.9f : textSize == 2 ? 1.25f : 1.05f;
        int d1 = Koyomi.dayNo(y, m, 1);
        int w = Koyomi.weekday(d1);
        int shift = mondayFirst ? (w + 6) % 7 : w;
        firstDay = d1 - shift;
        today = EventRepo.today();
        invalidate();
    }

    /** 暦注の出し方（設定） */
    public void setNotes(boolean kichi, boolean kyo, boolean moon, boolean sekki) {
        showKichi = kichi; showKyo = kyo; showMoon = moon; showSekki = sekki; invalidate();
    }

    /** 吉日の短い呼び名（マスに入るように） */
    static String shortKichi(String k) {
        switch (k) {
            case "天赦日": return "天赦";
            case "一粒万倍日": return "万倍";
            case "己巳の日": return "己巳";
            case "巳の日": return "巳";
            case "寅の日": return "寅";
            case "甲子の日": return "甲子";
            case "不成就日": return "不成就";
            case "三隣亡": return "三隣亡";
        }
        return k;
    }

    public void setData(Map<Integer, List<EventRepo.Ev>> ev, Set<Integer> off) { events = ev; offDays = off; invalidate(); }
    public void setOffLabels(Map<Integer, String> m) { offLabels = m; invalidate(); }
    public void setPicked(Set<Integer> s) { picked = s; invalidate(); }

    /** 休みの種類を、マスの隅に入る長さ（2文字）に */
    static String offShort(String label) {
        if (label == null || label.isEmpty() || label.equals("休み")) return "休";
        if (label.equals("年末年始")) return "年末";
        if (label.equals("会社の休み")) return "会社";
        return label.length() > 2 ? label.substring(0, 2) : label;
    }

    public void setSelected(int d) { selected = d; invalidate(); }
    public int firstDay() { return firstDay; }
    public int lastDay() { return firstDay + rows() * 7 - 1; }

    int rows() {
        int last = Koyomi.dayNo(month == 12 ? year + 1 : year, month == 12 ? 1 : month + 1, 1) - 1;
        return (last - firstDay) / 7 + 1;
    }

    float headerH() { return 26 * dp * scale; }

    int dayAt(float x, float y) {
        float h = headerH();
        if (y < h) return -1;
        int col = (int) (x / (getWidth() / 7f));
        int row = (int) ((y - h) / ((getHeight() - h) / rows()));
        if (col < 0 || col > 6 || row < 0 || row >= rows()) return -1;
        return firstDay + row * 7 + col;
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return gd.onTouchEvent(e) || super.onTouchEvent(e); }

    @Override
    protected void onDraw(Canvas cv) {
        int W = getWidth(), H = getHeight();
        float cw = W / 7f, hh = headerH(), ch = (H - hh) / rows();
        // 曜日の見出し
        String[] wd = mondayFirst ? new String[]{"月", "火", "水", "木", "金", "土", "日"} : new String[]{"日", "月", "火", "水", "木", "金", "土"};
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(13 * dp * scale);
        for (int i = 0; i < 7; i++) {
            String s = wd[i];
            p.setColor(s.equals("日") ? RED : s.equals("土") ? BLUE : 0xFF616161);
            cv.drawText(s, cw * i + cw / 2, hh * 0.72f, p);
        }
        p.setColor(LINE);
        p.setStrokeWidth(1);
        cv.drawLine(0, hh, W, hh, p);
        int n = rows() * 7;
        for (int i = 0; i < n; i++) {
            int d = firstDay + i;
            float x = (i % 7) * cw, y = hh + (i / 7) * ch;
            drawDay(cv, d, x, y, cw, ch);
        }
        p.setColor(LINE);
        for (int r = 1; r < rows(); r++) cv.drawLine(0, hh + r * ch, W, hh + r * ch, p);
        for (int c = 1; c < 7; c++) cv.drawLine(c * cw, hh, c * cw, H, p);
    }

    private void drawDay(Canvas cv, int d, float x, float y, float cw, float ch) {
        int[] ymd = Koyomi.ymd(d);
        boolean inMonth = ymd[1] == month;
        int wday = Koyomi.weekday(d);
        String hol = Koyomi.holiday(d);
        boolean off = offDays.contains(d);
        // 背景
        if (hol != null) { p.setColor(HOLBG); cv.drawRect(x, y, x + cw, y + ch, p); }
        if (off) { p.setColor(OFF); cv.drawRect(x, y, x + cw, y + ch, p); }
        if (d == selected) { p.setColor(Ui.T.sel()); cv.drawRect(x, y, x + cw, y + ch, p); }
        if (picked.contains(d)) {
            p.setColor(0x5542A5F5);
            cv.drawRect(x, y, x + cw, y + ch, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f * dp);
            p.setColor(0xFF1E88E5);
            cv.drawRect(x + 1.5f * dp, y + 1.5f * dp, x + cw - 1.5f * dp, y + ch - 1.5f * dp, p);
            p.setStyle(Paint.Style.FILL);
            p.setStrokeWidth(1);
        }
        float pad = 3 * dp;
        // 日付
        int color = (wday == 0 || hol != null) ? RED : wday == 6 ? BLUE : INK;
        float numSize = 15 * dp * scale;
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(numSize);
        p.setTextAlign(Paint.Align.LEFT);
        String num = String.valueOf(ymd[2]);
        float nx = x + pad + 1 * dp, ny = y + pad + numSize * 0.92f;
        if (d == today) {
            float r = numSize * 0.78f;
            float cx = nx + p.measureText(num) / 2, cy = ny - numSize * 0.36f;
            p.setColor(Ui.T.primary);   // 今日の丸は、選んだ色
            cv.drawCircle(cx, cy, r, p);
            p.setColor(Color.WHITE);
        } else {
            p.setColor(inMonth ? color : (color & 0x00FFFFFF) | 0x66000000);
        }
        cv.drawText(num, nx, ny, p);
        float numRight = nx + p.measureText(num);
        // 六曜（右上）
        int rk = Koyomi.rokuyo(d);
        boolean showRk = rokuyoMode == 0 || (rokuyoMode == 1 && (rk == 0 || rk == 5));
        float rkLeft = x + cw - pad;
        if (showRk) {
            p.setTypeface(rk == 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            p.setTextSize(9.5f * dp * scale);
            p.setTextAlign(Paint.Align.RIGHT);
            int rc = rk == 0 ? TAIAN : rk == 5 ? 0xFF757575 : 0xFF8D6E63;
            p.setColor(inMonth ? rc : (rc & 0x00FFFFFF) | 0x55000000);
            String rs = Koyomi.ROKUYO[rk];
            rkLeft = x + cw - pad - p.measureText(rs);
            cv.drawText(rs, x + cw - pad, y + pad + 9.5f * dp * scale, p);
        }
        float cursor = ny + 3 * dp;
        // 月相（新月・上弦・満月・下弦）の日は、日付の右に月の形。
        // 2けたの日付では右の六曜にかかってしまう（テスターの指摘 12/12：17日・24日・31日）ので、そのときは六曜の下（右端）に置き、下の行をその分下げる
        if (showMoon) {
            int[] ph = Koyomi.phaseOn(d);
            if (ph != null) {
                float r = numSize * 0.36f;
                double age = ph[0] * MoonDraw.SYNODIC / 4;
                float mx = numRight + 3 * dp + r;
                if (mx + r + 1.5f * dp <= rkLeft) {
                    MoonDraw.draw(cv, mx, ny - numSize * 0.36f, r, age);
                } else {
                    float top = Math.max(cursor, y + pad + 9.5f * dp * scale + 2.5f * dp);
                    MoonDraw.draw(cv, x + cw - pad - r, top + r, r, age);
                    cursor = top + 2 * r + 1.5f * dp;
                }
            }
        }
        // 祝日名・自分の休み
        p.setTextAlign(Paint.Align.LEFT);
        p.setTypeface(Typeface.DEFAULT);
        float small = 9f * dp * scale;
        p.setTextSize(small);
        if (hol != null) {
            p.setColor(inMonth ? RED : 0x66D32F2F);
            cv.drawText(fit(hol, cw - 2 * pad), x + pad, cursor + small, p);
            cursor += small + 1.5f * dp;
        }
        if (hol == null) {
            // 年中行事（節分・母の日・七夕など）は紫、二十四節気は緑。祝日の日は祝日だけ
            java.util.List<String> evs0 = Kotoba.events(d);
            String sk = !evs0.isEmpty() ? Kotoba.shortName(evs0.get(0)) : showSekki ? Koyomi.sekki(d) : null;
            if (sk != null) {
                int col = !evs0.isEmpty() ? CalendarActivity.ACCENT : 0xFF2E7D32;
                p.setColor(inMonth ? col : (col & 0x00FFFFFF) | 0x66000000);
                cv.drawText(fit(sk, cw - 2 * pad), x + pad, cursor + small, p);
                cursor += small + 1.5f * dp;
            }
        }
        if (showKichi || showKyo) {
            StringBuilder kb = new StringBuilder();
            if (showKichi) for (String k : Koyomi.kichijitsu(d)) { if (kb.length() > 0) kb.append("・"); kb.append(shortKichi(k)); }
            int kichiLen = kb.length();
            if (showKyo) for (String k : Koyomi.kyojitsu(d)) { if (kb.length() > 0) kb.append("・"); kb.append(shortKichi(k)); }
            if (kb.length() > 0) {
                boolean tensha = showKichi && Koyomi.kichijitsu(d).contains("天赦日");
                p.setColor(kichiLen > 0 ? (tensha ? 0xFFE65100 : 0xFFB8860B) : 0xFF757575);
                if (!inMonth) p.setColor((p.getColor() & 0x00FFFFFF) | 0x66000000);
                if (tensha) p.setTypeface(Typeface.DEFAULT_BOLD);
                cv.drawText(fit(kb.toString(), cw - 2 * pad), x + pad, cursor + small, p);
                p.setTypeface(Typeface.DEFAULT);
                cursor += small + 1.5f * dp;
            }
        }
        if (showLunar) {
            int[] lu = Koyomi.lunar(d);
            p.setColor(GRAY);
            String s = lu[1] == 1 ? ((lu[2] == 1 ? "閏" : "") + lu[0] + "月") : (lu[0] + "/" + lu[1]);
            cv.drawText(s, x + pad, cursor + small, p);
            cursor += small + 1.5f * dp;
        }
        if (off) {
            p.setColor(0xFF2E7D32);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            String os = offShort(offLabels.get(d));
            cv.drawText(os, x + cw - pad - p.measureText(os), y + ch - pad, p);
            p.setTypeface(Typeface.DEFAULT);
        }
        // 予定（色の帯＋題名）
        List<EventRepo.Ev> evs = events.get(d);
        if (evs == null || evs.isEmpty()) return;
        float lineH = small + 4 * dp;
        int room = (int) ((y + ch - pad - cursor) / lineH);
        if (room <= 0) room = 1;
        int shown = Math.min(evs.size(), evs.size() > room ? room - 1 : room);
        RectF rf = new RectF();
        for (int i = 0; i < shown; i++) {
            EventRepo.Ev e = evs.get(i);
            float top = cursor + i * lineH;
            int col = e.color != 0 ? (e.color | 0xFF000000) : 0xFF42A5F5;
            if (e.allDay) {
                p.setColor(col);
                rf.set(x + 1.5f * dp, top + 0.5f * dp, x + cw - 1.5f * dp, top + lineH - 0.5f * dp);
                cv.drawRoundRect(rf, 3 * dp, 3 * dp, p);
                p.setColor(Color.WHITE);
            } else {
                p.setColor(col);
                rf.set(x + 2 * dp, top + 2 * dp, x + 4.5f * dp, top + lineH - 2 * dp);
                cv.drawRoundRect(rf, 1 * dp, 1 * dp, p);
                p.setColor(inMonth ? INK : GRAY);
            }
            float tx = x + (e.allDay ? 3.5f : 6f) * dp;
            cv.drawText(fit(e.title, x + cw - 2 * dp - tx), tx, top + lineH - 3.2f * dp, p);
        }
        if (evs.size() > shown) {
            p.setColor(0xFF616161);
            cv.drawText("+" + (evs.size() - shown), x + pad, cursor + shown * lineH + small, p);
        }
    }

    private String fit(String s, float w) {
        if (p.measureText(s) <= w) return s;
        int n = s.length();
        while (n > 0 && p.measureText(s, 0, n) > w) n--;
        return s.substring(0, n);
    }
}
