package jp.nippo.koyomi;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 仕事の休み（有給・会社の休み・年末年始・GW など）をまとめて登録する画面。
 * 日付を押して選ぶ／長押しで期間をまとめて選ぶ／期間を日付で指定する、の3通り。
 * 登録した日は、アラームの「自分の休みの日は鳴らさない」で鳴らなくなる。
 */
public class OffDaysActivity extends Activity implements MonthView.Listener {
    static final String EXTRA_DAY = "day";

    private int year, month, lastTap = -1;
    private final TreeSet<Integer> picked = new TreeSet<>();
    private MonthView mv;
    private TextView title, pickInfo, applyBtn;
    private LinearLayout kinds, list;
    private CheckBox skipHol;
    private String kind = "有給";

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        Store.loadHolidays(this);
        int d0 = getIntent().getIntExtra(EXTRA_DAY, EventRepo.today());
        int[] t = Koyomi.ymd(d0);
        year = t[0]; month = t[1];

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(Ui.bar(this, "仕事の休みの登録"));
        ScrollView sv = new ScrollView(this);
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 12);
        f.setPadding(p, p / 2, p, p * 3);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        f.addView(Ui.text(this, "① 休む日を選ぶ：日付を押す（もう一度押すと外れる）。長押しすると、前に押した日からその日までをまとめて選べます。", 14, Ui.SUB));

        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        TextView prev = Ui.button(this, "◀", Color.WHITE, Ui.PRIMARY);
        prev.setOnClickListener(v -> onSwipe(-1));
        title = Ui.bold(this, "", 18, MonthView.INK);
        title.setGravity(Gravity.CENTER);
        TextView next = Ui.button(this, "▶", Color.WHITE, Ui.PRIMARY);
        next.setOnClickListener(v -> onSwipe(1));
        nav.addView(prev);
        nav.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        nav.addView(next);
        f.addView(nav, Ui.lp(this, 8));

        mv = new MonthView(this);
        mv.setListener(this);
        mv.setNotes(false, false, false, false);
        f.addView(mv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 330)));

        // 期間で選ぶ・よくある休み
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        TextView range = small("期間を日付で選ぶ");
        range.setOnClickListener(v -> pickRange());
        TextView ny = small("年末年始");
        ny.setOnClickListener(v -> presetNewYear());
        TextView gw = small("GW");
        gw.setOnClickListener(v -> presetGw());
        TextView clear = small("選び直す");
        clear.setOnClickListener(v -> { picked.clear(); lastTap = -1; refresh(); });
        // 1段目：期間を日付で選ぶ　2段目：年末年始・GW・選択を外す（狭い画面でも字が折り返さないように）
        f.addView(range, Ui.lp(this, 8));
        quick.addView(ny, weight(1));
        quick.addView(gw, weight(1));
        quick.addView(clear, weight(1));
        f.addView(quick, Ui.lp(this, 6));
        skipHol = new CheckBox(this);
        skipHol.setText("期間で選ぶとき、土日・祝日は選ばない（有給の日数を数えやすい）");
        skipHol.setTextSize(14);
        skipHol.setChecked(true);
        f.addView(skipHol, Ui.lp(this, 4));

        pickInfo = Ui.bold(this, "", 15, MonthView.INK);
        f.addView(pickInfo, Ui.lp(this, 8));

        f.addView(Ui.text(this, "② 休みの種類を選ぶ", 14, Ui.SUB), Ui.lp(this, 12));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        kinds = new LinearLayout(this);
        kinds.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(kinds);
        f.addView(hs, Ui.lp(this, 4));

        f.addView(Ui.text(this, "③ 登録する", 14, Ui.SUB), Ui.lp(this, 12));
        applyBtn = Ui.button(this, "", Ui.PRIMARY, Color.WHITE);
        applyBtn.setOnClickListener(v -> apply(true));
        f.addView(applyBtn, Ui.lp(this, 4));
        TextView remove = Ui.button(this, "選んだ日の休みを消す", Color.WHITE, MonthView.RED);
        remove.setOnClickListener(v -> apply(false));
        f.addView(remove, Ui.lp(this, 8));

        f.addView(Ui.bold(this, "登録してある休み（これから）", 16, Ui.PRIMARY), Ui.lp(this, 22));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        f.addView(list);

        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
        paintKinds();
        refresh();
    }

    private TextView small(String s) {
        TextView t = Ui.button(this, s, Color.WHITE, Ui.PRIMARY);
        t.setTextSize(14);
        return t;
    }

    private LinearLayout.LayoutParams weight(int w) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w);
        l.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        return l;
    }

    private void paintKinds() {
        kinds.removeAllViews();
        for (String k : Store.offKinds(this)) {
            boolean on = k.equals(kind);
            TextView t = Ui.bold(this, k, 15, on ? Color.WHITE : Ui.PRIMARY);
            int ph = Ui.dp(this, 14), pv = Ui.dp(this, 9);
            t.setPadding(ph, pv, ph, pv);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(Ui.dp(this, 20));
            if (on) g.setColor(Ui.PRIMARY); else { g.setColor(Color.WHITE); g.setStroke(Ui.dp(this, 1), Ui.PRIMARY); }
            t.setBackground(g);
            t.setOnClickListener(v -> { kind = k; paintKinds(); refresh(); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            l.rightMargin = Ui.dp(this, 6);
            kinds.addView(t, l);
        }
        TextView add = Ui.bold(this, "＋種類を足す", 15, Ui.SUB);
        add.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        add.setOnClickListener(v -> {
            EditText e = new EditText(this);
            e.setHint("例：慶弔休暇、代休");
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            new AlertDialog.Builder(this).setTitle("休みの種類を足す").setView(e)
                    .setPositiveButton("足す", (d, w) -> {
                        String k = e.getText().toString().trim();
                        if (!k.isEmpty()) { Store.addOffKind(this, k); kind = k; paintKinds(); refresh(); }
                    }).setNegativeButton("やめる", null).show();
        });
        kinds.addView(add);
    }

    private void refresh() {
        title.setText(year + "年" + month + "月");
        mv.setMonth(year, month, Store.mondayFirst(this), 2, false, Store.textSize(this));
        mv.setData(Collections.emptyMap(), Store.offDays(this));
        mv.setOffLabels(Store.offLabels(this));
        mv.setPicked(new TreeSet<>(picked));
        if (picked.isEmpty()) pickInfo.setText("選んだ日：まだありません");
        else {
            int work = 0;
            for (int d : picked) if (isWorkday(d)) work++;
            pickInfo.setText("選んだ日：" + picked.size() + "日（" + Ui.shortMd(picked.first()) + (picked.size() > 1 ? "〜" + Ui.shortMd(picked.last()) : "")
                    + "）\nそのうち平日（土日・祝日でない日）：" + work + "日");
        }
        applyBtn.setText("選んだ日を「" + kind + "」にする");
        applyBtn.setEnabled(!picked.isEmpty());
        applyBtn.setAlpha(picked.isEmpty() ? 0.4f : 1f);
        showList();
    }

    static boolean isWorkday(int d) {
        int w = Koyomi.weekday(d);
        return w != 0 && w != 6 && Koyomi.holiday(d) == null;
    }

    private void apply(boolean off) {
        if (picked.isEmpty()) { Toast.makeText(this, "先に日付を選んでください", Toast.LENGTH_SHORT).show(); return; }
        int n = picked.size();
        Store.setOffDays(this, new ArrayList<>(picked), off, off ? kind : null);
        AlarmScheduler.rescheduleAll(this);
        MonthWidget.updateAll(this);
        TodayWidget.updateAll(this);
        Toast.makeText(this, off ? n + "日を「" + kind + "」にしました。この日はアラームが鳴りません（アラームの設定で変えられます）" : n + "日の休みを消しました", Toast.LENGTH_LONG).show();
        picked.clear();
        lastTap = -1;
        refresh();
    }

    /** これからの休みを、続いた日・同じ種類ごとにまとめて出す */
    private void showList() {
        list.removeAllViews();
        Map<Integer, String> m = new TreeMap<>(Store.offLabels(this));
        int today = EventRepo.today();
        List<int[]> groups = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Map.Entry<Integer, String> e : m.entrySet()) {
            int d = e.getKey();
            if (d < today) continue;
            int last = groups.size() - 1;
            if (last >= 0 && names.get(last).equals(e.getValue()) && d - groups.get(last)[1] <= 3 && allOffBetween(m, groups.get(last)[1], d, e.getValue())) {
                groups.get(last)[1] = d;
                groups.get(last)[2]++;
            } else { groups.add(new int[]{d, d, 1}); names.add(e.getValue()); }
        }
        if (groups.isEmpty()) {
            list.addView(Ui.text(this, "まだありません", 14, 0xFF9E9E9E));
        }
        for (int i = 0; i < groups.size(); i++) {
            int[] g = groups.get(i);
            String name = names.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            String when = Ui.shortMd(g[0]) + (g[1] > g[0] ? "〜" + Ui.shortMd(g[1]) : "");
            TextView tx = Ui.text(this, when + "　" + name + "（" + g[2] + "日）", 15, MonthView.INK);
            row.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView del = Ui.button(this, "消す", Color.WHITE, MonthView.RED);
            del.setTextSize(13);
            final int a = g[0], z = g[1];
            del.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage(when + "の「" + name + "」を消しますか？")
                    .setPositiveButton("消す", (dd, w) -> {
                        List<Integer> ds = new ArrayList<>();
                        for (int d = a; d <= z; d++) if (name.equals(m.get(d))) ds.add(d);
                        Store.setOffDays(this, ds, false, null);
                        AlarmScheduler.rescheduleAll(this);
                        MonthWidget.updateAll(this);
                        refresh();
                    }).setNegativeButton("やめる", null).show());
            row.addView(del);
            list.addView(row);
            list.addView(Ui.divider(this));
        }
        // 今年の有給の日数
        int y = Koyomi.ymd(today)[0], paid = 0;
        for (Map.Entry<Integer, String> e : m.entrySet()) if ("有給".equals(e.getValue()) && Koyomi.ymd(e.getKey())[0] == y) paid++;
        TextView sum = Ui.bold(this, y + "年に登録した有給：" + paid + "日", 15, Ui.PRIMARY);
        sum.setPadding(0, Ui.dp(this, 10), 0, 0);
        list.addView(sum);
    }

    /** a と b の間が、同じ種類の休みか土日・祝日だけで続いているか（土日をはさんだ有給を1つにまとめるため） */
    private static boolean allOffBetween(Map<Integer, String> m, int a, int b, String name) {
        for (int d = a + 1; d < b; d++) if (!name.equals(m.get(d)) && isWorkday(d)) return false;
        return true;
    }

    private void pickRange() {
        int[] t = Koyomi.ymd(picked.isEmpty() ? Koyomi.dayNo(year, month, 1) : picked.first());
        Toast.makeText(this, "はじめの日を選んでください", Toast.LENGTH_SHORT).show();
        new DatePickerDialog(this, (v, y1, m1, d1) -> {
            int a = Koyomi.dayNo(y1, m1 + 1, d1);
            Toast.makeText(this, "おわりの日を選んでください", Toast.LENGTH_SHORT).show();
            new DatePickerDialog(this, (v2, y2, m2, d2) -> {
                int z = Koyomi.dayNo(y2, m2 + 1, d2);
                selectRange(Math.min(a, z), Math.max(a, z), skipHol.isChecked());
            }, y1, m1, d1).show();
        }, t[0], t[1] - 1, t[2]).show();
    }

    private void selectRange(int a, int z, boolean workOnly) {
        for (int d = a; d <= z; d++) if (!workOnly || isWorkday(d)) picked.add(d);
        int[] t = Koyomi.ymd(a);
        year = t[0]; month = t[1];
        refresh();
    }

    /** 年末年始：次の12/29〜1/3 を選ぶ（会社で違うときは、選んだあとで日付を押して足し引きする） */
    private void presetNewYear() {
        int today = EventRepo.today();
        int y = Koyomi.ymd(today)[0];
        int ay = today <= Koyomi.dayNo(y, 1, 3) ? y - 1 : y;   // 1/3 までなら今の年末年始、過ぎていれば今年の暮れ
        selectRange(Koyomi.dayNo(ay, 12, 29), Koyomi.dayNo(ay + 1, 1, 3), false);
        if (kindsHas("年末年始")) { kind = "年末年始"; paintKinds(); refresh(); }
        Toast.makeText(this, "12/29〜1/3 を選びました。会社の日程に合わせて、日付を押して足し引きしてください", Toast.LENGTH_LONG).show();
    }

    /** GW：次の4/29〜5/5 を選ぶ */
    private void presetGw() {
        int today = EventRepo.today();
        int y = Koyomi.ymd(today)[0];
        if (today > Koyomi.dayNo(y, 5, 5)) y++;
        selectRange(Koyomi.dayNo(y, 4, 29), Koyomi.dayNo(y, 5, 5), false);
        if (kindsHas("GW")) { kind = "GW"; paintKinds(); refresh(); }
        Toast.makeText(this, y + "年4/29〜5/5 を選びました。会社の日程に合わせて、日付を押して足し引きしてください", Toast.LENGTH_LONG).show();
    }

    private boolean kindsHas(String k) { return Store.offKinds(this).contains(k); }

    // ───────── MonthView から ─────────
    @Override
    public void onDayTap(int d) {
        if (!picked.remove(d)) picked.add(d);
        lastTap = d;
        int[] t = Koyomi.ymd(d);
        if (t[1] != month) { year = t[0]; month = t[1]; }
        refresh();
    }

    @Override
    public void onDayLongPress(int d) {
        if (lastTap < 0) { onDayTap(d); return; }
        int a = Math.min(lastTap, d), z = Math.max(lastTap, d);
        for (int x = a; x <= z; x++) picked.add(x);
        lastTap = d;
        refresh();
        Toast.makeText(this, Ui.shortMd(a) + "〜" + Ui.shortMd(z) + " を選びました", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onSwipe(int dir) {
        month += dir;
        if (month > 12) { month = 1; year++; }
        if (month < 1) { month = 12; year--; }
        refresh();
    }
}
