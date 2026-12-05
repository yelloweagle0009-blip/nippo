package jp.nippo.koyomi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 暦の計算（Android に頼らない部分。パソコンでも試せる）
 *  - 朔（新月）と中気の時刻を天文計算で出す（Jean Meeus『Astronomical Algorithms』の式）
 *  - 旧暦の月と日を決める（天保暦の決まり：冬至を含む月が11月、中気の無い月が閏月）
 *  - 六曜＝（旧暦の月＋日）を6で割った余り
 *  - 祝日＝内閣府の一覧（2027年まで）＋それ以降は祝日法の決まりで計算
 * 時刻はすべて日本時間（UTC+9）。
 */
public final class Koyomi {
    private Koyomi() {}

    public static final String[] ROKUYO = {"大安", "赤口", "先勝", "友引", "先負", "仏滅"};

    // ───────── 日付と通日（ユリウス日） ─────────
    /** 年月日（グレゴリオ暦）→ その日の 0時（世界時）のユリウス日 */
    public static double jd(int y, int m, double d) {
        if (m <= 2) { y -= 1; m += 12; }
        int a = y / 100;
        int b = 2 - a + a / 4;
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }

    /** ユリウス日 → {年, 月, 日(小数)} */
    public static double[] fromJd(double jd) {
        double z0 = jd + 0.5;
        double z = Math.floor(z0), f = z0 - z;
        double a = z;
        if (z >= 2299161) { double al = Math.floor((z - 1867216.25) / 36524.25); a = z + 1 + al - Math.floor(al / 4); }
        double b = a + 1524, c = Math.floor((b - 122.1) / 365.25), d = Math.floor(365.25 * c), e = Math.floor((b - d) / 30.6001);
        double day = b - d - Math.floor(30.6001 * e) + f;
        int mo = (int) (e < 14 ? e - 1 : e - 13);
        int yr = (int) (mo > 2 ? c - 4716 : c - 4715);
        return new double[]{yr, mo, day};
    }

    /** 日の番号（日本時間の暦日。1日ずつ増える整数）。年月日から */
    public static int dayNo(int y, int m, int d) { return (int) Math.floor(jd(y, m, d) + 0.5); }

    /** 日本時間の時刻（ユリウス日・世界時）→ その日本時間の暦日の番号 */
    static int jstDayNo(double jdUt) { return (int) Math.floor(jdUt + 0.5 + 9.0 / 24.0); }

    /** 日の番号 → {年, 月, 日} */
    public static int[] ymd(int dayNo) {
        double[] r = fromJd(dayNo - 0.5);
        return new int[]{(int) r[0], (int) r[1], (int) Math.floor(r[2] + 1e-9)};
    }

    /** 曜日：0=日曜 … 6=土曜 */
    public static int weekday(int dayNo) { return ((dayNo + 1) % 7 + 7) % 7; }

    /** 地球の自転の遅れ（地球時と世界時の差、秒）。Espenak・Meeus の近似式 */
    static double deltaT(double year) {
        double t = year - 2000;
        if (year < 2005) return 63.86 + 0.3345 * t - 0.060374 * t * t + 0.0017275 * t * t * t;
        if (year < 2050) return 62.92 + 0.32217 * t + 0.005589 * t * t;
        double u = (year - 1820) / 100;
        return -20 + 32 * u * u - 0.5628 * (2150 - year);
    }

    // ───────── 朔（新月） Meeus 49章 ─────────
    /** k 番目の朔の時刻（ユリウス日・世界時）。k=0 が 2000年1月6日ごろ */
    public static double newMoon(double k) { return moonPhase(Math.floor(k), 0); }

