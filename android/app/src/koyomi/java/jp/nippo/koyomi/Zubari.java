package jp.nippo.koyomi;

import java.util.ArrayList;
import java.util.List;

/**
 * 「ズバリ今日はこんな日」：六曜・吉日・凶日をまとめて、ひとことと「向いていること／避けたいこと」にする。
 * それぞれの意味は 国立国会図書館「日本の暦」（六曜・天赦日・一粒万倍日・不成就日・三隣亡・甲子）と
 * ベストカレンダー（寅の日・巳の日・己巳の日、吉日と不成就日が重なるとき）の説明による。
 * 八専・十方暮・天一天上・大犯土・小犯土は 国立国会図書館「日本の暦」吉凶を表す言葉④その他 の定義（日の六十干支の範囲）による。
 * 決め方の順番：天赦日 → 吉日と不成就日の重なり → 大安＋一粒万倍日 → 不成就日 → 大安 → 一粒万倍日 → 金運の日 → 六曜。
 */
public final class Zubari {
    private Zubari() {}

    public static final class Result {
        public String headline;
        /** ウィジェット用の短い言い方（8字まで） */
        public String shortText;
        /** 0=ふつう 1=よい 2=とてもよい -1=控えめに（色分け用） */
        public int tone;
        public final List<String> good = new ArrayList<>();
        public final List<String> avoid = new ArrayList<>();
        /** 八専の日か（ズバリ×あなたで「控えめ」の側に数える） */
        public boolean hassen;
    }

