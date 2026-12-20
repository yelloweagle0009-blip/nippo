package jp.nippo.koyomi;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import jp.nippo.unkou.R;
import java.util.Locale;

/** 画面の部品を作る小さな道具（XML を使わずに組み立てる） */
final class Ui {
    private Ui() {}

    /** 帯とボタンの色。設定の「色」で変わる（load で入れ直す） */
    static int PRIMARY = 0xFF6A4C93, PRIMARY_DARK = 0xFF4A3470;
    static final int BG = 0xFFFAFAFA, CARD = 0xFFFFFFFF, SUB = 0xFF616161;
    /** 今の色の組 */
    static Theme T = Theme.ALL[0];
    /** 画面の色の組（AlertDialog のボタンなどの色）。Theme.ALL と同じ並び */
    static final int[] STYLES = {R.style.KoyomiTheme_T0, R.style.KoyomiTheme_T1, R.style.KoyomiTheme_T2, R.style.KoyomiTheme_T3, R.style.KoyomiTheme_T4,
            R.style.KoyomiTheme_T5, R.style.KoyomiTheme_T6, R.style.KoyomiTheme_T7, R.style.KoyomiTheme_T8};
    static final int[] WIDGET_BG = {R.drawable.widget_bg_0, R.drawable.widget_bg_1, R.drawable.widget_bg_2, R.drawable.widget_bg_3, R.drawable.widget_bg_4,
            R.drawable.widget_bg_5, R.drawable.widget_bg_6, R.drawable.widget_bg_7, R.drawable.widget_bg_8};
    static final int[] WIDGET_BTN = {R.drawable.widget_btn_0, R.drawable.widget_btn_1, R.drawable.widget_btn_2, R.drawable.widget_btn_3, R.drawable.widget_btn_4,
            R.drawable.widget_btn_5, R.drawable.widget_btn_6, R.drawable.widget_btn_7, R.drawable.widget_btn_8};

    /** 設定の色を読んで、色の値を入れ直す。返り値は Theme.ALL の番号 */
    static int load(Context c) {
        T = Theme.of(Store.theme(c), EventRepo.today());
        int i = 0;
        for (int k = 0; k < Theme.ALL.length; k++) if (Theme.ALL[k] == T) i = k;
        PRIMARY = T.primary; PRIMARY_DARK = T.dark;
        CalendarActivity.ACCENT = T.accent;
        return i;
    }

    /** 画面を作る前に呼ぶ（super.onCreate の前）。色を読み、画面の色の組を当てる */
    static int theme(android.app.Activity a) {
        int i = load(a);
        a.setTheme(STYLES[i]);
        return i;
    }
    static final int BAR_H = 56;
    static final String[] WD = {"日", "月", "火", "水", "木", "金", "土"};