    /**
     * 月相の時刻（ユリウス日・世界時）。Meeus『Astronomical Algorithms』49章。
     * phase：0=朔（新月） 1=上弦 2=望（満月） 3=下弦。n は朔の番号（n=0 が 2000年1月6日ごろ）
     */
    public static double moonPhase(double n, int phase) {
        double k = n + phase * 0.25;
        double T = k / 1236.85, T2 = T * T, T3 = T2 * T, T4 = T3 * T;
        double jde = 2451550.09766 + 29.530588861 * k + 0.00015437 * T2 - 0.000000150 * T3 + 0.00000000073 * T4;
        double E = 1 - 0.002516 * T - 0.0000074 * T2;
        double M = rad(2.5534 + 29.10535670 * k - 0.0000014 * T2 - 0.00000011 * T3);
        double Mp = rad(201.5643 + 385.81693528 * k + 0.0107582 * T2 + 0.00001238 * T3 - 0.000000058 * T4);
        double F = rad(160.7108 + 390.67050284 * k - 0.0016118 * T2 - 0.00000227 * T3 + 0.000000011 * T4);
        double Om = rad(124.7746 - 1.56375588 * k + 0.0020672 * T2 + 0.00000215 * T3);
        double c;
        if (phase == 0 || phase == 2) {
            boolean nm = phase == 0;
            c = (nm ? -0.40720 : -0.40614) * Math.sin(Mp)
                    + (nm ? 0.17241 : 0.17302) * E * Math.sin(M)
                    + (nm ? 0.01608 : 0.01614) * Math.sin(2 * Mp)
                    + (nm ? 0.01039 : 0.01043) * Math.sin(2 * F)
                    + (nm ? 0.00739 : 0.00734) * E * Math.sin(Mp - M)
                    + (nm ? -0.00514 : -0.00515) * E * Math.sin(Mp + M)
                    + (nm ? 0.00208 : 0.00209) * E * E * Math.sin(2 * M)
                    - 0.00111 * Math.sin(Mp - 2 * F)
                    - 0.00057 * Math.sin(Mp + 2 * F)
                    + 0.00056 * E * Math.sin(2 * Mp + M)
                    - 0.00042 * Math.sin(3 * Mp)
                    + 0.00042 * E * Math.sin(M + 2 * F)
                    + 0.00038 * E * Math.sin(M - 2 * F)
                    - 0.00024 * E * Math.sin(2 * Mp - M)
                    - 0.00017 * Math.sin(Om)
                    - 0.00007 * Math.sin(Mp + 2 * M)
                    + 0.00004 * Math.sin(2 * Mp - 2 * F)
                    + 0.00004 * Math.sin(3 * M)
                    + 0.00003 * Math.sin(Mp + M - 2 * F)
                    + 0.00003 * Math.sin(2 * Mp + 2 * F)
                    - 0.00003 * Math.sin(Mp + M + 2 * F)
                    + 0.00003 * Math.sin(Mp - M + 2 * F)
                    - 0.00002 * Math.sin(Mp - M - 2 * F)
                    - 0.00002 * Math.sin(3 * Mp + M)
                    + 0.00002 * Math.sin(4 * Mp);
        } else {
            c = -0.62801 * Math.sin(Mp)
                    + 0.17172 * E * Math.sin(M)
                    - 0.01183 * E * Math.sin(Mp + M)
                    + 0.00862 * Math.sin(2 * Mp)
                    + 0.00804 * Math.sin(2 * F)
                    + 0.00454 * E * Math.sin(Mp - M)
                    + 0.00204 * E * E * Math.sin(2 * M)
                    - 0.00180 * Math.sin(Mp - 2 * F)
                    - 0.00070 * Math.sin(Mp + 2 * F)
                    - 0.00040 * Math.sin(3 * Mp)
                    - 0.00034 * E * Math.sin(2 * Mp - M)
                    + 0.00032 * E * Math.sin(M + 2 * F)
                    + 0.00032 * E * Math.sin(M - 2 * F)
                    - 0.00028 * E * E * Math.sin(Mp + 2 * M)
                    + 0.00027 * E * Math.sin(2 * Mp + M)
                    - 0.00017 * Math.sin(Om)
                    - 0.00005 * Math.sin(Mp - M - 2 * F)
                    + 0.00004 * Math.sin(2 * Mp + 2 * F)
                    - 0.00004 * Math.sin(Mp + M + 2 * F)
                    + 0.00004 * Math.sin(Mp - 2 * M)
                    + 0.00003 * Math.sin(Mp + M - 2 * F)
                    + 0.00003 * Math.sin(3 * M)
                    + 0.00002 * Math.sin(2 * Mp - 2 * F)
                    + 0.00002 * Math.sin(Mp - M + 2 * F)
                    - 0.00002 * Math.sin(3 * Mp + M);
            double w = 0.00306 - 0.00038 * E * Math.cos(M) + 0.00026 * Math.cos(Mp) - 0.00002 * Math.cos(Mp - M)
                    + 0.00002 * Math.cos(Mp + M) + 0.00002 * Math.cos(2 * F);
            c += phase == 1 ? w : -w;
        }
        double[] A = {
                299.77 + 0.107408 * k - 0.009173 * T2, 251.88 + 0.016321 * k, 251.83 + 26.651886 * k,
                349.42 + 36.412478 * k, 84.66 + 18.206239 * k, 141.74 + 53.303771 * k, 207.14 + 2.453732 * k,
                154.84 + 7.306860 * k, 34.52 + 27.261239 * k, 207.19 + 0.121824 * k, 291.34 + 1.844379 * k,
                161.72 + 24.198154 * k, 239.56 + 25.513099 * k, 331.55 + 3.592518 * k};
        double[] W = {0.000325, 0.000165, 0.000164, 0.000126, 0.000110, 0.000062, 0.000060,
                0.000056, 0.000047, 0.000042, 0.000040, 0.000037, 0.000035, 0.000023};
        double add = 0;
        for (int i = 0; i < 14; i++) add += W[i] * Math.sin(rad(A[i]));
        jde += c + add;
        double year = 2000 + k / 12.3685;
        return jde - deltaT(year) / 86400.0;
    }

