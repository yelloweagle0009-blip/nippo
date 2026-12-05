package jp.nippo.koyomi;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.widget.RemoteViews;

import jp.nippo.unkou.R;

import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 月のウィジェット。◀▶で月を動かせる（しばらく触らなければ今月に戻る）。日付を押すとその日を開く */
public class MonthWidget extends AppWidgetProvider {
    static final String ACTION_PREV = "jp.nippo.koyomi.W_PREV", ACTION_NEXT = "jp.nippo.koyomi.W_NEXT",
            ACTION_TICK = "jp.nippo.koyomi.W_TICK";
    static final String EXTRA_WID = "wid";
    static final long BACK_TO_NOW_MS = 10 * 60_000L;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
        scheduleMidnight(c);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { draw(c, m, id); }

    @Override
    public void onDeleted(Context c, int[] ids) {
        for (int id : ids) Store.sp(c).edit().remove("wm_" + id).remove("wt_" + id).apply();
    }

    @Override
    public void onReceive(Context c, Intent in) {
        String a = in.getAction();
        if (ACTION_PREV.equals(a) || ACTION_NEXT.equals(a)) {
            int id = in.getIntExtra(EXTRA_WID, -1);
            int cur = shownMonth(c, id);
            cur += ACTION_NEXT.equals(a) ? 1 : -1;
            Store.sp(c).edit().putInt("wm_" + id, cur).putLong("wt_" + id, System.currentTimeMillis()).apply();
            draw(c, AppWidgetManager.getInstance(c), id);
            return;
        }
        if (ACTION_TICK.equals(a)) {
            updateAll(c);
            TodayWidget.updateAll(c);
            AlarmScheduler.rescheduleAll(c);
            return;
        }
        super.onReceive(c, in);
    }

    /** 月の通し番号（年×12＋月−1） */
    static int monthIndex(int y, int m) { return y * 12 + m - 1; }

    static int shownMonth(Context c, int id) {
        int[] t = Koyomi.ymd(EventRepo.today());
        int now = monthIndex(t[0], t[1]);
        long at = Store.sp(c).getLong("wt_" + id, 0);
        if (System.currentTimeMillis() - at > BACK_TO_NOW_MS) return now;
        return Store.sp(c).getInt("wm_" + id, now);
    }

