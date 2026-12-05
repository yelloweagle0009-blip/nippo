package jp.nippo.koyomi;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * 予定の読み書き。スマホの「カレンダー」の保管場所（Google カレンダーと同期しているもの）をそのまま使うので、
 * ここで書いた予定は Google カレンダーにも出る。逆も同じ。
 */
public final class EventRepo {
    private EventRepo() {}

    public static final class Ev {
        public long eventId, calendarId;
        public String title, location, description;
        public long begin, end;
        public boolean allDay;
        public int color;
        public String rrule;
        /** 終日の予定の、始まりと終わりの日（日の番号）。終わりは含む */
        public int startDay, endDay;
    }

    public static final class Cal {
        public long id;
        public String name, account;
        public int color;
        public boolean writable;
    }

    public static boolean canRead(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean canWrite(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    public static List<Cal> calendars(Context c) {
        List<Cal> out = new ArrayList<>();
        if (!canRead(c)) return out;
        String[] proj = {CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.VISIBLE};
        try (Cursor cur = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI, proj, null, null, null)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                Cal k = new Cal();
                k.id = cur.getLong(0); k.name = cur.getString(1); k.account = cur.getString(2); k.color = cur.getInt(3);
                k.writable = cur.getInt(4) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR;
                out.add(k);
            }
        } catch (Exception ignore) { }
        return out;
    }

    /** dayFrom〜dayTo（日の番号、両端を含む）の予定。日の番号ごとに分けて返す */
    public static Map<Integer, List<Ev>> byDay(Context c, int dayFrom, int dayTo) {
        Map<Integer, List<Ev>> map = new HashMap<>();
        for (Ev e : range(c, dayFrom, dayTo)) {
            int a = Math.max(dayFrom, e.startDay), b = Math.min(dayTo, e.endDay);
            for (int d = a; d <= b; d++) {
                List<Ev> l = map.get(d);
                if (l == null) { l = new ArrayList<>(); map.put(d, l); }
                l.add(e);
            }
        }
        for (List<Ev> l : map.values()) Collections.sort(l, (x, y) -> {
            if (x.allDay != y.allDay) return x.allDay ? -1 : 1;
            return Long.compare(x.begin, y.begin);
        });
        return map;
    }