    // ───────── 月の満ち欠け ─────────
    public static final String[] PHASE_NAME = {"新月", "上弦", "満月", "下弦"};

    /** この日（日本時間）に月相（新月・上弦・満月・下弦）の瞬間があれば {月相, 時, 分}。無ければ null */
    public static synchronized int[] phaseOn(int dayNo) {
        double t = dayNo - 0.5 - 9.0 / 24;                 // その日の日本時間0時（世界時のユリウス日）
        double n = Math.floor((t - 2451550.09766) / 29.530588861);
        for (double m = n - 1; m <= n + 1; m++) {
            for (int p = 0; p < 4; p++) {
                double jd = moonPhase(m, p);
                if (jd >= t && jd < t + 1) {
                    int min = (int) Math.floor((jd - t) * 1440);
                    return new int[]{p, min / 60, min % 60};
                }
            }
        }
        return null;
    }

    /** 月齢（その日の日本時間の正午。国立天文台の暦と同じ決め方）。直前の朔からの日数 */
    public static double moonAge(int dayNo) {
        double t = dayNo - 9.0 / 24;                        // 日本時間の正午
        double n = Math.floor((t - 2451550.09766) / 29.530588861) + 1;
        double nm = moonPhase(n, 0);
        while (nm > t) { n--; nm = moonPhase(n, 0); }
        return t - nm;
    }

    // ───────── 干支・二十四節気・暦注 ─────────
    public static final String[] KAN = {"甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸"};
    public static final String[] SHI = {"子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥"};

    /** 日の干支の番号（0=甲子 … 59=癸亥） */
    public static int kanshi(int dayNo) { return ((dayNo + 49) % 60 + 60) % 60; }
    public static String kanshiName(int dayNo) { int k = kanshi(dayNo); return KAN[k % 10] + SHI[k % 12]; }

    /** 二十四節気の名前（太陽の黄経 0度=春分 から15度ごと） */
    public static final String[] SEKKI = {"春分", "清明", "穀雨", "立夏", "小満", "芒種", "夏至", "小暑", "大暑", "立秋", "処暑", "白露",
            "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至", "小寒", "大寒", "立春", "雨水", "啓蟄"};

    private static final Map<Integer, Double> SUN_END = new HashMap<>();
    /** その日の終わり（日本時間24時）の太陽の黄経 */
    static synchronized double sunEnd(int dayNo) {
        Double v = SUN_END.get(dayNo);
        if (v == null) { v = sunLongitude(dayNo + 0.5 - 9.0 / 24); SUN_END.put(dayNo, v); }
        return v;
    }

    /** この日に二十四節気が入るなら、その名前（入らなければ null） */
    public static String sekki(int dayNo) {
        double a = sunEnd(dayNo - 1), b = sunEnd(dayNo);
        int ia = (int) Math.floor(a / 15), ib = (int) Math.floor(b / 15);
        if (ia == ib) return null;
        return SEKKI[ib % 24];
    }