    /**
     * Android 15 以降を対象にすると、画面がステータスバー・ナビゲーションバーの下まで広がる（Android 16 では必ず）。
     * 中身がバーの下に隠れないよう、バーの分だけ余白を取り、余白の部分はバーの色にする。キーボードが出たときも隠れないようにする。
     */
    static void edge(android.app.Activity a, int barColor) {
        // Android 11〜14 の端末でも同じ見え方にする（Play Console の「エッジ ツー エッジ」の推奨への対応、2026-12-12）。10 以下は今までどおり
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        if (android.os.Build.VERSION.SDK_INT < 35) {   // Android 15 以降は最初から広がっている。14 以下は自分で広げて、帯を透明にする
            a.getWindow().setDecorFitsSystemWindows(false);
            a.getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
            a.getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        }
        a.getWindow().getDecorView().setBackgroundColor(barColor);
        View content = a.findViewById(android.R.id.content);
        content.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = in.getInsets(android.view.WindowInsets.Type.ime());
            v.setPadding(b.left, b.top, b.right, Math.max(b.bottom, ime.bottom));
            return android.view.WindowInsets.CONSUMED;
        });
        content.requestApplyInsets();
    }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    static TextView bold(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** 押せる文字（角の丸い枠つき） */
    static TextView button(Context c, String s, int bg, int fg) {
        TextView t = bold(c, s, 16, fg);
        t.setGravity(Gravity.CENTER);
        int ph = dp(c, 14), pv = dp(c, 10);
        t.setPadding(ph, pv, ph, pv);
        t.setMinHeight(dp(c, 48));
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(c, 10));
        if (bg == Color.TRANSPARENT || bg == Color.WHITE) g.setStroke(dp(c, 1), 0xFFBDBDBD);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000), g, null));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** 上の帯（題名と、右に並べる押せる文字） */
    static LinearLayout bar(Context c, String title) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackgroundColor(PRIMARY);
        // 上の帯はどの画面も 56dp にそろえる（押せる文字 48dp＋上下 4dp。カレンダーの画面も同じ。テスターの指摘 12/12）
        b.setPadding(dp(c, 8), dp(c, 4), dp(c, 4), dp(c, 4));
        b.setMinimumHeight(dp(c, BAR_H));
        b.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, BAR_H)));   // 高さを 56dp に決める（文字の大きさの設定でも画面ごとに変わらない）
        TextView t = bold(c, title, 20, Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);   // 帯の高さを決めたので、文字の大きさの設定で題名がはみ出さないよう dp で
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(c, 8), 0, 0, 0);
        b.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return b;
    }

    static TextView barButton(Context c, String s) {
        TextView t = bold(c, s, 17, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        t.setMinWidth(dp(c, 48));
        t.setMinHeight(dp(c, 48));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), null, new GradientDrawable() {{ setColor(Color.WHITE); }}));
        t.setClickable(true);
        return t;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(0xFFE0E0E0);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1))));
        return v;
    }

    static LinearLayout.LayoutParams lp(Context c, int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        l.topMargin = dp(c, topDp);
        return l;
    }

    // ───────── 日付の文字 ─────────
    /** 12月5日（土） */
    static String md(int dayNo) {
        int[] d = Koyomi.ymd(dayNo);
        return d[1] + "月" + d[2] + "日（" + WD[Koyomi.weekday(dayNo)] + "）";
    }

    /** 2026年12月5日（土） */
    static String ymdText(int dayNo) { return Koyomi.ymd(dayNo)[0] + "年" + md(dayNo); }

    /** 旧暦の文字：旧暦10月17日／閏6月1日 */
    static String lunarText(int dayNo) {
        int[] l = Koyomi.lunar(dayNo);
        return "旧暦" + (l[2] == 1 ? "閏" : "") + l[0] + "月" + l[1] + "日";
    }

    static String hm(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(Locale.JAPAN, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    static String hm(int h, int m) { return String.format(Locale.JAPAN, "%d:%02d", h, m); }

    /** 予定の時間の文字（終日／9:00〜10:30／12/5 9:00〜12/6 18:00） */
    static String evTime(EventRepo.Ev e) {
        if (e.allDay) {
            if (e.endDay > e.startDay) return "終日 " + shortMd(e.startDay) + "〜" + shortMd(e.endDay);
            return "終日";
        }
        int a = EventRepo.localDay(e.begin), b = EventRepo.localDay(e.end - 1);
        if (a == b) return hm(e.begin) + "〜" + hm(e.end);
        return shortMd(a) + " " + hm(e.begin) + "〜" + shortMd(b) + " " + hm(e.end);
    }

    static String shortMd(int dayNo) {
        int[] d = Koyomi.ymd(dayNo);
        return d[1] + "/" + d[2] + "(" + WD[Koyomi.weekday(dayNo)] + ")";
    }

    /** 日付の文字の色（日曜・祝日は赤、土曜は青） */
    static int dayColor(int dayNo) {
        int w = Koyomi.weekday(dayNo);
        if (w == 0 || Koyomi.holiday(dayNo) != null) return MonthView.RED;
        if (w == 6) return MonthView.BLUE;
        return MonthView.INK;
    }
}