    public static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, MonthWidget.class));
        for (int id : ids) draw(c, m, id);
        if (ids.length > 0) scheduleMidnight(c);
    }

    /** 日付が変わったら描き直す（0時0分30秒ごろ） */
    static void scheduleMidnight(Context c) {
        Calendar k = Calendar.getInstance();
        k.add(Calendar.DAY_OF_MONTH, 1);
        k.set(Calendar.HOUR_OF_DAY, 0);
        k.set(Calendar.MINUTE, 0);
        k.set(Calendar.SECOND, 30);
        k.set(Calendar.MILLISECOND, 0);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 9001, new Intent(c, MonthWidget.class).setAction(ACTION_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.set(AlarmManager.RTC, k.getTimeInMillis(), pi);
    }

    static void draw(Context c, AppWidgetManager m, int wid) {
        Store.loadHolidays(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_month);
        int idx = shownMonth(c, wid);
        int y = idx / 12, mo = idx % 12 + 1;
        v.setTextViewText(R.id.title, y + "年" + mo + "月");
        boolean monFirst = Store.mondayFirst(c);
        int rokuyoMode = Store.rokuyoMode(c);
        boolean showMoon = Store.showMoon(c);
        String[] wd = monFirst ? new String[]{"月", "火", "水", "木", "金", "土", "日"} : new String[]{"日", "月", "火", "水", "木", "金", "土"};
        int[] wIds = {R.id.w0, R.id.w1, R.id.w2, R.id.w3, R.id.w4, R.id.w5, R.id.w6};
        for (int i = 0; i < 7; i++) {
            v.setTextViewText(wIds[i], wd[i]);
            v.setTextColor(wIds[i], wd[i].equals("日") ? MonthView.RED : wd[i].equals("土") ? MonthView.BLUE : 0xFF616161);
        }
        int d1 = Koyomi.dayNo(y, mo, 1);
        int w = Koyomi.weekday(d1);
        int first = d1 - (monFirst ? (w + 6) % 7 : w);
        int last = Koyomi.dayNo(mo == 12 ? y + 1 : y, mo == 12 ? 1 : mo + 1, 1) - 1;
        int rows = (last - first) / 7 + 1;
        int today = EventRepo.today();
        Map<Integer, List<EventRepo.Ev>> ev;
        try { ev = EventRepo.byDay(c, first, first + 41); } catch (Exception e) { ev = Collections.emptyMap(); }
        Set<Integer> off = Store.offDays(c);
        int[] rowIds = {R.id.r0, R.id.r1, R.id.r2, R.id.r3, R.id.r4, R.id.r5};
        for (int r = 0; r < 6; r++) v.setViewVisibility(rowIds[r], r < rows ? android.view.View.VISIBLE : android.view.View.GONE);
        int[] cells = cellIds();
        for (int i = 0; i < 42; i++) {
            int d = first + i;
            int[] ymd = Koyomi.ymd(d);
            boolean in = ymd[1] == mo;
            String hol = Koyomi.holiday(d);
            int wdy = Koyomi.weekday(d);
            int col = (wdy == 0 || hol != null) ? MonthView.RED : wdy == 6 ? MonthView.BLUE : MonthView.INK;
            if (!in) col = (col & 0x00FFFFFF) | 0x55000000;
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int s0 = sb.length();
            sb.append(String.valueOf(ymd[2]));
            int[] phase = showMoon ? Koyomi.phaseOn(d) : null;
            sb.setSpan(new ForegroundColorSpan(d == today ? 0xFFFFFFFF : col), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (phase != null) {
                int sm = sb.length();
                sb.append(new String[]{"🌑", "🌓", "🌕", "🌗"}[phase[0]]);
                sb.setSpan(new RelativeSizeSpan(0.7f), sm, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            // 2行目：祝日の名前（赤）か六曜
            String sub = null;
            int subCol = 0xFF8D6E63;
            if (hol != null) { sub = shortHoliday(hol); subCol = MonthView.RED; }
            else {
                int rk = Koyomi.rokuyo(d);
                if (rokuyoMode == 0 || (rokuyoMode == 1 && (rk == 0 || rk == 5))) { sub = Koyomi.ROKUYO[rk]; subCol = rk == 0 ? MonthView.TAIAN : rk == 5 ? 0xFF757575 : 0xFF8D6E63; }
            }
            if (!in) subCol = (subCol & 0x00FFFFFF) | 0x55000000;
            if (sub != null) {
                sb.append('\n');
                int s1 = sb.length();
                sb.append(sub);
                sb.setSpan(new ForegroundColorSpan(subCol), s1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.68f), s1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            // 3行目：予定（色の点と最初の予定の題名）
            List<EventRepo.Ev> l = ev.get(d);
            if (l != null && !l.isEmpty()) {
                sb.append('\n');
                int s2 = sb.length();
                EventRepo.Ev e = l.get(0);
                sb.append("●");
                sb.setSpan(new ForegroundColorSpan(e.color != 0 ? (e.color | 0xFF000000) : 0xFF42A5F5), s2, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int s3 = sb.length();
                String t = e.title.length() > 4 ? e.title.substring(0, 4) : e.title;
                sb.append(t);
                if (l.size() > 1) sb.append("+").append(String.valueOf(l.size() - 1));
                sb.setSpan(new ForegroundColorSpan(in ? 0xFF424242 : 0x55424242), s3, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.62f), s2, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            v.setTextViewText(cells[i], sb);
            int bg = 0x00000000;
            if (d == today) bg = 0xFFFF7043;
            else if (off.contains(d)) bg = 0x2243A047;
            else if (hol != null && in) bg = 0x14D32F2F;
            v.setInt(cells[i], "setBackgroundColor", bg);
            Intent open = new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.EXTRA_DAY, d)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            v.setOnClickPendingIntent(cells[i], PendingIntent.getActivity(c, 100000 + (wid % 1000) * 64 + i, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        v.setOnClickPendingIntent(R.id.prev, nav(c, wid, ACTION_PREV));
        v.setOnClickPendingIntent(R.id.next, nav(c, wid, ACTION_NEXT));
        Intent home = new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.EXTRA_DAY, idx == monthIndex(Koyomi.ymd(today)[0], Koyomi.ymd(today)[1]) ? today : d1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        v.setOnClickPendingIntent(R.id.title, PendingIntent.getActivity(c, 200000 + wid % 1000, home, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        Intent add = new Intent(c, EventEditActivity.class).putExtra(EventEditActivity.EXTRA_DAY, today).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(c, 210000 + wid % 1000, add, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        m.updateAppWidget(wid, v);
    }

    static PendingIntent nav(Context c, int wid, String action) {
        Intent i = new Intent(c, MonthWidget.class).setAction(action).putExtra(EXTRA_WID, wid);
        int rc = (ACTION_PREV.equals(action) ? 300000 : 400000) + wid % 1000;
        return PendingIntent.getBroadcast(c, rc, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 小さいマスに入るよう祝日名を短くする */
    static String shortHoliday(String h) {
        if (h.startsWith("休日")) return "休日";
        if (h.contains("（")) h = h.substring(0, h.indexOf('（'));
        return h.length() > 5 ? h.substring(0, 5) : h;
    }

    static int[] cellIds() {
        return new int[]{R.id.c0, R.id.c1, R.id.c2, R.id.c3, R.id.c4, R.id.c5, R.id.c6, R.id.c7, R.id.c8, R.id.c9,
                R.id.c10, R.id.c11, R.id.c12, R.id.c13, R.id.c14, R.id.c15, R.id.c16, R.id.c17, R.id.c18, R.id.c19,
                R.id.c20, R.id.c21, R.id.c22, R.id.c23, R.id.c24, R.id.c25, R.id.c26, R.id.c27, R.id.c28, R.id.c29,
                R.id.c30, R.id.c31, R.id.c32, R.id.c33, R.id.c34, R.id.c35, R.id.c36, R.id.c37, R.id.c38, R.id.c39,
                R.id.c40, R.id.c41};
    }
}