    /** 節月（節入りで区切る月）：1=正月（立春から）… 12=12月（小寒から） */
    public static int setsuMonth(int dayNo) {
        double l = sunEnd(dayNo);
        return (int) Math.floor(norm(l - 315) / 30) + 1;
    }

    /** 吉日（その日にあたるものを全部。天赦日・一粒万倍日・己巳の日／巳の日・寅の日・甲子の日） */
    public static java.util.List<String> kichijitsu(int dayNo) {
        java.util.List<String> out = new java.util.ArrayList<>();
        int k = kanshi(dayNo), shi = k % 12, sm = setsuMonth(dayNo);
        // 天赦日：春（立春〜）戊寅、夏（立夏〜）甲午、秋（立秋〜）戊申、冬（立冬〜）甲子（国立国会図書館「日本の暦」）
        int season = (sm - 1) / 3;
        int[] tensha = {14, 30, 44, 0};    // 戊寅=15番目, 甲午=31, 戊申=45, 甲子=1（0始まり）
        if (k == tensha[season]) out.add("天赦日");
        // 一粒万倍日：節月ごとの2つの十二支（同上）
        if (shi == MANBAI[sm - 1][0] || shi == MANBAI[sm - 1][1]) out.add("一粒万倍日");
        if (k == 5) out.add("己巳の日");          // 己巳＝6番目
        else if (shi == 5) out.add("巳の日");
        if (shi == 2) out.add("寅の日");
        if (k == 0) out.add("甲子の日");
        return out;
    }

    /** 凶日（不成就日・三隣亡） */
    public static java.util.List<String> kyojitsu(int dayNo) {
        java.util.List<String> out = new java.util.ArrayList<>();
        int[] lu = lunar(dayNo);
        int base = FUJOJU[(lu[0] - 1) % 6];
        if (lu[1] % 8 == base % 8 && lu[1] >= base) out.add("不成就日");
        int sm = setsuMonth(dayNo), shi = kanshi(dayNo) % 12;
        int[] sanrin = {11, 2, 6};             // 1・4・7・10月＝亥、2・5・8・11月＝寅、3・6・9・12月＝午
        if (shi == sanrin[(sm - 1) % 3]) out.add("三隣亡");
        return out;
    }

    /** 一粒万倍日：節月1〜12月ごとの十二支（子=0） */
    static final int[][] MANBAI = {{1, 6}, {9, 2}, {0, 3}, {3, 4}, {5, 6}, {9, 6}, {0, 7}, {3, 8}, {9, 6}, {9, 10}, {11, 0}, {3, 0}};
    /** 不成就日：旧暦の月（1・7月, 2・8月…）ごとの最初の日。そこから8日おき */
    static final int[] FUJOJU = {3, 2, 1, 4, 5, 6};

    // ───────── 太陽の視黄経 Meeus 25章（＋章動・光行差） ─────────
    /** 太陽の視黄経（度、0〜360）。jdUt は世界時のユリウス日 */
    public static double sunLongitude(double jdUt) {
        double[] y = fromJd(jdUt);
        double jde = jdUt + deltaT(y[0] + (y[1] - 0.5) / 12) / 86400.0;
        double T = (jde - 2451545.0) / 36525.0, t = T / 10;
        // 地球の日心黄経（VSOP87）＋180度＝太陽の地心黄経
        double lon = Math.toDegrees(Vsop87.sum(Vsop87.L, t)) + 180;
        double r = Vsop87.sum(Vsop87.R, t);
        lon += -0.09033 / 3600;                       // FK5 への補正
        double om = rad(125.04452 - 1934.136261 * T), ls = rad(280.4665 + 36000.7698 * T), lm = rad(218.3165 + 481267.8813 * T);
        lon += (-17.20 * Math.sin(om) - 1.32 * Math.sin(2 * ls) - 0.23 * Math.sin(2 * lm) + 0.21 * Math.sin(2 * om)) / 3600; // 章動
        lon += -20.4898 / r / 3600;                   // 光行差
        return norm(lon);
    }

