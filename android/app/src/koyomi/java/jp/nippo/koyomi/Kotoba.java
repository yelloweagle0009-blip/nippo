package jp.nippo.koyomi;

import java.util.ArrayList;
import java.util.List;

/**
 * お守りことば：毎日の言葉と、年中行事。
 *
 * 毎日の言葉は、偉人・哲学者・古典の言葉を、今の人に分かる言葉に訳したもの（1,101本）。
 *  ・著作権が切れた人（1967年末までに亡くなった人）の言葉だけ。訳も、原文か著作権の切れた訳から自分たちで訳した。
 *  ・どの言葉も、原典の本文に字句があることを確かめてある（kotoba プロジェクトの q_*.py と照合の記録）。
 *  ・1日1本。並び順は KotobaData のとおりで、1,101日（3年と少し）同じ言葉は出ない。
 *
 * この組は Android の部品を使わないので、パソコンの上でも試験できる。
 */
public final class Kotoba {
    private Kotoba() {}

    /** 並び順の0番目にあたる日（2026年12月21日） */
    static final int START = Koyomi.dayNo(2026, 12, 21);

    /** 1つの言葉。line＝今の言葉、credit＝「― 名前『作品』」、source＝出典の場所、note＝訳し方、url＝原典の本文 */
    public static final class Word {
        public final String id, line, credit, source, note, url;
        /** 以前の版との互換のため（問いかけは使わなくなった。いつも空） */
        public final String ask = "";
        Word(String id, String line, String credit, String source, String note, String url) {
            this.id = id; this.line = line; this.credit = credit; this.source = source; this.note = note; this.url = url;
        }
        public boolean isQuote() { return true; }
        public String credit() { return credit; }
        /** 共有するときの文 */
        public String shareText() { return "「" + line + "」\n" + credit + "\n\n#お守りことば"; }
        /** くわしく見る画面の出典の説明 */
        public String sourceText() { return "出典：" + source + "\n" + note + "\n" + url; }
    }

    private static String[][] all;
    /** データを1度だけ読む */
    static synchronized String[][] all() {
        if (all != null) return all;
        java.util.List<String[]> list = new ArrayList<>();
        for (String c : KotobaData.CHUNKS)
            for (String line : c.split("\n")) {
                if (line.isEmpty()) continue;
                String[] f = line.split("\t", -1);
                if (f.length != 5) throw new IllegalStateException("言葉のデータが壊れています：" + line);
                list.add(f);
            }
        all = list.toArray(new String[0][]);
        return all;
    }

    static Word make(int i) {
        String[] f = all()[i];
        return new Word("k:" + i, f[0], f[1], f[2], f[3], KotobaData.URLS[Integer.parseInt(f[4])]);
    }

    /** その日の言葉の番号 */
    public static int indexOf(int d) { return Math.floorMod(d - START, all().length); }

    /** その日の言葉（off＝休みの日。今は休みの日も同じ言葉） */
    public static Word morning(int d, boolean off) { return make(indexOf(d)); }

    /** id から言葉を探す（お気に入りの一覧で使う）。古い版の id や見つからないときは null */
    public static Word byId(String id) {
        if (id == null || !id.startsWith("k:")) return null;
        try {
            int i = Integer.parseInt(id.substring(2));
            return i >= 0 && i < all().length ? make(i) : null;
        } catch (RuntimeException e) { return null; }
    }

    /** 言葉の数 */
    public static int count() { return all().length; }

    // ───────── 年中行事（占いや縁起ではなく、カレンダーとしての行事の日） ─────────
    /** その日の年中行事（祝日・二十四節気は別。なければ空） */
    public static List<String> events(int d) {
        List<String> out = new ArrayList<>();
        int[] ymd = Koyomi.ymd(d);
        int m = ymd[1], day = ymd[2], wd = Koyomi.weekday(d);
        // 日付で決まる行事
        if (m == 1 && day == 7) out.add("七草");
        if (m == 1 && day == 11) out.add("鏡開き");
        if (m == 2 && day == 14) out.add("バレンタインデー");
        if (m == 3 && day == 3) out.add("ひな祭り");
        if (m == 3 && day == 14) out.add("ホワイトデー");
        if (m == 7 && day == 7) out.add("七夕");
        if (m == 8 && day == 13) out.add("お盆入り");
        if (m == 8 && day == 16) out.add("お盆明け");
        if (m == 10 && day == 31) out.add("ハロウィン");
        if (m == 11 && day == 15) out.add("七五三");
        if (m == 12 && day == 24) out.add("クリスマスイブ");
        if (m == 12 && day == 25) out.add("クリスマス");
        if (m == 12 && day == 31) out.add("大晦日");
        // 曜日で決まる行事
        if (m == 5 && wd == 0 && day >= 8 && day <= 14) out.add("母の日");
        if (m == 6 && wd == 0 && day >= 15 && day <= 21) out.add("父の日");
        // 太陽の位置で決まる行事（雑節）
        if ("立春".equals(Koyomi.sekki(d + 1))) out.add("節分");
        if ("立春".equals(Koyomi.sekki(d - 87))) out.add("八十八夜");
        String b3 = Koyomi.sekki(d + 3), a3 = Koyomi.sekki(d - 3);
        if ("春分".equals(b3) || "秋分".equals(b3)) out.add("彼岸入り");
        if ("春分".equals(a3) || "秋分".equals(a3)) out.add("彼岸明け");
        // 夏の土用（太陽が117度から135度＝立秋の前日まで）の丑の日
        double l = Koyomi.sunEnd(d);
        if (l >= 117 && l < 135 && Math.floorMod(Koyomi.kanshi(d), 12) == 1) out.add("土用の丑の日");
        return out;
    }

    /** カレンダーの升に出す短い名前（升が狭いので、長い行事名は縮める） */
    public static String shortName(String ev) {
        switch (ev) {
            case "クリスマスイブ": return "イブ";
            case "バレンタインデー": return "バレンタイン";
            case "土用の丑の日": return "土用丑";
            default: return ev;
        }
    }

    /** 「今日は何の日？」を調べる Google 検索の言葉（例：12月20日 何の日） */
    public static String searchWords(int d) {
        int[] ymd = Koyomi.ymd(d);
        return ymd[1] + "月" + ymd[2] + "日 何の日";
    }
}