    public static Result of(int dayNo) {
        Result r = new Result();
        int rk = Koyomi.rokuyo(dayNo);
        List<String> ki = Koyomi.kichijitsu(dayNo), ky = Koyomi.kyojitsu(dayNo);
        boolean tensha = ki.contains("天赦日"), manbai = ki.contains("一粒万倍日"), tora = ki.contains("寅の日");
        boolean mi = ki.contains("巳の日"), tsuchinotomi = ki.contains("己巳の日"), kasshi = ki.contains("甲子の日");
        boolean fujo = ky.contains("不成就日"), sanrin = ky.contains("三隣亡");
        boolean taian = rk == 0;
        // 六十干支の番号（1=甲子 … 60=癸亥）で決まる選日
        int n = Koyomi.kanshi(dayNo) + 1;
        boolean hassen = n >= 49 && n <= 60 && !(n == 50 || n == 53 || n == 55 || n == 59);   // 壬子〜癸亥の12日から間日（2・5・7・11日目）を除く
        boolean jippo = n >= 21 && n <= 30;      // 十方暮：甲申〜癸巳
        boolean tenichi = n >= 30 && n <= 45;    // 天一天上：癸巳〜戊申
        boolean ootsuchi = n >= 7 && n <= 13;    // 大犯土：庚午〜丙子（次の丁丑は間日）
        boolean kotsuchi = n >= 15 && n <= 21;   // 小犯土：戊寅〜甲申
        r.hassen = hassen;

        if (tensha && !fujo) { r.headline = manbai ? "最強の開運日（天赦日＋一粒万倍日）" : "最上の吉日（天赦日）"; r.shortText = manbai ? "最強の開運日" : "最上の吉日"; r.tone = 2; }
        else if (fujo && (tensha || manbai || taian)) { r.headline = "吉と凶が重なる日（不成就日）"; r.shortText = "吉と凶が重なる"; r.tone = 0; }
        else if (manbai && taian) { r.headline = "始めごとに最高の日（大安＋一粒万倍日）"; r.shortText = "始めごとに最高"; r.tone = 2; }
        else if (fujo) { r.headline = "始めごとは控えめにする日（不成就日）"; r.shortText = "始めごと控えめ"; r.tone = -1; }
        else if (taian) { r.headline = "何をするにもよい日（大安）"; r.shortText = "何をするにも吉"; r.tone = 1; }
        else if (manbai) { r.headline = "新しく始めるのによい日（一粒万倍日）"; r.shortText = "始めるのに吉"; r.tone = 1; }
        else if (tsuchinotomi || mi || tora) { r.headline = "お金のことによい日（" + (tsuchinotomi ? "己巳の日" : mi ? "巳の日" : "寅の日") + "）"; r.shortText = "お金のことに吉"; r.tone = 1; }
        else {
            switch (rk) {
                case 5: r.headline = "静かに過ごす日（仏滅）"; r.shortText = "静かに過ごす"; r.tone = -1; break;
                case 1: r.headline = "お昼に動く日（赤口：正午だけ吉）"; r.shortText = "正午だけ吉"; r.tone = -1; break;
                case 2: r.headline = "午前中が勝負の日（先勝）"; r.shortText = "午前中が勝負"; r.tone = 0; break;
                case 4: r.headline = "午後から動く日（先負）"; r.shortText = "午後から動く"; r.tone = 0; break;
                default: r.headline = "祝い事によい日（友引）"; r.shortText = "祝い事に吉"; r.tone = 0; break;
            }
        }

        // 向いていること
        if (tensha) r.good.add("結婚・入籍・開業・引っ越しなど、何を始めるにもよい（天赦日）");
        if (manbai) r.good.add("仕事始め・開店・財布の使い始め・種まきなど「始める」こと（一粒万倍日）");
        if (tora) r.good.add("財布の使い始め・旅行（寅の日：出ていったものが戻る）");
        if (tsuchinotomi) r.good.add("弁財天へのお参り・金運や芸事（己巳の日：巳の日の中でも特別）");
        else if (mi) r.good.add("弁財天へのお参り・金運や芸事（巳の日）");
        if (kasshi) r.good.add("物事の始まり・大黒天へのお参り（甲子の日）");
        if (tenichi) r.good.add("どの方角へ出かけてもよい（天一天上）");
        switch (rk) {
            case 0: r.good.add("婚礼など、万事によい（大安）"); break;
            case 3: r.good.add("祝い事（友引）。朝と夕が吉"); break;
            case 2: r.good.add("急ぎの用事は午前中に（先勝）"); break;
            case 4: r.good.add("大事な用事は午後に（先負）"); break;
            case 1: r.good.add("用事は正午（11時〜13時）に（赤口）"); break;
            default: r.good.add("葬式・法事はかまわない（仏滅）"); break;
        }
        // 避けたいこと
        if (fujo) r.avoid.add("結婚・引っ越し・開業・契約など、新しく始めること（不成就日）"
                + ((tensha || manbai || taian) ? "。重なると吉日の良さが半減する（打ち消される）とされるので、大事な始まりは別の日に" : ""));
        if (manbai) r.avoid.add("借金・人から物を借りること（一粒万倍日：増えてしまう）");
        if (tora) r.avoid.add("結婚は「出戻り」に通じるとして避ける考え方もある（寅の日）");
        if (sanrin) r.avoid.add("棟上げ・着工など建築のこと（三隣亡）");
        if (hassen) r.avoid.add("物事が片寄りやすいとされる日。針・灸や柱を立てること（八専）");
        if (jippo) r.avoid.add("結婚・相談ごと（十方暮）");
        if (tenichi) r.avoid.add("結婚（天一天上）");
        if (ootsuchi || kotsuchi) r.avoid.add("穴掘り・井戸掘り・墓づくり・種まきなど土をいじること（" + (ootsuchi ? "大犯土" : "小犯土") + "）");
        switch (rk) {
            case 5: r.avoid.add("祝い事（仏滅）"); break;
            case 1: r.avoid.add("祝い事・火の元と刃物に注意（赤口）"); break;
            case 3: r.avoid.add("葬式などの凶事（友引）"); break;
            case 2: r.avoid.add("午後の急ぎごと（先勝）"); break;
            case 4: r.avoid.add("午前中の勝負ごと（先負）"); break;
            default: break;
        }
        return r;
    }
}
