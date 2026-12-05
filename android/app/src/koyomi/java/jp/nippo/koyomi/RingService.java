package jp.nippo.koyomi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.Calendar;
import java.util.Locale;

/** アラームの音を鳴らす係。画面の前に「止める／スヌーズ」の画面（RingActivity）を出す */
public class RingService extends Service {
    static final String ACTION_STOP = "jp.nippo.koyomi.STOP";
    static final String ACTION_SNOOZE = "jp.nippo.koyomi.SNOOZE";
    static final String CH = "koyomi_alarm";
    static final int NOTE_ID = 7001;
    /** 試しに鳴らす：アラームの中身（JSON）をそのまま渡す。保存はしない */
    static final String EXTRA_TEST = "test";

    /** 今鳴っているアラーム（RingActivity が見る） */
    static volatile int ringingId = -1;
    static volatile int ringingSnooze = 0;
    static volatile Alarm ringing = null;
    static volatile boolean ringingTest = false;

    /** あと何回スヌーズできるか（0 ならスヌーズの釦を出さない） */
    static boolean canSnooze() {
        Alarm a = ringing;
        if (a == null || ringingTest) return false;
        return a.snoozeMax == 0 || ringingSnooze < a.snoozeMax;
    }

    private MediaPlayer mp;
    private Vibrator vib;
    private PowerManager.WakeLock wl;
    private final Handler h = new Handler(Looper.getMainLooper());
    private float vol = 0f, target = 0.8f;
    private Runnable ramp, timeout;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String act = in != null ? in.getAction() : null;
        if (ACTION_STOP.equals(act)) { stopAll(); return START_NOT_STICKY; }
        if (ACTION_SNOOZE.equals(act)) {
            Alarm a = ringing;
            if (a != null && canSnooze()) AlarmScheduler.snooze(this, a.id, ringingSnooze + 1, Math.max(1, a.snoozeMin));
            stopAll();
            return START_NOT_STICKY;
        }
        String test = in != null ? in.getStringExtra(EXTRA_TEST) : null;
        Alarm a = null;
        int id = -1;
        if (test != null) { try { a = Alarm.fromJson(new org.json.JSONObject(test)); id = a.id; } catch (Exception ignore) { } }
        else { id = in != null ? in.getIntExtra(AlarmScheduler.EXTRA_ID, -1) : -1; a = Store.alarm(this, id); }
        if (a == null) {
            // 鳴らすものが無い。前景の約束（startForegroundService）だけは守ってから止まる
            if (ringing == null) { startForegroundNote(new Alarm()); stopForeground(true); stopSelf(); }
            return START_NOT_STICKY;
        }
        stopSound();
        if (timeout != null) h.removeCallbacks(timeout);
        if (wl != null && wl.isHeld()) wl.release();
        ringingId = id;
        ringingTest = test != null;
        ringingSnooze = in.getIntExtra(AlarmScheduler.EXTRA_SNOOZE, 0);
        ringing = a;
        startForegroundNote(a);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "koyomi:ring");
        wl.acquire(Math.max(1, a.ringMin) * 60_000L + 10_000L);
        playSound(a);
        if (a.vibrate) startVibrate();
        timeout = this::stopAll;  // 決めた時間たったら止める（スヌーズ扱いにはしない）
        h.postDelayed(timeout, Math.max(1, a.ringMin) * 60_000L);
        Intent ui = new Intent(this, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(ui); } catch (Exception ignore) { } // 画面がつかない機種では通知の全画面表示に任せる
        return START_NOT_STICKY;
    }

    private void startForegroundNote(Alarm a) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "アラーム", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);   // 音はこの係が鳴らす
            ch.enableVibration(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent full = PendingIntent.getActivity(this, 1, new Intent(this, RingActivity.class), fl);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, RingService.class).setAction(ACTION_STOP), fl);
        PendingIntent snz = PendingIntent.getService(this, 3, new Intent(this, RingService.class).setAction(ACTION_SNOOZE), fl);
        String title = String.format(Locale.JAPAN, "%d:%02d %s", a.hour, a.minute, a.label.isEmpty() ? "アラーム" : a.label);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText("止める／" + a.snoozeMin + "分後にもう一度")
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_MAX)
                .setOngoing(true)
                .setFullScreenIntent(full, true)
                .setContentIntent(full)
                .addAction(new Notification.Action.Builder(null, "止める", stop).build());
        if (canSnooze()) b.addAction(new Notification.Action.Builder(null, "スヌーズ", snz).build());
        else b.setContentText("止めるを押してください");
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(NOTE_ID, b.build());
    }

    private void playSound(Alarm a) {
        Uri uri = null;
        if (!a.sound.isEmpty()) uri = Uri.parse(a.sound);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            mp.setDataSource(this, uri);
            mp.setLooping(true);
            target = Math.max(0.05f, Math.min(1f, a.volume / 100f));
            vol = a.rampSec > 0 ? 0.05f : target;
            mp.setVolume(vol, vol);
            mp.prepare();
            mp.start();
            if (a.rampSec > 0) {
                final float step = (target - vol) / (a.rampSec * 2f);
                ramp = new Runnable() {
                    @Override public void run() {
                        if (mp == null) return;
                        vol = Math.min(target, vol + step);
                        try { mp.setVolume(vol, vol); } catch (Exception ignore) { }
                        if (vol < target) h.postDelayed(this, 500);
                    }
                };
                h.postDelayed(ramp, 500);
            }
        } catch (Exception e) {
            // 選んだ音が使えない → スマホのアラーム音でもう一度
            if (!a.sound.isEmpty()) { a.sound = ""; stopSound(); playSound(a); }
        }
    }

    private void startVibrate() {
        vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vib == null) return;
        long[] pat = {0, 800, 600};
        if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pat, 0),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        else vib.vibrate(pat, 0);
    }

    private void stopSound() {
        if (ramp != null) h.removeCallbacks(ramp);
        if (mp != null) { try { mp.stop(); } catch (Exception ignore) { } mp.release(); mp = null; }
        if (vib != null) { vib.cancel(); vib = null; }
    }

    private void stopAll() {
        stopSound();
        if (timeout != null) h.removeCallbacks(timeout);
        ringingId = -1;
        ringing = null;
        ringingTest = false;
        if (wl != null && wl.isHeld()) wl.release();
        stopForeground(true);
        stopSelf();
        sendBroadcast(new Intent(RingActivity.ACTION_FINISH).setPackage(getPackageName()));
        TodayWidget.updateAll(this);
    }

    @Override public void onDestroy() { stopSound(); super.onDestroy(); }

    static String timeText(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(Locale.JAPAN, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }
}
