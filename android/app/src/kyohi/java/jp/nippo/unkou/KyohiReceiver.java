package jp.nippo.unkou;

// 国際電話ブロック：電話が鳴り始めたら番号を見て、国際電話なら切る（拒否する）
//  ・「迷惑電話アプリ」の役（あんしんセキュリティが使っている）は取らない。電話が鳴り始めた知らせ（PHONE_STATE）を受け取り、
//    「電話を切る」許可（ANSWER_PHONE_CALLS）で鳴っている電話を拒否する。なので、あんしんセキュリティの警告もそのまま動く
//  ・番号を知るには「通話履歴を読む」許可（READ_CALL_LOG）が要る（Android の決まり）
//  ・拒否した番号と時刻はスマホの中に残し、通知で知らせる（外へは送らない。インターネットの許可も持たない）

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.util.Log;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;

public class KyohiReceiver extends BroadcastReceiver {
    static final String PREF = "kyohi";
    static final long CUT_DELAY_MS = 1000;   // 鳴り始めから切るまで待つ時間（上の説明）

    @Override
    public void onReceive(Context c, Intent in) {
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(in.getAction())) return;
        if (!TelephonyManager.EXTRA_STATE_RINGING.equals(in.getStringExtra(TelephonyManager.EXTRA_STATE))) return;
        SharedPreferences p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        if (!p.getBoolean("on", true)) return;
        // 鳴り始めの知らせは2回来ることがある（番号なし→番号あり）。番号の入っていない1回目は、非通知の判定にだけ使う
        if (!in.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)) return;
        String num = in.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
        // 同じ電話で2回知らせが来ることがあるので、同じ番号を5秒以内に2回は扱わない
        long now = System.currentTimeMillis(); String key = KyohiRule.clean(num);
        if (key.equals(p.getString("lastNum", null)) && now - p.getLong("lastAt", 0) < 5000) return;
        p.edit().putString("lastNum", key).putLong("lastAt", now).apply();
        String why = KyohiRule.reason(num, p.getBoolean("hidden", false), inContacts(c, num));
        if (why == null) return;
        final TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
        if (tm == null || c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) { long t = log(c, p, num, why, "0"); notice(c, t, num, why, false); return; }
        // 記録は切る前に残す（2026-12-01 の試験で、切ったあとに Android の中心が作り直されてアプリも消え、1秒後の確かめが動かず記録が残らないことがあった。
        //  そのため、確かめを待たずに、切る前・切る指示の直後にも記録と通知を書いておく）
        final long t0 = log(c, p, num, why, "2");
        // 鳴り始めのすぐ後だと、切る指示が早すぎて効かないことがある（エミュレーターの試験で確認）。
        // なので1秒ごとに「まだ鳴っているか」を確かめ、鳴っていれば切り直す（最大8回）。切れたかどうかを記録に残す
        final TelephonyManager tel = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
        final PendingResult pr = goAsync();
        final Handler h = new Handler(Looper.getMainLooper());
        final String fNum = num, fWhy = why;
        final String myKey = key;
        Log.i("kyohi", "鳴り始め " + num + " → " + why + " を切る");
        // 鳴り始めてすぐに切ると、Android の着信音を鳴らす係（Telecom の AsyncRingtonePlayer）が着信音の準備中に止められて落ち、
        // Android の中心（system_server）ごと作り直されることがある（2026-12-01 にエミュレーター Android 14 で記録：
        // NullPointerException Ringtone.stop() at AsyncRingtonePlayer.handlePlay）。そのため、着信音の準備が終わるまで少し待ってから切る
        final Runnable cut = new Runnable() {
            int n = 0;
            @Override public void run() {
                boolean r = false;
                try { r = tm.endCall(); } catch (Exception e) { Log.w("kyohi", "切れない", e); }
                n++;
                Log.i("kyohi", "切る指示 " + n + "回目 → " + r);
                if (n == 1) { mark(p, t0, r ? "1" : "0"); notice(c, t0, fNum, fWhy, r); }
                final Runnable self = this;
                h.postDelayed(() -> {
                    boolean still = false;
                    try { still = tel != null && tel.getCallState() == TelephonyManager.CALL_STATE_RINGING; } catch (Exception e) { }
                    // 別の電話が鳴り始めていたら、その電話は切らない（切り直しは同じ番号の電話だけ）
                    boolean other = !myKey.equals(p.getString("lastNum", ""));
                    Log.i("kyohi", "1秒後 まだ鳴っている=" + still + " 別の電話=" + other);
                    if (still && !other && n < 8) self.run();
                    else {
                        boolean ok = !still || other;
                        if (!mark(p, t0, ok ? "1" : "0")) notice(c, t0, fNum, fWhy, ok);   // 結果が変わったときだけ通知を出し直す
                        Log.i("kyohi", "記録した " + (ok ? "切れた" : "切れなかった"));
                        pr.finish();
                    }
                }, 1000);
            }
        };
        h.postDelayed(cut, CUT_DELAY_MS);
    }

    // 連絡先に入っている番号か（入っていれば拒否しない）。連絡先を読む許可が無ければ「入っていない」とみなす
    static boolean inContacts(Context c, String num) {
        String s = KyohiRule.clean(num);
        if (s.isEmpty() || c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return false;
        try (Cursor cur = c.getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(s)),
                new String[]{ContactsContract.PhoneLookup._ID}, null, null, null)) {
            return cur != null && cur.moveToFirst();
        } catch (Exception e) { return false; }
    }

    // 拒否の記録（新しい順に最大100件）。1行＝時刻・番号・理由・結果（1=切れた／0=切れなかった／2=切っている途中）
    // 記録はすぐにスマホに書き込む（commit。アプリが止められても消えないように）
    static synchronized long log(Context c, SharedPreferences p, String num, String why, String st) {
        long t = System.currentTimeMillis();
        String line = t + "\t" + (num == null ? "" : num) + "\t" + why + "\t" + st;
        String old = p.getString("log", "");
        String[] rows = old.isEmpty() ? new String[0] : old.split("\n");
        StringBuilder b = new StringBuilder(line);
        for (int i = 0; i < rows.length && i < 99; i++) b.append('\n').append(rows[i]);
        p.edit().putString("log", b.toString()).commit();
        return t;
    }

    // 時刻 t の記録の結果を書き換える。前と同じ結果なら true（書き換えなし）
    static synchronized boolean mark(SharedPreferences p, long t, String st) {
        String[] rows = p.getString("log", "").split("\n", -1);
        String key = t + "\t";
        for (int i = 0; i < rows.length; i++) {
            if (!rows[i].startsWith(key)) continue;
            int k = rows[i].lastIndexOf('\t');
            if (rows[i].substring(k + 1).equals(st)) return true;
            rows[i] = rows[i].substring(0, k + 1) + st;
            p.edit().putString("log", String.join("\n", rows)).commit();
            return false;
        }
        return false;
    }

    // 通知（同じ電話は同じ通知を出し直す）
    static void notice(Context c, long t, String num, String why, boolean ok) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel("kyohi", "拒否した電話", NotificationManager.IMPORTANCE_LOW));
            Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "kyohi") : new Notification.Builder(c);
            nb.setSmallIcon(android.R.drawable.sym_call_missed)
              .setContentTitle(ok ? why + "を拒否しました" : why + "でしたが、拒否できませんでした")
              .setContentText(num == null || num.isEmpty() ? "番号なし" : num)
              .setAutoCancel(true);
            nm.notify((int) (t % 100000), nb.build());
        } catch (Exception e) { }
    }
}
