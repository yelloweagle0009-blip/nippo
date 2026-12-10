package jp.nippo.unkou;

// 朝の知らせ（設定で入れたときだけ。最初は切ってある）
//  ・決めた時刻（最初は 6:30）に1回だけ、データを読み直して御坂峠ルートの判定を知らせる
//  ・「黄・赤・灰のときだけ」か「毎朝」かを選べる。土日と祝日は知らせない（会社の運行はカレンダー通りの休み）
//  ・時刻はぴったりでなくてよいので、電池を食わない「だいたいの時刻」の目覚まし（setAndAllowWhileIdle）を使う

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Morning extends BroadcastReceiver {
    static final String CH = "morning";
    // 祝日（内閣府「国民の祝日」の一覧 https://www8.cao.go.jp/chosei/shukujitsu/syukujitsu.csv の 2026・2027 年分。ズバリ暦の HolidayData と同じもの）
    static final Set<String> HOLIDAYS = new HashSet<>(Arrays.asList(
            "20260101", "20260112", "20260211", "20260223", "20260320", "20260429", "20260503", "20260504", "20260505", "20260506",
            "20260720", "20260811", "20260921", "20260922", "20260923", "20261012", "20261103", "20261123",
            "20270101", "20270111", "20270211", "20270223", "20270321", "20270322", "20270429", "20270503", "20270504", "20270505",
            "20270719", "20270811", "20270920", "20270923", "20271011", "20271103", "20271123"));

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("tenki", Context.MODE_PRIVATE); }
    static boolean on(Context c) { return prefs(c).getBoolean("morning_on", false); }
    static int minute(Context c) { return prefs(c).getInt("morning_min", 6 * 60 + 30); }
    static boolean always(Context c) { return prefs(c).getBoolean("morning_always", false); }
    static boolean workday(Calendar k) {
        int w = k.get(Calendar.DAY_OF_WEEK);
        if (w == Calendar.SATURDAY || w == Calendar.SUNDAY) return false;
        return !HOLIDAYS.contains(String.format(java.util.Locale.US, "%04d%02d%02d", k.get(Calendar.YEAR), k.get(Calendar.MONTH) + 1, k.get(Calendar.DAY_OF_MONTH)));
    }

    // 次の知らせの時刻（平日だけ）を目覚ましに入れる。切ってあれば消す
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, Morning.class).setAction("jp.nippo.tenki.MORNING"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        if (!on(c)) { Log.i(TenkiData.TAG, "朝の知らせ：切"); return; }
        Calendar k = Calendar.getInstance(Tenki.JST);
        int m = minute(c);
        k.set(Calendar.HOUR_OF_DAY, m / 60); k.set(Calendar.MINUTE, m % 60); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (k.getTimeInMillis() <= System.currentTimeMillis()) k.add(Calendar.DAY_OF_MONTH, 1);
        for (int i = 0; i < 14 && !workday(k); i++) k.add(Calendar.DAY_OF_MONTH, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), pi);
        prefs(c).edit().putLong("morning_next", k.getTimeInMillis()).apply();
        Log.i(TenkiData.TAG, "朝の知らせ：次 " + Tenki.fmt("M月d日(E) H時mm分", k.getTimeInMillis()));
    }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) { schedule(c); return; }
        PendingResult r = goAsync();
        new Thread(() -> {
            try { run(c, false); } catch (Exception e) { Log.w(TenkiData.TAG, "朝の知らせ：失敗 " + e); }
            finally { schedule(c); r.finish(); }
        }).start();
    }

    // データを読み直して判定し、知らせる。test=true は設定画面の「今すぐ試す」（平日か・条件に関係なく出す）
    static String run(Context c, boolean test) {
        Calendar k = Calendar.getInstance(Tenki.JST);
        if (!test && !workday(k)) return "休みの日なので知らせない";
        TenkiData td = new TenkiData(c);
        td.refreshDue(false);
        TenkiData.Data d = td.loadAll();
        Tenki.Judge r = d.route;
        if (!test && !always(c) && r.level == Tenki.GREEN) { Log.i(TenkiData.TAG, "朝の知らせ：緑なので出さない"); return "緑なので知らせない"; }
        List<String> rs = r.reasons();
        String title = "御坂峠ルート：" + Tenki.LEVEL_WORD[r.level];
        StringBuilder body = new StringBuilder();
        for (int j = 0; j < Math.min(3, rs.size()); j++) body.append(j > 0 ? "\n" : "").append("・").append(rs.get(j));
        if (rs.isEmpty()) body.append("当てはまる規制・警報・雪はありません");
        if (rs.size() > 3) body.append("\nほか ").append(rs.size() - 3).append("件");
        notify(c, title, body.toString());
        TenkiWidget.updateAll(c, d);
        Log.i(TenkiData.TAG, "朝の知らせ：出した|" + title + "|" + body.toString().replace("\n", "；"));
        return title;
    }

    static void notify(Context c, String title, String body) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(CH, "朝の知らせ", NotificationManager.IMPORTANCE_DEFAULT));
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TenkiData.TAG, "朝の知らせ：通知の許可が無い"); return;
        }
        PendingIntent open = PendingIntent.getActivity(c, 2, new Intent(c, TenkiActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(body.split("\n")[0])
                .setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true);
        nm.notify(1, b.build());
    }
}
