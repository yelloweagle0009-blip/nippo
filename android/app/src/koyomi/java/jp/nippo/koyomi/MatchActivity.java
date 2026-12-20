package jp.nippo.koyomi;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;
import java.util.TreeMap;

/**
 * 合う占いを調べる：その日の体感（○△×）の記録と、占いごとの判定がどれだけ一致したかを並べる。
 * 30日分たまるまでは「どれが合う」とは言わない。偶然でも一致する割合と比べて出す。
 */
public class MatchActivity extends Activity {
    private LinearLayout f;

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(Ui.bar(this, "合う占いを調べる"));
        ScrollView sv = new ScrollView(this);
        f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 14);
        f.setPadding(p, p / 2, p, p * 3);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
    }

    @Override protected void onResume() { super.onResume(); show(); }

    private void show() {
        f.removeAllViews();
        int today = EventRepo.today();
        TreeMap<Integer, Integer> feels = Store.feels(this);
        Shichu.Chart c = Store.chart(this);

        f.addView(Ui.text(this, "占いは、当たると科学的に確かめられたものではありません。そこで、あなたの毎日の体感（○ よかった・△ ふつう・× しんどかった）を記録して、"
                + "どの占いの判定があなたの体感と合うかを、あなた自身の記録で確かめます。", 15, MonthView.INK), Ui.lp(this, 6));

        // 今日の体感
        head("今日（" + Ui.md(today) + "）の体感");
        f.addView(feelButtons(this, today, this::show));

        // 成績
        int n = feels.size();
        head("占いごとの一致（記録 " + n + "日）");
        if (n < Match.MIN_DAYS)
            f.addView(Ui.bold(this, "まだ判断できません（あと " + (Match.MIN_DAYS - n) + "日分の記録で、どれが合うかを出します）", 15, 0xFFE65100));
        int best = -1; double bestEdge = 0;
        for (int m = 0; m < Match.NAME.length; m++) {
            Match.Stat s = Match.stat(m, feels, c);
            LinearLayout card = card();
            card.addView(Ui.bold(this, Match.NAME[m], 16, MonthView.INK));
            if (m == 0 && c == null) {
                card.addView(Ui.text(this, "生年月日を入れると比べられます（自分の占いの画面で入れる）", 14, Ui.SUB));
            } else if (s.n == 0) {
                card.addView(Ui.text(this, "まだ記録がありません", 14, Ui.SUB));
            } else {
                card.addView(Ui.text(this, String.format(java.util.Locale.JAPAN, "一致 %d／%d日（%.0f%%）　偶然でも一致する目安 %.0f%%　差 %+.0f ポイント",
                        s.hit, s.n, s.rate * 100, s.chance * 100, s.edge() * 100), 14, s.edge() > 0 ? 0xFF00796B : Ui.SUB));
                if (m < 3 && s.n >= Match.MIN_DAYS && s.edge() > bestEdge) { bestEdge = s.edge(); best = m; }
            }
            Log.i("koyomi", "合う占い|" + m + "|" + s.n + "|" + s.hit + "|" + String.format(java.util.Locale.US, "%.4f|%.4f", s.rate, s.chance));
            f.addView(card, Ui.lp(this, 8));
        }
        if (n >= Match.MIN_DAYS) {
            // 目安：偶然より10ポイント以上よく一致していれば「合う」と言う（このアプリで決めた数字）
            String v = best >= 0 && bestEdge >= 0.10 ? "今のところ、あなたの体感に一番合うのは「" + Match.NAME[best] + "」です（偶然より " + Math.round(bestEdge * 100) + " ポイント上）。"
                    : "今のところ、どの占いも偶然と同じくらいしか一致していません（偶然より10ポイント以上よく一致したものが無い）。";
            f.addView(Ui.bold(this, v, 15, MonthView.INK), Ui.lp(this, 10));
        }

        // 最近の記録
        head("最近の記録");
        int shown = 0;
        for (Map.Entry<Integer, Integer> e : feels.descendingMap().entrySet()) {
            if (shown++ >= 14) break;
            int d = e.getKey();
            StringBuilder sb = new StringBuilder(Ui.shortMd(d) + "　体感 " + Match.feelMark(e.getValue()) + "　｜");
            for (int m = 0; m < 3; m++) sb.append(" ").append(new String[]{"四柱", "暦", "六曜"}[m]).append(Match.mark(Match.verdict(m, d, c)));
            f.addView(Ui.text(this, sb.toString(), 14, MonthView.INK), Ui.lp(this, 4));
        }
        if (feels.isEmpty()) f.addView(Ui.text(this, "カレンダーの日付を押して、下の「この日の体感」から記録できます。", 14, Ui.SUB));

        head("比べ方");
        f.addView(Ui.text(this, "・占いの判定は「良」（大吉・吉／吉日／大安）「並」「悪」（凶・注意／不成就日など／仏滅・赤口）の3つにまとめ、体感の ○△× と同じかどうかを数えます。\n"
                + "・「偶然でも一致する目安」は、体感と判定それぞれの出やすさから計算した、でたらめに選んでも一致する割合です。これより上でなければ、合っているとは言えません。\n"
                + "・四柱推命の判定は、あなたの命式と、その日の干支の五行・冲・刑から出しています（自分の占いの画面に理由が出ます）。\n"
                + "・記録はこのスマホの中だけに保存します。", 13, Ui.SUB));
    }

    private void head(String s) {
        TextView t = Ui.bold(this, s, 16, Ui.PRIMARY);
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 4));
        f.addView(t);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 12);
        c.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(Ui.dp(this, 10));
        g.setStroke(Ui.dp(this, 1), 0xFFE0E0E0);
        c.setBackground(g);
        return c;
    }

    /** 体感の3つの釦（もう一度押すと記録を消す） */
    static LinearLayout feelButtons(Activity a, int day, Runnable after) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Integer cur = Store.feel(a, day);
        String[] lab = {"○ よかった", "△ ふつう", "× しんどい"};
        int[] val = {1, 0, -1};
        int[] col = {0xFF00796B, 0xFF757575, 0xFFC62828};
        for (int i = 0; i < 3; i++) {
            final int v = val[i];
            boolean on = cur != null && cur == v;
            TextView t = Ui.button(a, lab[i], on ? col[i] : Color.WHITE, on ? Color.WHITE : col[i]);
            t.setTextSize(14);
            t.setContentDescription("体感 " + lab[i]);
            t.setOnClickListener(x -> {
                Store.setFeel(a, day, on ? null : v);
                Log.i("koyomi", "体感を記録|" + day + "|" + (on ? "消す" : String.valueOf(v)));
                after.run();
            });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            l.setMargins(Ui.dp(a, 2), 0, Ui.dp(a, 2), 0);
            row.addView(t, l);
        }
        return row;
    }

    static void open(Activity a) { a.startActivity(new Intent(a, MatchActivity.class)); }
}
