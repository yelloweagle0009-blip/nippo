import jp.nippo.koyomi.Kotoba;
import jp.nippo.koyomi.Koyomi;
import jp.nippo.koyomi.Theme;
import java.util.HashSet;
import java.util.Set;

/** お守りことばの言葉のデータを、パソコンの Java で確かめる（アプリと同じ Kotoba.java を使う） */
public class KotobaCheck {
    static int ng = 0;
    static void ng(String s) { System.out.println("!!!! だめ：" + s); ng++; }
    public static void main(String[] a) {
        int n = Kotoba.count();
        System.out.println("言葉の数：" + n);
        if (n < 1095) ng("言葉が3年分（1,095本）に足りない：" + n);
        // 3年（1,095日）のどこから数えても、同じ言葉が出ない
        int d0 = Koyomi.dayNo(2026, 12, 21);
        for (int start : new int[]{d0 - 400, d0, d0 + 700}) {
            Set<String> seen = new HashSet<>();
            for (int k = 0; k < 1095; k++) {
                Kotoba.Word w = Kotoba.morning(start + k, false);
                if (!seen.add(w.line)) { ng("3年のうちに同じ言葉が2回出る：" + w.line); break; }
            }
        }
        // どの言葉にも、言葉・名前・出典・訳し方・URL がそろっている。続けて同じ人にならない
        String prev = null;
        for (int i = 0; i < n; i++) {
            Kotoba.Word w = Kotoba.byId("k:" + i);
            if (w == null) { ng("k:" + i + " が読めない"); continue; }
            if (w.line.isEmpty() || !w.credit.startsWith("― ") || w.source.isEmpty() || w.note.isEmpty() || !w.url.startsWith("https://"))
                ng("足りない項目がある：k:" + i + " " + w.line);
            String who = w.credit.split("『")[0].split("（")[0];
            if (who.equals(prev)) ng("同じ人が2日続く：k:" + i + " " + w.credit);
            prev = who;
        }
        // 前の版の id は null（お気に入りの一覧で飛ばす）
        if (Kotoba.byId("q:3") != null || Kotoba.byId("mon:1") != null) ng("前の版の id が読めてしまう");
        if (!Kotoba.morning(d0, false).line.startsWith("毎朝が、")) ng("2026/12/21 の言葉がソローになっていない");
        System.out.println(ng == 0 ? "言葉のデータ：合格" : "言葉のデータ：だめ " + ng + " 件");
        // 色：9色すべて名前がちがい、日曜の赤（#D32F2F）・土曜の青（#1976D2）とは別の色。白い字が読める濃さ
        java.util.HashSet<String> names = new java.util.HashSet<>();
        for (Theme t : Theme.ALL) {
            if (!names.add(t.name)) ng("色の名前が重なっている：" + t.name);
            if ((t.primary & 0xFFFFFF) == 0xD32F2F || (t.primary & 0xFFFFFF) == 0x1976D2) ng("色が日曜・土曜の色と同じ：" + t.name);
            if (contrast(t.primary, 0xFFFFFFFF) < 3.0) ng("帯の色が薄くて白い字が読みにくい：" + t.name + " " + String.format("%.2f", contrast(t.primary, 0xFFFFFFFF)));
            if (contrast(t.accent, t.light) < 4.5) ng("言葉の字の色が下の欄の地で読みにくい：" + t.name);
        }
        if (Theme.ALL.length != 9 || Theme.DAILY != 9) ng("色の数が9でない");
        if (Theme.of(-1, 0) != Theme.ALL[0] || Theme.of(99, 0) != Theme.ALL[0]) ng("おかしな番号でラベンダーにならない");
        java.util.HashSet<Theme> seen = new java.util.HashSet<>();
        for (int d = d0; d < d0 + 9; d++) seen.add(Theme.of(Theme.DAILY, d));
        if (seen.size() != 9) ng("日替わりで9日のうちに9色が出ない");
        if (!"日替わり".equals(Theme.label(Theme.DAILY)) || !"空".equals(Theme.label(4))) ng("色の名前の表示がおかしい");
        System.out.println("色の試験：9色・日替わり 確かめた");
        System.exit(ng == 0 ? 0 : 1);
    }
    static double lum(int c) {
        double[] v = {(c >> 16) & 255, (c >> 8) & 255, c & 255};
        for (int k = 0; k < 3; k++) { double x = v[k] / 255; v[k] = x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4); }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }
    static double contrast(int a, int b) { double x = lum(a), y = lum(b); return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05); }
}
