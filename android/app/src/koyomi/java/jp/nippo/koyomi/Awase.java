package jp.nippo.koyomi;

/**
 * 「ズバリ×あなた」：その日の暦（ズバリ）と、自分の四柱推命の星（通変星・運勢）を組み合わせた、このアプリ独自の占い。
 * 材料の出典：
 *  ・暦の吉凶 … 国立国会図書館「日本の暦」など（Zubari の説明どおり）
 *  ・通変星の5つのまとまり … Master Sean Chan「The Ten Gods in BaZi」の分類
 *      印＝支え・健康・学び・守り／比劫＝自分・仲間・意志／食傷＝表現・才能・自由／財＝成果・実行・お金／官殺＝規律・責任・プレッシャー
 * 組み合わせ方（このアプリが決めたもの。どの本にも書かれていない独自の決まり）：
 *  ・暦の点：控えめな日 0／ふつう 1／よい 2／とてもよい 3（ズバリの色分けと同じ）。八専の日は 1 引く（0 より下にはしない）
 *  ・あなたの点：運勢 平 0／吉 1／大吉 2
 *  ・合わせた点（0〜5）＋1 を星の数にする（最大 5）
 *  ・ひとことは「暦が始めごとに向くか・控えめか・ふつうか」×「その日の星のまとまり」の 15 通り
 */
public final class Awase {
    private Awase() {}

    /** 通変星（Shichu.TSUHEN の番号）の、5つのまとまり */
    public static final String[] GROUP = {"自分・仲間", "表現・楽しみ", "仕事・お金", "責任・役目", "学び・支え"};

    /** [暦の向き 0=始めごとに向く 1=控えめ 2=ふつう][まとまり] */
    static final String[][] ADVICE = {
            {"仲間と一緒に、新しいことを始めるのに向く日",
             "企画・趣味・発信など、自分を表現することを始めるのに向く日",
             "仕事やお金のことを動かし始めるのに向く日",
             "責任ある役目や、新しい担当を引き受けるのに向く日",
             "勉強・資格・習いごとを始めるのに向く日"},
            {"人と張り合うより、自分のペースを守る日",
             "思いつきはメモにとどめて、形にするのは別の日に",
             "お金や契約の新しい動きは控えて、今あるものを整える日",
             "新しい役目は引き受けず、今の務めをきちんとこなす日",
             "新しく始めるより、これまでの復習や体を休めるのに向く日"},
            {"自分の考えをはっきり持って動くとよい日",
             "楽しみや表現に時間を使うとよい日",
             "目の前の仕事やお金のことを、着実に進める日",
             "決まりや約束を守ることが、評価につながる日",
             "人の助けや学びを、素直に受け取るとよい日"}};

    public static final class Result {
        public int stars;        // 1〜5
        public int group;        // GROUP の番号
        public int trend;        // 0=始めごとに向く 1=控えめ 2=ふつう
        public String advice;
        public int[] daily;      // Shichu.daily の結果
        public Shichu.Judge judge; // 5段階の判定（2026-12-13）
    }

    public static Result of(Shichu.Chart c, int dayNo) {
        Zubari.Result z = Zubari.of(dayNo);
        Result r = new Result();
        r.daily = Shichu.daily(c, dayNo);
        r.group = r.daily[0] / 2;
        boolean hold = z.tone < 0 || (z.hassen && z.tone <= 0);   // 八専は、ほかに吉日の無い日だけ「控えめ」に数える
        boolean start = !hold && z.tone >= 1 && (z.headline.contains("天赦日") || z.headline.contains("一粒万倍日") || z.headline.contains("大安"));
        r.trend = start ? 0 : hold ? 1 : 2;
        int koyomiPt = Math.max(0, z.tone + 1) - (z.hassen && z.tone >= 0 ? 1 : 0);
        r.judge = Shichu.judge(c, dayNo);
        r.stars = Math.min(5, Math.max(1, Math.max(0, koyomiPt) + r.judge.score + 1));
        r.advice = ADVICE[r.trend][r.group];
        return r;
    }

    public static String stars(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 5; i++) b.append(i < n ? "★" : "☆");
        return b.toString();
    }

    /** ダイアログに出す説明文（向いていること・避けたいことは呼ぶ側で足す） */
    public static String text(Shichu.Chart c, int dayNo) {
        Zubari.Result z = Zubari.of(dayNo);
        Result r = of(c, dayNo);
        int ts = r.daily[0];
        return "【ズバリ×あなた　" + stars(r.stars) + "】\n"
                + r.advice + "\n\n"
                + "・暦：" + z.headline + (z.hassen ? "。八専の日" + (r.trend == 1 && z.tone >= 0 ? "なので、控えめの側に数えています" : "") : "") + "\n"
                + "・あなたの星：" + Shichu.TSUHEN[ts] + "（" + Shichu.TSUHEN_MEAN[ts] + "）＝「" + GROUP[r.group] + "」の日\n"
                + "・あなたの運勢：" + r.judge.level() + "（" + Shichu.LEVEL_TIP[r.judge.score + 2] + "）\n"
                + "　理由：" + android.text.TextUtils.join("／", r.judge.reasons) + "\n";
    }

    public static final String METHOD = "ズバリ×あなたは、暦の吉凶（国立国会図書館「日本の暦」など）と、四柱推命の星のまとまり"
            + "（Master Sean Chan の十神の分類）を、このアプリが独自に組み合わせたものです。"
            + "星の数＝暦の点（控えめ0・ふつう1・よい2・とてもよい3、八専の日は1引く）＋運勢の点（平0・吉1・大吉2）＋1（最大5）。楽しむための目安です。";
}
