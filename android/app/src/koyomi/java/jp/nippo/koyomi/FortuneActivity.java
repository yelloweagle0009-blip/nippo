package jp.nippo.koyomi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** 自分の占い（四柱推命）：命式・五行・日主の強弱と、これから2週間の日ごとの運勢 */
public class FortuneActivity extends Activity {
    static final String EXTRA_DAY = "day";
    static final int[] ELEM_COLOR = {0xFF2E7D32, 0xFFD32F2F, 0xFF8D6E63, 0xFF757575, 0xFF1565C0};
    static final int[] MARK_COLOR = {0xFF757575, 0xFF00796B, 0xFFE65100};
    /** 5段階の色（凶・注意・平・吉・大吉） */
    static final int[] LEVEL_COLOR = {0xFFC62828, 0xFFEF6C00, 0xFF757575, 0xFF00796B, 0xFF1B5E20};

    private LinearLayout f;
    private int from;

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        from = getIntent().getIntExtra(EXTRA_DAY, EventRepo.today());
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.bar(this, "自分の占い（四柱推命）");
        root.addView(bar);
        ScrollView sv = new ScrollView(this);
        f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 14);
        f.setPadding(p, p / 2, p, p * 3);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
        show();
        if (Store.birth(this) == null) askBirth(this, this::show);
    }

    private void show() {
        f.removeAllViews();
        Shichu.Chart c = Store.chart(this);
        if (c == null) {
            f.addView(Ui.text(this, "生年月日と生まれた時刻を入れると、あなたの命式と毎日の運勢が出ます。", 16, Ui.SUB), Ui.lp(this, 12));
            TextView set = Ui.button(this, "生年月日と生まれた時刻を入れる", Ui.PRIMARY, Color.WHITE);
            set.setOnClickListener(v -> askBirth(this, this::show));
            f.addView(set, Ui.lp(this, 12));
            return;
        }
        int[] bd = Store.birth(this);
        f.addView(Ui.text(this, String.format(Locale.JAPAN, "%d年%d月%d日 %s 生まれ", bd[0], bd[1], bd[2],
                bd[3] < 0 ? "（時刻なし）" : String.format(Locale.JAPAN, "%d:%02d", bd[3], bd[4])), 14, Ui.SUB), Ui.lp(this, 6));

        // 命式（年・月・日・時）
        head("あなたの命式");
        LinearLayout table = new LinearLayout(this);
        table.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"年", "月", "日（自分）", "時"};
        int[] ps = {c.year, c.month, c.day, c.hour};
        for (int i = 0; i < 4; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            GradientDrawable g = new GradientDrawable();
            g.setColor(i == 2 ? 0xFFFFF3E0 : Color.WHITE);
            g.setCornerRadius(Ui.dp(this, 10));
            g.setStroke(Ui.dp(this, 1), i == 2 ? 0xFFFFB74D : 0xFFE0E0E0);
            col.setBackground(g);
            col.addView(Ui.text(this, names[i], 12, Ui.SUB));
            if (ps[i] < 0) {
                col.addView(Ui.bold(this, "－", 24, 0xFFBDBDBD));
            } else {
                int s = ps[i] % 10, br = ps[i] % 12;
                col.addView(Ui.bold(this, Koyomi.KAN[s], 26, ELEM_COLOR[Shichu.stemElem(s)]));
                col.addView(Ui.bold(this, Koyomi.SHI[br], 26, ELEM_COLOR[Shichu.BRANCH_ELEM[br]]));
                col.addView(Ui.text(this, i == 2 ? "日主" : Shichu.TSUHEN[Shichu.tsuhen(c.me(), s)], 13, MonthView.INK));
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            l.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            table.addView(col, l);
        }
        f.addView(table);
        int me = c.me();
        f.addView(Ui.text(this, "日主（あなた自身）は「" + Koyomi.KAN[me] + "」＝" + (Shichu.stemYang(me) ? "陽" : "陰") + "の" + Shichu.GOGYO[Shichu.stemElem(me)]
                + "。日の干支の上の字で、四柱推命ではこれを自分とみます。", 14, MonthView.INK), Ui.lp(this, 8));

        // 五行のバランス
        head("五行のバランス（合計 " + fmt(c.total) + " 点）");
        for (int e = 0; e < 5; e++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = Ui.bold(this, Shichu.GOGYO[e], 15, ELEM_COLOR[e]);
            row.addView(n, new LinearLayout.LayoutParams(Ui.dp(this, 28), LinearLayout.LayoutParams.WRAP_CONTENT));
            android.view.View bar = new android.view.View(this);
            GradientDrawable g = new GradientDrawable();
            g.setColor(ELEM_COLOR[e]);
            g.setCornerRadius(Ui.dp(this, 4));
            bar.setBackground(g);
            row.addView(bar, new LinearLayout.LayoutParams((int) (Ui.dp(this, 150) * c.gogyo[e] / 3.0), Ui.dp(this, 14)));
            row.addView(Ui.text(this, "  " + fmt(c.gogyo[e]) + (c.good[e] ? "　吉" : ""), 14, c.good[e] ? 0xFFE65100 : Ui.SUB));
            row.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            f.addView(row);
        }
        StringBuilder good = new StringBuilder();
        for (int e = 0; e < 5; e++) if (c.good[e]) good.append(good.length() > 0 ? "・" : "").append(Shichu.GOGYO[e]);
        int ms = Shichu.stemElem(me);
        f.addView(Ui.text(this, "日主の強さ：" + (c.weak ? "弱い" : "強い") + "（日主を支える" + Shichu.GOGYO[(ms + 4) % 5] + "・" + Shichu.GOGYO[ms]
                + "が " + fmt(c.support) + "／" + fmt(c.total) + " 点）\nあなたに吉となる五行：" + good
                + (c.weak ? "（弱い日主を助ける五行）" : "（強い日主の力を使う五行）"), 14, MonthView.INK), Ui.lp(this, 6));

        // これから2週間
        head("日ごとの運勢（" + Ui.shortMd(from) + "から2週間）");
        f.addView(Ui.text(this, "5段階：大吉・吉・平・注意・凶。点＝その日の天干と地支の五行（あなたに吉 +1／負担 −1）、生まれの日・月の支とぶつかる「冲」は −1、生まれの日の支と「刑」は −1。押すと理由が出ます。", 12, Ui.SUB));
        TextView go = Ui.button(this, "自分に合う占いかを、毎日の体感で確かめる ›", Color.WHITE, Ui.PRIMARY);
        go.setTextSize(14);
        go.setOnClickListener(v -> MatchActivity.open(this));
        f.addView(go, Ui.lp(this, 6));
        for (int d = from; d < from + 14; d++) {
            Shichu.Judge jg = Shichu.judge(c, d);
            android.util.Log.i("koyomi", "占い判定|" + d + "|" + Koyomi.kanshi(d) + "|" + jg.raw + "|" + jg.score + "|" + c.day + "|" + c.month + "|" + goodMask(c));
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Ui.text(this, Ui.shortMd(d), 15, Ui.dayColor(d)), new LinearLayout.LayoutParams(Ui.dp(this, 84), LinearLayout.LayoutParams.WRAP_CONTENT));
            row.addView(Ui.text(this, Koyomi.kanshiName(d), 14, Ui.SUB), new LinearLayout.LayoutParams(Ui.dp(this, 42), LinearLayout.LayoutParams.WRAP_CONTENT));
            row.addView(Ui.bold(this, jg.level(), 15, LEVEL_COLOR[jg.score + 2]), new LinearLayout.LayoutParams(Ui.dp(this, 44), LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView t = Ui.text(this, Shichu.LEVEL_TIP[jg.score + 2], 14, MonthView.INK);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            box.addView(row);
            TextView why = Ui.text(this, "理由：" + android.text.TextUtils.join("／", jg.reasons) + "\n星：" + Shichu.TSUHEN[jg.tsuhen] + "（" + Shichu.TSUHEN_MEAN[jg.tsuhen] + "）", 13, Ui.SUB);
            why.setVisibility(android.view.View.GONE);
            box.addView(why);
            box.setOnClickListener(v -> why.setVisibility(why.getVisibility() == android.view.View.GONE ? android.view.View.VISIBLE : android.view.View.GONE));
            if (d == EventRepo.today()) box.setBackgroundColor(0x22FF7043);
            f.addView(box);
            f.addView(Ui.divider(this));
        }

        // 十の星の意味
        head("通変星（その日の星）の意味");
        String[] how = {"日主と同じ五行・同じ陰陽", "日主と同じ五行・違う陰陽", "日主が生じる五行・同じ陰陽", "日主が生じる五行・違う陰陽",
                "日主が剋す五行・同じ陰陽", "日主が剋す五行・違う陰陽", "日主を剋す五行・同じ陰陽", "日主を剋す五行・違う陰陽",
                "日主を生じる五行・同じ陰陽", "日主を生じる五行・違う陰陽"};
        for (int i = 0; i < 10; i++) {
            TextView t = Ui.text(this, Shichu.TSUHEN[i] + "：" + Shichu.TSUHEN_MEAN[i] + "（" + how[i] + "）", 14, MonthView.INK);
            t.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            f.addView(t);
        }

        head("決め方と注意");
        f.addView(Ui.text(this, "・年は立春、月は二十四節気の節で区切り、1日の始まりは前日の23時とする説で出しています（太陽の位置は国立天文台と同じ計算方法）。\n"
                + "・月の天干は年の天干から（五虎遁）、時の天干は日の天干から（五鼠遁）。\n"
                + "・五行の量：天干は1点、地支は蔵干に 0.6・0.3・0.1（2つなら 0.7・0.3）で分けて数えます。\n"
                + "・日主の強弱と吉の五行は、古典的な扶抑法（弱ければ日主を生じる・同じ五行が吉）で決めています。\n"
                + "・この命式は MiniWebtool の四柱推命計算と同じ結果になることを確かめています。\n"
                + "・占いは流派で解釈が違い、科学的に確かめられたものではありません。楽しむための目安としてお使いください。", 13, Ui.SUB));

        TextView change = Ui.button(this, "生年月日・時刻を変える", Color.WHITE, Ui.PRIMARY);
        change.setOnClickListener(v -> askBirth(this, this::show));
        f.addView(change, Ui.lp(this, 16));
        // 生まれを消す（プライバシー：スマホの中からも消せるように）
        TextView del = Ui.button(this, "生まれを消す", Color.WHITE, 0xFFC62828);
        del.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("生まれを消しますか？")
                .setMessage("入れた生年月日と生まれた時刻を、このスマホから消します。占いは、もう一度入れるまで出なくなります。")
                .setPositiveButton("消す", (d, w) -> {
                    Store.clearBirth(this);
                    MonthWidget.updateAll(this);
                    TodayWidget.updateAll(this);
                    show();
                })
                .setNegativeButton("やめる", null).show());
        f.addView(del, Ui.lp(this, 8));
    }

    private void head(String s) {
        TextView t = Ui.bold(this, s, 16, Ui.PRIMARY);
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 6));
        f.addView(t);
    }

    static String fmt(double v) { return String.format(Locale.JAPAN, "%.1f", v); }

    /** 生年月日と生まれた時刻を入れる（数字を打つだけ。時刻は分からなければ空のまま） */
    static void askBirth(Context ctx, Runnable done) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(ctx, 20);
        box.setPadding(p, Ui.dp(ctx, 8), p, 0);
        int[] b = Store.birth(ctx);
        LinearLayout r1 = new LinearLayout(ctx);
        EditText y = num(ctx, "年（例 1990）", b != null ? b[0] : -1, 4);
        EditText m = num(ctx, "月", b != null ? b[1] : -1, 2);
        EditText d = num(ctx, "日", b != null ? b[2] : -1, 2);
        r1.addView(y, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2));
        r1.addView(m, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        r1.addView(d, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        box.addView(Ui.text(ctx, "生年月日", 13, Ui.SUB));
        box.addView(r1);
        LinearLayout r2 = new LinearLayout(ctx);
        EditText h = num(ctx, "時（0〜23）", b != null ? b[3] : -1, 2);
        EditText mi = num(ctx, "分", b != null && b[3] >= 0 ? b[4] : -1, 2);
        r2.addView(h, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        r2.addView(mi, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        box.addView(Ui.text(ctx, "生まれた時刻（分からなければ空のまま）", 13, Ui.SUB), Ui.lp(ctx, 10));
        box.addView(r2);
        box.addView(Ui.text(ctx, "スマホの中だけに保存します（外には送りません）", 12, Ui.SUB), Ui.lp(ctx, 8));
        new AlertDialog.Builder(ctx).setTitle("自分の生まれ").setView(box)
                .setPositiveButton("決める", (dlg, w) -> {
                    try {
                        int yy = Integer.parseInt(y.getText().toString().trim());
                        int mm = Integer.parseInt(m.getText().toString().trim());
                        int dd = Integer.parseInt(d.getText().toString().trim());
                        String hs = h.getText().toString().trim(), ms = mi.getText().toString().trim();
                        int hh = hs.isEmpty() ? -1 : Integer.parseInt(hs);
                        int mn = ms.isEmpty() ? 0 : Integer.parseInt(ms);
                        int last = Koyomi.ymd(Koyomi.dayNo(mm == 12 ? yy + 1 : yy, mm == 12 ? 1 : mm + 1, 1) - 1)[2];
                        if (yy < 1901 || yy > 2100 || mm < 1 || mm > 12 || dd < 1 || dd > last || hh > 23 || mn < 0 || mn > 59)
                            throw new NumberFormatException();
                        Store.setBirth(ctx, yy, mm, dd, hh, mn);
                        TodayWidget.updateAll(ctx);
                        done.run();
                    } catch (NumberFormatException e) {
                        Toast.makeText(ctx, "日付か時刻の数字が正しくありません", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("やめる", null).show();
    }

    private static EditText num(Context ctx, String hint, int v, int len) {
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(len)});
        if (v >= 0) e.setText(String.valueOf(v));
        e.setTextSize(18);
        return e;
    }

    /** 吉の五行を 5けたの 0/1 で（試験のログ用。木火土金水の順） */
    static String goodMask(Shichu.Chart c) { StringBuilder b = new StringBuilder(); for (boolean g : c.good) b.append(g ? 1 : 0); return b.toString(); }
}
