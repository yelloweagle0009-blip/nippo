package jp.nippo.koyomi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** スマホを再起動した・時計や日付が変わった・アプリを更新した → アラームを登録し直し、ウィジェットを描き直す */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        AlarmScheduler.rescheduleAll(c);
        MonthWidget.updateAll(c);
        TodayWidget.updateAll(c);
    }
}
