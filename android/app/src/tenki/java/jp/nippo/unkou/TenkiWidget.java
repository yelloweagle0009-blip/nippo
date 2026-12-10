package jp.nippo.unkou;

// ホーム画面の小窓：御坂峠ルートの色と一言、一番上の理由、データの時刻。押すとアプリが開く
//  ・30分ごと（Android の決まりで一番短い間隔）にデータを読み直す。読み直す間隔はアプリと同じ（予報30分・ほか10分より頻繁に読まない）
//  ・アプリを開いて画面を書き直したときも、同じ判定で書き直す

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.RemoteViews;

import java.util.List;

public class TenkiWidget extends AppWidgetProvider {
    static final int[] LV_COLOR = {0xFF8A8A8A, 0xFF2E7D32, 0xFFF2B705, 0xFFD32F2F};
    static final int[] LV_TEXT = {0xFFFFFFFF, 0xFFFFFFFF, 0xFF2B2100, 0xFFFFFFFF};

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        PendingResult r = goAsync();
        new Thread(() -> {
            try { TenkiData td = new TenkiData(c); td.refreshDue(false); updateAll(c, td.loadAll()); }
            catch (Exception e) { Log.w(TenkiData.TAG, "小窓：失敗 " + e); }
            finally { r.finish(); }
        }).start();
    }

    static RemoteViews build(Context c, TenkiData.Data d) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.tenki_widget);
        Tenki.Judge j = d.route;
        v.setInt(R.id.w_band, "setBackgroundColor", LV_COLOR[j.level]);
        v.setTextViewText(R.id.w_title, "御坂峠ルート");
        v.setTextColor(R.id.w_title, LV_TEXT[j.level]);
        v.setTextViewText(R.id.w_word, "● " + Tenki.LEVEL_WORD[j.level]);
        v.setTextColor(R.id.w_word, LV_TEXT[j.level]);
        List<String> rs = j.reasons();
        v.setTextViewText(R.id.w_reason, rs.isEmpty() ? "当てはまる規制・警報・雪はありません" : "・" + rs.get(0) + (rs.size() > 1 ? "（ほか" + (rs.size() - 1) + "件）" : ""));
        v.setTextViewText(R.id.w_time, Tenki.fmt("d日 H時mm分", d.now) + " の判定");
        PendingIntent open = PendingIntent.getActivity(c, 3, new Intent(c, TenkiActivity.class), PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.w_root, open);
        return v;
    }

    static void updateAll(Context c, TenkiData.Data d) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TenkiWidget.class));
        if (ids.length == 0) return;
        RemoteViews v = build(c, d);
        for (int id : ids) m.updateAppWidget(id, v);
        Log.i(TenkiData.TAG, "小窓を書き直した " + ids.length + "個");
    }
}
