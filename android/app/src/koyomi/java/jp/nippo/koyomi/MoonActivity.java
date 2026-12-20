package jp.nippo.koyomi;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/** 月の満ち欠け：1か月分の月の形・月齢と、新月・上弦・満月・下弦の日時（国立天文台と同じ計算方法） */
public class MoonActivity extends Activity {
    static final String EXTRA_DAY = "day";
    private int year, month, mark;
    private TextView title;
    private LinearLayout list;
    private ScrollView sv;

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        mark = getIntent().getIntExtra(EXTRA_DAY, EventRepo.today());
        int[] t = Koyomi.ymd(mark);
        year = t[0]; month = t[1];
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF102027);
        root.addView(Ui.bar(this, "月の満ち欠け"));
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        TextView prev = Ui.barButton(this, "◀");
        prev.setOnClickListener(v -> move(-1));
        title = Ui.bold(this, "", 19, Color.WHITE);
        title.setGravity(Gravity.CENTER);
        TextView next = Ui.barButton(this, "▶");
        next.setOnClickListener(v -> move(1));
        nav.addView(prev);
        nav.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        nav.addView(next);
        root.addView(nav);
        sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 24));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
        show();
    }

    private void move(int dir) {
        month += dir;
        if (month > 12) { month = 1; year++; }
        if (month < 1) { month = 12; year--; }
        show();
    }

    private void show() {
        title.setText(year + "年" + month + "月");
        list.removeAllViews();
        int d1 = Koyomi.dayNo(year, month, 1);
        int last = Koyomi.dayNo(month == 12 ? year + 1 : year, month == 12 ? 1 : month + 1, 1) - 1;
        // この月の新月・上弦・満月・下弦
        StringBuilder sum = new StringBuilder();
        for (int d = d1; d <= last; d++) {
            int[] p = Koyomi.phaseOn(d);
            if (p != null) sum.append(String.format(Locale.JAPAN, "%s　%s %d:%02d\n", Koyomi.PHASE_NAME[p[0]], Ui.shortMd(d), p[1], p[2]));
        }
        TextView s = Ui.bold(this, sum.toString().trim(), 16, 0xFFFFE082);
        s.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), 0, Ui.dp(this, 8));
        list.addView(s);
        TextView note = Ui.text(this, "月齢は、その日の正午（日本時間）に、直前の新月から何日たったか。約29.5日で一回りします。", 13, 0xFFB0BEC5);
        note.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 10));
        list.addView(note);
        int today = EventRepo.today();
        TextView markRow = null;
        for (int d = d1; d <= last; d++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
            if (d == today) row.setBackgroundColor(0x33FF7043);
            MoonView mvw = new MoonView(this);
            mvw.setAge(Koyomi.moonAge(d));
            row.addView(mvw, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
            int c = Ui.dayColor(d);
            if (c == MonthView.INK) c = Color.WHITE;
            else if (c == MonthView.BLUE) c = 0xFF90CAF9;
            else c = 0xFFEF9A9A;
            TextView dt = Ui.bold(this, Ui.shortMd(d), 16, c);
            dt.setPadding(Ui.dp(this, 12), 0, 0, 0);
            row.addView(dt, new LinearLayout.LayoutParams(Ui.dp(this, 104), LinearLayout.LayoutParams.WRAP_CONTENT));
            int[] p = Koyomi.phaseOn(d);
            String txt = String.format(Locale.JAPAN, "月齢 %.1f", Koyomi.moonAge(d));
            if (p != null) txt += String.format(Locale.JAPAN, "　%s %d:%02d", Koyomi.PHASE_NAME[p[0]], p[1], p[2]);
            TextView info = p != null ? Ui.bold(this, txt, 16, 0xFFFFE082) : Ui.text(this, txt, 15, 0xFFCFD8DC);
            row.addView(info);
            list.addView(row);
            if (d == mark) markRow = info;
        }
        final TextView target = markRow;
        if (target != null) sv.post(() -> sv.scrollTo(0, Math.max(0, ((android.view.View) target.getParent()).getTop() - Ui.dp(this, 120))));
        else sv.post(() -> sv.scrollTo(0, 0));
    }
}
