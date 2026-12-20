import jp.nippo.koyomi.Kotoba;
import jp.nippo.koyomi.Koyomi;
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
        System.exit(ng == 0 ? 0 : 1);
    }
}
