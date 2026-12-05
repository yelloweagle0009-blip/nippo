package jp.nippo.koyomi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 時刻になったら呼ばれる：音を鳴らす係（RingService）を起こし、次の回を登録し直す */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        int id = in.getIntExtra(AlarmScheduler.EXTRA_ID, -1);
        int snoozeCount = in.getIntExtra(AlarmScheduler.EXTRA_SNOOZE, 0);
        Alarm a = Store.alarm(c, id);
        if (a == null || !a.enabled) return;
        if (snoozeCount > 0) Store.sp(c).edit().remove("snooze_" + id).apply();
        // 1回だけのアラームは鳴ったら切る。毎週のものは次の回を登録
        if (snoozeCount == 0) {
            if (a.days == 0) { a.enabled = false; Store.putAlarm(c, a); }
            if (a.skipOnce != 0) {
                // 休みにした日を過ぎたら印を消す
                int today = Koyomi.dayNo(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR),
                        java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1,
                        java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH));
                if (a.skipOnce < today) { a.skipOnce = 0; Store.putAlarm(c, a); }
            }
            AlarmScheduler.rescheduleAll(c);
        }
        Intent s = new Intent(c, RingService.class).putExtra(AlarmScheduler.EXTRA_ID, id).putExtra(AlarmScheduler.EXTRA_SNOOZE, snoozeCount);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
    }
}
