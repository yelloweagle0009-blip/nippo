package jp.nippo.koyomi;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 設定・アラーム・自分の休みの日を保存する（スマホの中だけ。外には送らない） */
public final class Store {
    private Store() {}

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("koyomi", Context.MODE_PRIVATE); }

    // ───────── 祝日表 ─────────
    private static boolean holidaysLoaded = false;

    /** アプリに入れてある内閣府の祝日表と、あとから取り込んだ新しい表を読む（1回だけ） */
    public static synchronized void loadHolidays(Context c) {
        if (holidaysLoaded) return;
        reloadHolidays(c);
        holidaysLoaded = true;
    }

    /** 取り込んだ表がある年はそちらだけを使う（祝日が動いた・無くなった時に古い日が残らないように） */
    static synchronized void reloadHolidays(Context c) {
        List<String> lines = new ArrayList<>();
        Set<String> years = new HashSet<>();
        String extra = sp(c).getString("holiday_extra", "");
        if (!extra.isEmpty()) for (String l : extra.split("\n")) { if (l.length() >= 8) { lines.add(l); years.add(l.substring(0, 4)); } }
        for (String l : HolidayData.LINES) if (!years.contains(l.substring(0, 4))) lines.add(l);
        Koyomi.clearOfficial();
        Koyomi.loadOfficial(lines);
    }

    /** 内閣府の CSV（Shift_JIS の中身を文字にしたもの）を取り込む。取り込んだ行数を返す */
    public static int importHolidayCsv(Context c, String csv) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String l : csv.split("\r?\n")) {
            String[] p = l.split(",");
            if (p.length < 2) continue;
            String[] d = p[0].trim().split("/");
            if (d.length != 3) continue;
            try {
                int y = Integer.parseInt(d[0]), m = Integer.parseInt(d[1]), dd = Integer.parseInt(d[2]);
                sb.append(String.format("%04d%02d%02d,%s\n", y, m, dd, p[1].trim()));
                n++;
            } catch (NumberFormatException ignore) { }
        }
        if (n > 100) {
            sp(c).edit().putString("holiday_extra", sb.toString()).putLong("holiday_extra_at", System.currentTimeMillis()).commit();
            reloadHolidays(c);
        }
        return n;
    }

    // ───────── 表示の設定 ─────────
    /** 画面とウィジェットの色（Theme の番号。Theme.DAILY＝日替わり）。前の版から使っている人も、最初はラベンダー */
    public static int theme(Context c) { return sp(c).getInt("theme", 0); }
    public static void setTheme(Context c, int v) { sp(c).edit().putInt("theme", v).apply(); }
    public static boolean mondayFirst(Context c) { return sp(c).getBoolean("monday_first", false); }
    public static void setMondayFirst(Context c, boolean v) { sp(c).edit().putBoolean("monday_first", v).apply(); }
    /** 六曜の出し方：0=全部 1=大安と仏滅だけ 2=出さない */
    public static int rokuyoMode(Context c) { return sp(c).getInt("rokuyo_mode", 0); }
    public static void setRokuyoMode(Context c, int v) { sp(c).edit().putInt("rokuyo_mode", v).apply(); }
    public static boolean showLunar(Context c) { return sp(c).getBoolean("show_lunar", false); }
    public static void setShowLunar(Context c, boolean v) { sp(c).edit().putBoolean("show_lunar", v).apply(); }
    /** 文字の大きさ：0=ふつう 1=大きめ 2=とても大きい */
    /** 吉日（天赦日・一粒万倍日など）を出す */
    public static boolean showKichi(Context c) { return sp(c).getBoolean("show_kichi", true); }
    public static void setShowKichi(Context c, boolean v) { sp(c).edit().putBoolean("show_kichi", v).apply(); }
    /** 凶日（不成就日・三隣亡）を出す */
    public static boolean showKyo(Context c) { return sp(c).getBoolean("show_kyo", false); }
    public static void setShowKyo(Context c, boolean v) { sp(c).edit().putBoolean("show_kyo", v).apply(); }
    /** 月の満ち欠け（新月・上弦・満月・下弦）を出す */
    public static boolean showMoon(Context c) { return sp(c).getBoolean("show_moon", true); }
    public static void setShowMoon(Context c, boolean v) { sp(c).edit().putBoolean("show_moon", v).apply(); }
    /** 二十四節気を出す */
    public static boolean showSekki(Context c) { return sp(c).getBoolean("show_sekki", true); }
    public static void setShowSekki(Context c, boolean v) { sp(c).edit().putBoolean("show_sekki", v).apply(); }

    /** 自分の生年月日と生まれた時刻（四柱推命用。スマホの中だけに保存）。{年,月,日,時,分}、時が分からなければ時=-1。未設定なら null */
    public static int[] birth(Context c) {
        int y = sp(c).getInt("birth_y", 0);
        if (y == 0) return null;
        return new int[]{y, sp(c).getInt("birth_m", 1), sp(c).getInt("birth_d", 1), sp(c).getInt("birth_h", -1), sp(c).getInt("birth_mi", 0)};
    }
    public static void setBirth(Context c, int y, int m, int d, int h, int mi) {
        sp(c).edit().putInt("birth_y", y).putInt("birth_m", m).putInt("birth_d", d).putInt("birth_h", h).putInt("birth_mi", mi).apply();
    }
    /** 「広告を消す」を買ってあるか（Google Play に確かめた結果を覚えておく） */
    public static boolean adFree(Context c) { return sp(c).getBoolean("ad_free", false); }
    public static void setAdFree(Context c, boolean v) { sp(c).edit().putBoolean("ad_free", v).apply(); }
    /** 生まれを消す（スマホの中に残さない） */
    public static void clearBirth(Context c) { sp(c).edit().remove("birth_y").remove("birth_m").remove("birth_d").remove("birth_h").remove("birth_mi").apply(); }
    /** 命式（未設定なら null） */
    public static Shichu.Chart chart(Context c) {
        int[] b = birth(c);
        return b == null ? null : Shichu.chart(b[0], b[1], b[2], b[3], b[4]);
    }

    public static int textSize(Context c) { return sp(c).getInt("text_size", 1); }
    public static void setTextSize(Context c, int v) { sp(c).edit().putInt("text_size", v).apply(); }
    /** 予定を出すカレンダー（空なら全部） */
    public static Set<String> hiddenCalendars(Context c) { return new HashSet<>(sp(c).getStringSet("hidden_cals", new HashSet<>())); }
    public static void setHiddenCalendars(Context c, Set<String> v) { sp(c).edit().putStringSet("hidden_cals", v).apply(); }
    /** 予定を書き込むカレンダーの番号（-1 なら最初に見つかったもの） */
    public static long writeCalendar(Context c) { return sp(c).getLong("write_cal", -1); }
    public static void setWriteCalendar(Context c, long v) { sp(c).edit().putLong("write_cal", v).apply(); }

    // ───────── 自分の休みの日（アラームを鳴らさない日。カレンダーにも印を出す） ─────────
    public static Set<Integer> offDays(Context c) {
        Set<Integer> s = new HashSet<>();
        for (String x : sp(c).getStringSet("off_days", new HashSet<>())) {
            try { s.add(Integer.parseInt(x)); } catch (NumberFormatException ignore) { }
        }
        return s;
    }
    public static void setOffDay(Context c, int dayNo, boolean off) {
        setOffDays(c, java.util.Collections.singletonList(dayNo), off, null);
    }

    /** まとめて休みにする／消す。label は休みの種類（有給・年末年始・GW など。null なら変えない） */
    public static void setOffDays(Context c, java.util.Collection<Integer> days, boolean off, String label) {
        Set<String> s = new HashSet<>(sp(c).getStringSet("off_days", new HashSet<>()));
        JSONObject labels;
        try { labels = new JSONObject(sp(c).getString("off_labels", "{}")); } catch (JSONException e) { labels = new JSONObject(); }
        for (int d : days) {
            String k = String.valueOf(d);
            if (off) {
                s.add(k);
                if (label != null) { try { labels.put(k, label); } catch (JSONException ignore) { } }
            } else { s.remove(k); labels.remove(k); }
        }
        sp(c).edit().putStringSet("off_days", s).putString("off_labels", labels.toString()).apply();
    }

    /** 休みの種類（付けていなければ「休み」） */
    public static String offLabel(Context c, int dayNo) {
        try { return new JSONObject(sp(c).getString("off_labels", "{}")).optString(String.valueOf(dayNo), "休み"); }
        catch (JSONException e) { return "休み"; }
    }

    /** 全部の休みの種類（日の番号→種類） */
    public static java.util.Map<Integer, String> offLabels(Context c) {
        java.util.Map<Integer, String> m = new java.util.HashMap<>();
        JSONObject o;
        try { o = new JSONObject(sp(c).getString("off_labels", "{}")); } catch (JSONException e) { o = new JSONObject(); }
        for (int d : offDays(c)) m.put(d, o.optString(String.valueOf(d), "休み"));
        return m;
    }

    /** 休みの種類の選択肢（自分で足した種類も覚える） */
    public static java.util.List<String> offKinds(Context c) {
        java.util.List<String> l = new ArrayList<>(Arrays.asList("有給", "会社の休み", "年末年始", "GW", "夏休み", "振替休日", "休み"));
        for (String x : sp(c).getString("off_kinds_extra", "").split("\n")) if (!x.isEmpty() && !l.contains(x)) l.add(l.size() - 1, x);
        return l;
    }
    public static void addOffKind(Context c, String k) {
        String cur = sp(c).getString("off_kinds_extra", "");
        if (!offKinds(c).contains(k)) sp(c).edit().putString("off_kinds_extra", cur.isEmpty() ? k : cur + "\n" + k).apply();
    }

    // ───────── アラーム ─────────
    public static List<Alarm> alarms(Context c) {
        List<Alarm> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString("alarms", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Alarm.fromJson(a.getJSONObject(i)));
        } catch (JSONException ignore) { }
        return out;
    }
    public static void saveAlarms(Context c, List<Alarm> list) {
        JSONArray a = new JSONArray();
        for (Alarm x : list) {
            try { a.put(x.toJson()); } catch (JSONException ignore) { }
        }
        sp(c).edit().putString("alarms", a.toString()).commit();
    }
    public static Alarm alarm(Context c, int id) {
        for (Alarm a : alarms(c)) if (a.id == id) return a;
        return null;
    }
    public static void putAlarm(Context c, Alarm al) {
        List<Alarm> list = alarms(c);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == al.id) { list.set(i, al); found = true; }
        if (!found) list.add(al);
        saveAlarms(c, list);
    }
    public static void removeAlarm(Context c, int id) {
        List<Alarm> list = alarms(c);
        List<Alarm> keep = new ArrayList<>();
        for (Alarm a : list) if (a.id != id) keep.add(a);
        saveAlarms(c, keep);
    }
    public static int newAlarmId(Context c) {
        int n = sp(c).getInt("alarm_seq", 1);
        sp(c).edit().putInt("alarm_seq", n + 1).apply();
        return n;
    }

    static String readAsset(Context c, String name) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open(name), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    static JSONObject obj() { return new JSONObject(); }

    // ───────── その日の体感の記録（○＝+1 △＝0 ×＝−1。スマホの中だけに保存）2026-12-13 ─────────
    // 占いが自分に合うかを、自分の記録で確かめるため（MatchActivity）
    public static java.util.TreeMap<Integer, Integer> feels(Context c) {
        java.util.TreeMap<Integer, Integer> m = new java.util.TreeMap<>();
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp(c).getString("feels", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) { String k = it.next(); m.put(Integer.parseInt(k), o.getInt(k)); }
        } catch (Exception ignore) { }
        return m;
    }
    public static Integer feel(Context c, int dayNo) { return feels(c).get(dayNo); }
    /** v が null なら消す */
    public static void setFeel(Context c, int dayNo, Integer v) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp(c).getString("feels", "{}"));
            if (v == null) o.remove(String.valueOf(dayNo)); else o.put(String.valueOf(dayNo), (int) v);
            sp(c).edit().putString("feels", o.toString()).apply();
        } catch (Exception ignore) { }
    }

    // ───────── お守りことば：お気に入り（言葉の id を新しい順に、改行で区切って持つ） ─────────
    public static List<String> favs(Context c) {
        List<String> out = new ArrayList<>();
        for (String s : sp(c).getString("fav_words", "").split("\n")) if (!s.isEmpty()) out.add(s);
        return out;
    }
    public static boolean isFav(Context c, String id) { return favs(c).contains(id); }
    public static void setFav(Context c, String id, boolean on) {
        List<String> l = favs(c);
        l.remove(id);
        if (on) l.add(0, id);
        sp(c).edit().putString("fav_words", android.text.TextUtils.join("\n", l)).apply();
    }
}