    /** 太陽の視黄経が deg 度になる時刻（世界時のユリウス日）。guess の近くを探す */
    public static double sunAt(double deg, double guess) {
        double t = guess;
        for (int i = 0; i < 30; i++) {
            double d = norm(deg - sunLongitude(t) + 180) - 180;
            t += d * 365.2422 / 360.0;
            if (Math.abs(d) < 1e-7) break;
        }
        return t;
    }

    // ───────── 旧暦 ─────────
    /** 旧暦の1か月：始まりの日（日の番号）、月、閏月か */
    public static final class LunarMonth {
        public final int start; public int month; public boolean leap;
        LunarMonth(int start) { this.start = start; }
    }

    private static final Map<Integer, List<LunarMonth>> CACHE = new HashMap<>();

    /** 冬至の年 y（その年の12月の冬至）から翌年の冬至までにかかる旧暦の月の並び */
    static synchronized List<LunarMonth> monthsFromSolstice(int y) {
        List<LunarMonth> got = CACHE.get(y);
        if (got != null) return got;
        int ws1 = jstDayNo(sunAt(270, jd(y, 12, 21)));
        int ws2 = jstDayNo(sunAt(270, jd(y + 1, 12, 21)));
        // 冬至を含む月の始まり（冬至の日以前で最後の朔）から、次の冬至を含む月の始まりまで
        double k = Math.floor((y + 11.9 / 12.0 - 2000) * 12.3685) - 2;
        List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < 20; i++) starts.add(jstDayNo(newMoon(k + i)));
        int s1 = -1, s2 = -1;
        for (int i = 0; i + 1 < starts.size(); i++) {
            if (starts.get(i) <= ws1 && starts.get(i + 1) > ws1) s1 = i;
            if (starts.get(i) <= ws2 && starts.get(i + 1) > ws2) s2 = i;
        }
        List<LunarMonth> out = new ArrayList<>();
        int n = s2 - s1; // 12 か 13
        // 各月に中気があるか（月の始まり〜次の月の始まりの前日までに中気の日があるか）
        boolean[] hasChuki = new boolean[n + 1];
        for (int i = 0; i <= n; i++) {
            int a = starts.get(s1 + i), b = starts.get(s1 + i + 1);
            hasChuki[i] = chukiBetween(a, b);
        }
        int mo = 11; boolean leapUsed = false;
        for (int i = 0; i <= n; i++) {
            LunarMonth lm = new LunarMonth(starts.get(s1 + i));
            if (i == 0) { lm.month = 11; }
            else if (n == 13 && !leapUsed && !hasChuki[i]) { lm.month = mo; lm.leap = true; leapUsed = true; }
            else { mo = mo % 12 + 1; lm.month = mo; }
            out.add(lm);
        }
        CACHE.put(y, out);
        return out;
    }

    /** 日の番号 a 以上 b 未満に中気（太陽黄経が30度の倍数）があるか */
    static boolean chukiBetween(int a, int b) {
        // a の日の 0時（日本時間）と b の日の 0時の太陽黄経を比べる
        double la = sunLongitude(a - 0.5 - 9.0 / 24.0), lb = sunLongitude(b - 0.5 - 9.0 / 24.0);
        double fa = Math.floor(la / 30), fb = Math.floor(lb / 30);
        if (lb < la) fb += 12;
        return fb > fa;
    }

    /** 旧暦 {月, 日, 閏月なら1} */
    public static int[] lunar(int dayNo) {
        int y = ymd(dayNo)[0];
        for (int yy = y - 1; yy <= y; yy++) {
            List<LunarMonth> ms = monthsFromSolstice(yy);
            for (int i = 0; i + 1 < ms.size(); i++) {
                if (dayNo >= ms.get(i).start && dayNo < ms.get(i + 1).start)
                    return new int[]{ms.get(i).month, dayNo - ms.get(i).start + 1, ms.get(i).leap ? 1 : 0};
            }
        }
        throw new IllegalStateException("旧暦が決まらない: " + dayNo);
    }

    /** 六曜の番号（ROKUYO の添字） */
    public static int rokuyo(int dayNo) {
        int[] l = lunar(dayNo);
        return (l[0] + l[1]) % 6;
    }

    // ───────── 祝日 ─────────
    private static final Map<Integer, String> OFFICIAL = new HashMap<>();
    private static int officialLastYear = 0;

    /** 内閣府の一覧を読み込む（"YYYYMMDD,名前" の行）。アプリ同梱分と、取り込んだ新しい分 */
    public static synchronized void loadOfficial(Iterable<String> lines) {
        for (String l : lines) {
            String s = l.trim();
            if (s.length() < 10 || !Character.isDigit(s.charAt(0))) continue;
            int c = s.indexOf(',');
            if (c < 8) continue;
            int v = Integer.parseInt(s.substring(0, 8));
            int y = v / 10000, m = v / 100 % 100, d = v % 100;
            OFFICIAL.put(dayNo(y, m, d), s.substring(c + 1).trim());
            if (y > officialLastYear) officialLastYear = y;
        }
    }

    public static synchronized int officialLastYear() { return officialLastYear; }

    /** 読み込んだ一覧を全部捨てる（新しい表に入れ替える前に） */
    public static synchronized void clearOfficial() { OFFICIAL.clear(); officialLastYear = 0; }

    private static final Map<Integer, Map<Integer, String>> RULE_CACHE = new HashMap<>();

    /** 祝日の名前（祝日でなければ null） */
    public static synchronized String holiday(int dayNo) {
        int y = ymd(dayNo)[0];
        if (y <= officialLastYear) return OFFICIAL.get(dayNo);
        return ruleHolidays(y).get(dayNo);
    }

    /** 祝日法の決まり（2020年以降の形）で y 年の祝日を作る */
    public static synchronized Map<Integer, String> ruleHolidays(int y) {
        Map<Integer, String> got = RULE_CACHE.get(y);
        if (got != null) return got;
        Map<Integer, String> h = new HashMap<>();
        h.put(dayNo(y, 1, 1), "元日");
        h.put(nthMonday(y, 1, 2), "成人の日");
        h.put(dayNo(y, 2, 11), "建国記念の日");
        h.put(dayNo(y, 2, 23), "天皇誕生日");
        h.put(jstDayNo(sunAt(0, jd(y, 3, 20))), "春分の日");
        h.put(dayNo(y, 4, 29), "昭和の日");
        h.put(dayNo(y, 5, 3), "憲法記念日");
        h.put(dayNo(y, 5, 4), "みどりの日");
        h.put(dayNo(y, 5, 5), "こどもの日");
        h.put(nthMonday(y, 7, 3), "海の日");
        h.put(dayNo(y, 8, 11), "山の日");
        h.put(nthMonday(y, 9, 3), "敬老の日");
        h.put(jstDayNo(sunAt(180, jd(y, 9, 22))), "秋分の日");
        h.put(nthMonday(y, 10, 2), "スポーツの日");
        h.put(dayNo(y, 11, 3), "文化の日");
        h.put(dayNo(y, 11, 23), "勤労感謝の日");
        // 国民の休日：前の日と次の日が祝日で、その日が祝日でない日（日曜は除く）
        int first = dayNo(y, 1, 1), last = dayNo(y, 12, 31);
        List<Integer> sandwich = new ArrayList<>();
        for (int d = first + 1; d < last; d++)
            if (!h.containsKey(d) && h.containsKey(d - 1) && h.containsKey(d + 1) && weekday(d) != 0) sandwich.add(d);
        for (int d : sandwich) h.put(d, "休日");
        // 振替休日：日曜の祝日 → その後の最初の祝日でない日
        List<Integer> sundays = new ArrayList<>();
        for (int d : h.keySet()) if (weekday(d) == 0) sundays.add(d);
        for (int d : sundays) {
            int e = d + 1;
            while (h.containsKey(e)) e++;
            h.put(e, "休日");
        }
        RULE_CACHE.put(y, h);
        return h;
    }

    static int nthMonday(int y, int m, int n) {
        int d1 = dayNo(y, m, 1);
        int w = weekday(d1);
        int firstMon = d1 + ((1 - w + 7) % 7);
        return firstMon + 7 * (n - 1);
    }

    // ───────── 小物 ─────────
    static double rad(double deg) { return Math.toRadians(norm(deg)); }
    static double norm(double deg) { double x = deg % 360; return x < 0 ? x + 360 : x; }
}
