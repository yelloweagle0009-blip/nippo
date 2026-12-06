package jp.nippo.koyomi;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import jp.nippo.unkou.R;

/** 今日のウィジェット：日付・六曜・祝日・旧暦、次のアラーム（休む日なら理由も）、今日の予定 */
public class TodayWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
        MonthWidget.scheduleMidnight(c);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { draw(c, m, id); }

    public static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        for (int id : ids) draw(c, m, id);
        if (ids.length > 0) MonthWidget.scheduleMidnight(c);
    }

    static void draw(Context c, AppWidgetManager m, int wid) {
        Store.loadHolidays(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today);
        int d = EventRepo.today();
        int[] ymd = Koyomi.ymd(d);
        v.setTextViewText(R.id.month, ymd[1] + "月 " + Ui.WD[Koyomi.weekday(d)] + "曜日");
        v.setTextViewText(R.id.day, String.valueOf(ymd[2]));
        v.setTextColor(R.id.day, Ui.dayColor(d));
        int rk = Koyomi.rokuyo(d);
        v.setTextViewText(R.id.rokuyo, Koyomi.ROKUYO[rk]);
        v.setTextColor(R.id.rokuyo, rk == 0 ? MonthView.TAIAN : rk == 5 ? 0xFF757575 : 0xFF8D6E63);
        double age = Koyomi.moonAge(d);
        int[] ph = Koyomi.phaseOn(d);
        v.setTextViewText(R.id.lunar, Ui.lunarText(d).replace("旧暦", "旧") + "\n" + (ph != null ? Koyomi.PHASE_NAME[ph[0]] : String.format(java.util.Locale.JAPAN, "月齢%.1f", age)));
        v.setImageViewBitmap(R.id.moon, MoonDraw.bitmap(Math.round(18 * c.getResources().getDisplayMetrics().density), age));
        String hol = Koyomi.holiday(d);
        String sk = Store.showSekki(c) ? Koyomi.sekki(d) : null;
        boolean off = Store.offDays(c).contains(d);
        StringBuilder top = new StringBuilder();
        if (hol != null) top.append(hol);
        if (sk != null) top.append(top.length() > 0 ? "・" : "").append(sk);
        if (off) top.append(top.length() > 0 ? "・" : "").append(Store.offLabel(c, d));
        if (top.length() > 0) {
            v.setViewVisibility(R.id.holiday, View.VISIBLE);
            v.setTextViewText(R.id.holiday, top.toString());
            v.setTextColor(R.id.holiday, hol != null ? MonthView.RED : 0xFF2E7D32);
        } else v.setViewVisibility(R.id.holiday, View.GONE);
        // ズバリ（短い言い方で1行）。色は カレンダーの画面と同じ
        Zubari.Result z = Zubari.of(d);
        v.setTextViewText(R.id.zubari, "ズバリ " + z.shortText);
        v.setTextColor(R.id.zubari, CalendarActivity.TONE_COLOR[z.tone + 1]);
        // 運勢・吉日・凶日（1行）
        StringBuilder kb = new StringBuilder();
        Shichu.Chart ch = Store.chart(c);
        if (ch != null) { int[] r = Shichu.daily(ch, d); kb.append("運勢").append(Shichu.MARK[r[1]]); }
        if (Store.showKichi(c)) { boolean first = true; for (String k : Koyomi.kichijitsu(d)) { kb.append(first ? (kb.length() > 0 ? " ★" : "★") : "・").append(k); first = false; } }
        if (Store.showKyo(c)) for (String k : Koyomi.kyojitsu(d)) kb.append(kb.length() > 0 ? "・" : "").append(k);
        if (kb.length() > 0) { v.setViewVisibility(R.id.kichi, View.VISIBLE); v.setTextViewText(R.id.kichi, kb.toString()); }
        else v.setViewVisibility(R.id.kichi, View.GONE);

        v.setTextViewText(R.id.alarm, alarmText(c));

        // 今日の予定
        Map<Integer, List<EventRepo.Ev>> ev;
        try { ev = EventRepo.byDay(c, d, d); } catch (Exception e) { ev = Collections.emptyMap(); }
        List<EventRepo.Ev> list = ev.get(d);
        int[] eIds = {R.id.e0, R.id.e1, R.id.e2, R.id.e3, R.id.e4};
        for (int i = 0; i < eIds.length; i++) {
            if (list == null && i == 0) {
                v.setViewVisibility(eIds[0], View.VISIBLE);
                v.setTextViewText(eIds[0], EventRepo.canRead(c) ? "今日の予定はありません" : "予定を出すにはアプリを開いて許可してください");
                v.setTextColor(eIds[0], 0xFF9E9E9E);
                continue;
            }
            if (list == null || i >= list.size()) { v.setViewVisibility(eIds[i], View.GONE); continue; }
            EventRepo.Ev e = list.get(i);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            sb.append("● ");
            sb.setSpan(new ForegroundColorSpan(e.color != 0 ? (e.color | 0xFF000000) : 0xFF42A5F5), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int s = sb.length();
            sb.append(e.allDay ? "終日" : Ui.hm(e.begin));
            sb.setSpan(new ForegroundColorSpan(0xFF616161), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ").append(e.title);
            if (i == eIds.length - 1 && list.size() > eIds.length) sb.append("　ほか").append(String.valueOf(list.size() - eIds.length)).append("件");
            v.setViewVisibility(eIds[i], View.VISIBLE);
            v.setTextViewText(eIds[i], sb);
            v.setTextColor(eIds[i], MonthView.INK);
        }

        int fl = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent open = new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.EXTRA_DAY, d)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent po = PendingIntent.getActivity(c, 500000 + wid % 1000, open, fl);
        v.setOnClickPendingIntent(R.id.left, po);
        v.setOnClickPendingIntent(R.id.events, po);
        Intent add = new Intent(c, EventEditActivity.class).putExtra(EventEditActivity.EXTRA_DAY, d).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.btn_add, PendingIntent.getActivity(c, 510000 + wid % 1000, add, fl));
        Intent al = new Intent(c, AlarmListActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pa = PendingIntent.getActivity(c, 520000 + wid % 1000, al, fl);
        v.setOnClickPendingIntent(R.id.btn_alarm, pa);
        v.setOnClickPendingIntent(R.id.alarm, pa);
        m.updateAppWidget(wid, v);
    }

    /** 「⏰ 明日 6:00」「⏰ 12/8(月) 6:00（明日は祝日でお休み）」など */
    static String alarmText(Context c) {
        long[] n = AlarmScheduler.nearest(c);
        if (n == null) return "⏰ アラームなし";
        long at = n[1];
        int day = EventRepo.localDay(at), t = EventRepo.today();
        String when = day == t ? "今日" : day == t + 1 ? "明日" : Ui.shortMd(day);
        StringBuilder sb = new StringBuilder("⏰ " + when + " " + Ui.hm(at));
        Alarm a = Store.alarm(c, (int) n[0]);
        if (a != null && !a.label.isEmpty()) sb.append(" ").append(a.label);
        // 明日はふだん鳴る曜日なのに休む → 理由を出す（鳴らないことが一目でわかる）
        if (a != null && a.days != 0 && day > t + 1) {
            int tm = t + 1;
            if ((a.days & (1 << Koyomi.weekday(tm))) != 0) {
                String r = a.skipReason(tm, Store.offDays(c));
                if ("自分の休み".equals(r)) r = Store.offLabel(c, tm);
                if (r != null) sb.append("\n明日は鳴りません（").append(r).append("）");
            }
        }
        return sb.toString();
    }
}