    public static List<Ev> range(Context c, int dayFrom, int dayTo) {
        List<Ev> out = new ArrayList<>();
        if (!canRead(c)) return out;
        long a = startOfDay(dayFrom) - 86_400_000L, b = startOfDay(dayTo + 1) + 86_400_000L;
        Uri.Builder ub = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(ub, a);
        ContentUris.appendId(ub, b);
        String[] proj = {CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.DESCRIPTION, CalendarContract.Instances.RRULE, CalendarContract.Instances.VISIBLE};
        Set<String> hidden = Store.hiddenCalendars(c);
        try (Cursor cur = c.getContentResolver().query(ub.build(), proj, null, null, CalendarContract.Instances.BEGIN)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                if (cur.getInt(10) == 0) continue;
                Ev e = new Ev();
                e.eventId = cur.getLong(0); e.calendarId = cur.getLong(1);
                if (hidden.contains(String.valueOf(e.calendarId))) continue;
                e.title = cur.getString(2); if (e.title == null || e.title.isEmpty()) e.title = "（題名なし）";
                e.begin = cur.getLong(3); e.end = cur.getLong(4); e.allDay = cur.getInt(5) != 0;
                e.color = cur.getInt(6); e.location = cur.getString(7); e.description = cur.getString(8); e.rrule = cur.getString(9);
                if (e.allDay) {
                    // 終日の予定は世界時の0時で入っている
                    e.startDay = utcDay(e.begin);
                    e.endDay = Math.max(e.startDay, utcDay(e.end) - 1);
                } else {
                    e.startDay = localDay(e.begin);
                    e.endDay = Math.max(e.startDay, localDay(e.end - 1));
                }
                if (e.endDay < dayFrom || e.startDay > dayTo) continue;
                out.add(e);
            }
        } catch (Exception ignore) { }
        return out;
    }

    /** 予定を書く（新しく作るなら eventId=0）。作った／直した予定の番号を返す（失敗は -1） */
    public static long save(Context c, Ev e, int reminderMin) {
        if (!canWrite(c)) return -1;
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(CalendarContract.Events.CALENDAR_ID, e.calendarId);
        v.put(CalendarContract.Events.TITLE, e.title);
        v.put(CalendarContract.Events.EVENT_LOCATION, e.location == null ? "" : e.location);
        v.put(CalendarContract.Events.DESCRIPTION, e.description == null ? "" : e.description);
        v.put(CalendarContract.Events.ALL_DAY, e.allDay ? 1 : 0);
        if (e.allDay) {
            v.put(CalendarContract.Events.DTSTART, utcStart(e.startDay));
            v.put(CalendarContract.Events.EVENT_TIMEZONE, "UTC");
            long endMs = utcStart(e.endDay + 1);
            if (e.rrule != null && !e.rrule.isEmpty()) { v.put(CalendarContract.Events.DURATION, "P" + (e.endDay - e.startDay + 1) + "D"); v.putNull(CalendarContract.Events.DTEND); }
            else v.put(CalendarContract.Events.DTEND, endMs);
        } else {
            v.put(CalendarContract.Events.DTSTART, e.begin);
            v.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
            if (e.rrule != null && !e.rrule.isEmpty()) { v.put(CalendarContract.Events.DURATION, "P" + Math.max(1, (e.end - e.begin) / 1000) + "S"); v.putNull(CalendarContract.Events.DTEND); }
            else v.put(CalendarContract.Events.DTEND, e.end);
        }
        if (e.rrule != null && !e.rrule.isEmpty()) v.put(CalendarContract.Events.RRULE, e.rrule); else v.putNull(CalendarContract.Events.RRULE);
        try {
            long id;
            if (e.eventId == 0) {
                Uri u = cr.insert(CalendarContract.Events.CONTENT_URI, v);
                if (u == null) return -1;
                id = ContentUris.parseId(u);
            } else {
                id = e.eventId;
                cr.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), v, null, null);
                cr.delete(CalendarContract.Reminders.CONTENT_URI, CalendarContract.Reminders.EVENT_ID + "=?", new String[]{String.valueOf(id)});
            }
            if (reminderMin >= 0) {
                ContentValues r = new ContentValues();
                r.put(CalendarContract.Reminders.EVENT_ID, id);
                r.put(CalendarContract.Reminders.MINUTES, reminderMin);
                r.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
                cr.insert(CalendarContract.Reminders.CONTENT_URI, r);
            }
            return id;
        } catch (Exception ex) { return -1; }
    }

    public static boolean delete(Context c, long eventId) {
        if (!canWrite(c)) return false;
        try { return c.getContentResolver().delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), null, null) > 0; }
        catch (Exception e) { return false; }
    }

    /** 予定の通知（何分前）。無ければ -1 */
    public static int reminderOf(Context c, long eventId) {
        if (!canRead(c)) return -1;
        try (Cursor cur = c.getContentResolver().query(CalendarContract.Reminders.CONTENT_URI, new String[]{CalendarContract.Reminders.MINUTES},
                CalendarContract.Reminders.EVENT_ID + "=?", new String[]{String.valueOf(eventId)}, null)) {
            if (cur != null && cur.moveToFirst()) return cur.getInt(0);
        } catch (Exception ignore) { }
        return -1;
    }

    /** 予定1件の元の中身（繰り返しの元の設定を含む） */
    public static Ev load(Context c, long eventId) {
        if (!canRead(c)) return null;
        String[] proj = {CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND, CalendarContract.Events.ALL_DAY, CalendarContract.Events.EVENT_LOCATION,
                CalendarContract.Events.DESCRIPTION, CalendarContract.Events.RRULE, CalendarContract.Events.DURATION};
        try (Cursor cur = c.getContentResolver().query(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), proj, null, null, null)) {
            if (cur == null || !cur.moveToFirst()) return null;
            Ev e = new Ev();
            e.eventId = eventId; e.calendarId = cur.getLong(0); e.title = cur.getString(1);
            e.begin = cur.getLong(2); e.end = cur.isNull(3) ? e.begin + durationMs(cur.getString(8)) : cur.getLong(3);
            e.allDay = cur.getInt(4) != 0; e.location = cur.getString(5); e.description = cur.getString(6); e.rrule = cur.getString(7);
            if (e.allDay) { e.startDay = utcDay(e.begin); e.endDay = Math.max(e.startDay, utcDay(e.end) - 1); }
            else { e.startDay = localDay(e.begin); e.endDay = Math.max(e.startDay, localDay(e.end - 1)); }
            return e;
        } catch (Exception ex) { return null; }
    }

    static long durationMs(String d) {
        if (d == null) return 3_600_000L;
        try {
            if (d.startsWith("P") && d.endsWith("S")) return Long.parseLong(d.substring(1, d.length() - 1)) * 1000;
            if (d.startsWith("P") && d.endsWith("D")) return Long.parseLong(d.substring(1, d.length() - 1)) * 86_400_000L;
        } catch (NumberFormatException ignore) { }
        return 3_600_000L;
    }

    // ───────── 日の番号と時刻 ─────────
    public static long startOfDay(int dayNo) {
        int[] d = Koyomi.ymd(dayNo);
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(d[0], d[1] - 1, d[2], 0, 0, 0);
        return c.getTimeInMillis();
    }

    public static int localDay(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return Koyomi.dayNo(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    static int utcDay(long ms) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(ms);
        return Koyomi.dayNo(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    static long utcStart(int dayNo) {
        int[] d = Koyomi.ymd(dayNo);
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(d[0], d[1] - 1, d[2], 0, 0, 0);
        return c.getTimeInMillis();
    }

    public static int today() { return localDay(System.currentTimeMillis()); }
}
