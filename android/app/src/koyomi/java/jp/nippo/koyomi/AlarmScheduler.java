package jp.nippo.koyomi;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.List;
import java.util.Set;

/** アラームを Android の目覚まし（setAlarmClock）に登録する。電池の節約中でも時刻どおりに鳴り、ステータスバーに時計の印が出る */
public final class AlarmScheduler {
    private AlarmScheduler() {}

    static final String ACTION_RING = "jp.nippo.koyomi.RING";
    static final String EXTRA_ID = "id";
    static final String EXTRA_SNOOZE = "snoozeCount";

    /** すべてのアラームを登録し直す（保存・起動・日付が変わった時などに呼ぶ） */
    public static void rescheduleAll(Context c) {
        Store.loadHolidays(c);
        Set<Integer> off = Store.offDays(c);
        long now = System.currentTimeMillis();
        List<Alarm> list = Store.alarms(c);
        for (Alarm a : list) {
            cancel(c, a.id);
            if (!a.enabled) continue;
            long at = a.nextFire(now, off);
            if (at > 0) set(c, a.id, at, 0);
        }
        TodayWidget.updateAll(c);
    }

    static PendingIntent pi(Context c, int id, int snoozeCount) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(ACTION_RING).putExtra(EXTRA_ID, id).putExtra(EXTRA_SNOOZE, snoozeCount);
        // スヌーズは別の番号で登録する（いつもの次の時刻を上書きしないため）
        int req = snoozeCount > 0 ? id + 100000 : id;
        return PendingIntent.getBroadcast(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void snooze(Context c, int id, int snoozeCount, int minutes) {
        long at = System.currentTimeMillis() + minutes * 60_000L;
        set(c, id, at, snoozeCount);
        Store.sp(c).edit().putLong("snooze_" + id, at).apply();
    }

    static void cancelSnooze(Context c, int id) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pi(c, id, 1));
        Store.sp(c).edit().remove("snooze_" + id).apply();
    }

    static long snoozeAt(Context c, int id) { return Store.sp(c).getLong("snooze_" + id, -1); }

    static void set(Context c, int id, long at, int snoozeCount) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Intent show = new Intent(c, AlarmListActivity.class);
        PendingIntent showPi = PendingIntent.getActivity(c, 0, show, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), pi(c, id, snoozeCount));
        if (snoozeCount == 0) Store.sp(c).edit().putLong("next_" + id, at).apply();
    }

    static void cancel(Context c, int id) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pi(c, id, 0));
        Store.sp(c).edit().remove("next_" + id).apply();
    }

    /** 登録してある次の時刻（無ければ -1） */
    static long scheduledAt(Context c, int id) { return Store.sp(c).getLong("next_" + id, -1); }

    /** 時刻どおりに鳴らす許可があるか（Android 12 以降。USE_EXACT_ALARM を持つので普通は true） */
    static boolean canExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am.canScheduleExactAlarms();
    }

    /** 一番近いアラーム {id, 時刻}。無ければ null */
    static long[] nearest(Context c) {
        long best = Long.MAX_VALUE; int bid = -1;
        for (Alarm a : Store.alarms(c)) {
            if (!a.enabled) continue;
            long at = scheduledAt(c, a.id);
            if (at > 0 && at < best) { best = at; bid = a.id; }
            long sn = snoozeAt(c, a.id);   // スヌーズ中なら、そちらの方が先
            if (sn > System.currentTimeMillis() && sn < best) { best = sn; bid = a.id; }
        }
        return bid < 0 ? null : new long[]{bid, best};
    }
}
