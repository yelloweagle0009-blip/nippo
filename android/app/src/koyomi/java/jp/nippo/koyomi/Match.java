package jp.nippo.koyomi;

import java.util.Map;

/**
 * どの占いが自分に合うか：その日の体感（○＝+1 △＝0 ×＝−1）と、占いごとの判定（良い＝+1 ふつう＝0 悪い＝−1）がどれだけ一致したか。
 * 占いは科学的に当たると確かめられたものではない（例：1985年の Nature の占星術の二重盲検の試験では偶然と同じだった）ので、
 * 「当たる」と言い張らずに、自分の記録で確かめる。偶然でも一致する割合（両方の出やすさから計算）と比べて、それより上か下かを出す。
 */
public final class Match {
    private Match() {}

    public static final String[] NAME = {
            "四柱推命（あなたの命式）",
            "暦の吉凶（天赦日・一粒万倍日・不成就日など）",
            "六曜だけ（大安・仏滅・赤口）",
            "毎日「ふつう」（比べるための基準）"};
    /** 判定に要る記録の日数（これより少ないうちは、どれが合うかを言わない） */
    public static final int MIN_DAYS = 30;

    /** 占い m のその日の判定（+1・0・−1）。命式が無くて出せなければ null */
    public static Integer verdict(int m, int dayNo, Shichu.Chart c) {
        switch (m) {
            case 0: {
                if (c == null) return null;
                int s = Shichu.judge(c, dayNo).score;
                return s >= 1 ? 1 : s <= -1 ? -1 : 0;
            }
            case 1: {
                int t = Zubari.of(dayNo).tone;
                return t >= 1 ? 1 : t <= -1 ? -1 : 0;
            }
            case 2: {
                int r = Koyomi.rokuyo(dayNo);           // 0=大安 1=赤口 … 5=仏滅
                return r == 0 ? 1 : (r == 5 || r == 1) ? -1 : 0;
            }
            default: return 0;
        }
    }

    public static final class Stat {
        public int n, hit;
        public double rate, chance;   // 一致した割合・偶然でも一致する割合（0〜1）
        public double edge() { return rate - chance; }
    }

    /** 体感の記録 feels（日 → +1/0/−1）について、占い m の成績 */
    public static Stat stat(int m, Map<Integer, Integer> feels, Shichu.Chart c) {
        Stat s = new Stat();
        int[] fv = new int[3], mv = new int[3];
        for (Map.Entry<Integer, Integer> e : feels.entrySet()) {
            Integer v = verdict(m, e.getKey(), c);
            if (v == null) continue;
            int f = e.getValue();
            s.n++;
            if (v == f) s.hit++;
            fv[f + 1]++; mv[v + 1]++;
        }
        if (s.n > 0) {
            s.rate = (double) s.hit / s.n;
            for (int i = 0; i < 3; i++) s.chance += ((double) fv[i] / s.n) * ((double) mv[i] / s.n);
        }
        return s;
    }

    public static String mark(Integer v) { return v == null ? "－" : v > 0 ? "良" : v < 0 ? "悪" : "並"; }
    public static String feelMark(int f) { return f > 0 ? "○" : f < 0 ? "×" : "△"; }
}
