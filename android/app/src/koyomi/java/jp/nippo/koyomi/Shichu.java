package jp.nippo.koyomi;

/**
 * 四柱推命（年・月・日・時の干支＝命式）と、その日の運勢。Android に依存しない計算だけ。
 * 決め方：年は立春、月は二十四節気の「節」で区切る（太陽の黄経で計算）。日は六十干支。
 * 月の天干は年の天干から（五虎遁）、時の天干は日の天干から（五鼠遁）。
 * 通変星：日干と相手の五行が「生じる／同じ／生じられる／剋す／剋される」かと、陰陽が同じか違うかで決める。
 * 五行の量：表に出ている天干は1点、地支は蔵干（本気・中気・余気）に 0.6/0.3/0.1（2つなら 0.7/0.3）で分ける。
 * 日主の強弱（扶抑法）：日主を生じる五行（印）と同じ五行（比劫）の合計が全体の半分より少なければ「弱い」。
 *   弱い → 吉は印・比劫の五行、強い → 吉は食傷・財・官の五行。
 */
public final class Shichu {
    private Shichu() {}

    /** 五行：0=木 1=火 2=土 3=金 4=水 */
    public static final String[] GOGYO = {"木", "火", "土", "金", "水"};
    /** 十干の五行と陰陽（甲=陽の木…） */
    static int stemElem(int s) { return s / 2; }
    static boolean stemYang(int s) { return s % 2 == 0; }
    /** 十二支の本気の五行 */
    static final int[] BRANCH_ELEM = {4, 2, 0, 0, 2, 1, 1, 2, 3, 3, 2, 4};
    /** 蔵干（本気・中気・余気の順。十干の番号） */
    static final int[][] ZOKAN = {
            {9}, {5, 9, 7}, {0, 2, 4}, {1}, {4, 1, 9}, {2, 6, 4},
            {3, 5}, {5, 3, 1}, {6, 8, 4}, {7}, {4, 7, 3}, {8, 0}};

    public static final String[] TSUHEN = {"比肩", "劫財", "食神", "傷官", "偏財", "正財", "偏官", "正官", "偏印", "印綬"};
    /** 通変星のひとこと（Master Sean Chan「八字の十神」の分類をもとに短く） */
    public static final String[] TSUHEN_MEAN = {
            "自分の力・仲間・自信", "競争・張り合い・強い意志", "楽しみ・表現・食", "鋭さ・機転・反発",
            "思わぬ動き・商才・攻め", "堅実な稼ぎ・勤勉・倹約", "強いプレッシャー・激しい動き", "規律・責任・評価",
            "ひらめき・型破りな知恵", "学び・支え・守り"};

    /** 日干 me から見た天干 other の通変星（TSUHEN の番号） */
    public static int tsuhen(int me, int other) {
        int a = stemElem(me), b = stemElem(other);
        int rel = ((b - a) % 5 + 5) % 5;        // 0=同じ 1=自分が生じる 2=自分が剋す 3=自分を剋す 4=自分を生じる
        int base = new int[]{0, 2, 4, 6, 8}[rel];
        boolean same = stemYang(me) == stemYang(other);
        return base + (same ? 0 : 1);
    }

    /** 命式 */
    public static final class Chart {
        public int year, month, day, hour = -1; // 六十干支の番号（時が分からなければ -1）
        public double[] gogyo = new double[5];
        public double support, total;
        public boolean weak;
        public boolean[] good = new boolean[5];
        public int me() { return day % 10; }
    }

    static String kanshi(int k) { return Koyomi.KAN[k % 10] + Koyomi.SHI[k % 12]; }

    /**
     * 命式を作る。h が負なら時柱なし。日本時間（日本標準時）で入れる。
     * 1日の始まりは前日の23時とする（有力な説。23時台に生まれた人は次の日の日柱・子の刻になる）。
     */
    public static Chart chart(int y, int mo, int d, int h, int mi) {
        Chart c = new Chart();
        int dayNo = Koyomi.dayNo(y, mo, d);
        double hh = h < 0 ? 12 : h + mi / 60.0;
        double jdUt = dayNo - 0.5 + (hh - 9) / 24.0;          // 世界時のユリウス日
        double lon = Koyomi.sunLongitude(jdUt);
        // 年：立春（黄経315度）より前なら前の年
        int yy = y;
        if (mo <= 2 && lon >= 270 && lon < 315) yy = y - 1;   // 冬至〜立春の前（1月・2月初め）は前の年
        c.year = ((yy - 4) % 60 + 60) % 60;
        // 月：節月（寅月=1 … 丑月=12）
        int sm = (int) Math.floor(Koyomi.norm(lon - 315) / 30) + 1;
        int branch = (sm + 1) % 12;                           // 寅=2
        int startStem = new int[]{2, 4, 6, 8, 0}[(c.year % 10) % 5]; // 甲己→丙寅、乙庚→戊寅…
        int stem = (startStem + sm - 1) % 10;
        c.month = idx(stem, branch);
        c.day = Koyomi.kanshi(h >= 23 ? dayNo + 1 : dayNo);
        if (h >= 0) {
            int hb = ((h + 1) / 2) % 12;
            int hs0 = new int[]{0, 2, 4, 6, 8}[(c.day % 10) % 5];  // 甲己→甲子、乙庚→丙子、丙辛→戊子、丁壬→庚子、戊癸→壬子
            c.hour = idx((hs0 + hb) % 10, hb);
        }
        // 五行の量
        int[] pillars = h >= 0 ? new int[]{c.year, c.month, c.day, c.hour} : new int[]{c.year, c.month, c.day};
        for (int p : pillars) {
            c.gogyo[stemElem(p % 10)] += 1;
            int[] z = ZOKAN[p % 12];
            double[] w = z.length == 3 ? new double[]{0.6, 0.3, 0.1} : z.length == 2 ? new double[]{0.7, 0.3} : new double[]{1.0};
            for (int i = 0; i < z.length; i++) c.gogyo[stemElem(z[i])] += w[i];
        }
        int me = stemElem(c.me());
        int mother = (me + 4) % 5;
        c.total = 0;
        for (double g : c.gogyo) c.total += g;
        c.support = c.gogyo[me] + c.gogyo[mother];
        c.weak = c.support < c.total / 2;
        for (int e = 0; e < 5; e++) {
            boolean sup = e == me || e == mother;
            c.good[e] = c.weak == sup;
        }
        return c;
    }

    /** 天干と地支から六十干支の番号 */
    static int idx(int stem, int branch) {
        for (int k = 0; k < 60; k++) if (k % 10 == stem && k % 12 == branch) return k;
        throw new IllegalArgumentException();
    }

    /** その日の運勢：{通変星, 評価(2=大吉 1=吉 0=平), 天干の五行, 地支の五行} */
    public static int[] daily(Chart c, int dayNo) {
        int k = Koyomi.kanshi(dayNo);
        int ts = tsuhen(c.me(), k % 10);
        int es = stemElem(k % 10), eb = BRANCH_ELEM[k % 12];
        int score = (c.good[es] ? 1 : 0) + (c.good[eb] ? 1 : 0);
        return new int[]{ts, score, es, eb};
    }

    public static final String[] MARK = {"平", "吉", "大吉"};

    // ───────── その日の判定（5段階）2026-12-13 ─────────
    // 前の「大吉・吉・平」の3段階は、凶の日が出ず、命式とその日の干支のぶつかり合いも見ていなかった（ハジメさん「当たってる感0」）。
    // 点 ＝ 天干の五行（あなたに吉 +1／負担 −1）＋ 地支の五行（同じ）
    //     ＋ 冲（生まれの日の支・月の支と、その日の支が向かい合う）それぞれ −1
    //     ＋ 刑（生まれの日の支と、その日の支が刑の組み合わせ）−1
    // 冲と刑の組み合わせと意味は 3rd-in pedia「四柱推命」による：
    //   沖「子-午、卯-酉、寅-申、巳-亥、辰-戌、丑-未は、不幸を招く組み合わせ」
    //   刑「子刑卯、丑刑戌、戌刑未、寅刑巳、巳刑申、辰刑辰、酉刑酉、午刑午は大凶の組み合わせ」（このアプリでは向きを問わず数える）
    public static final String[] LEVEL = {"凶", "注意", "平", "吉", "大吉"};   // 添字 = 点 + 2（−2〜+2）
    /** 刑の組み合わせ（地支の番号。子=0 … 亥=11） */
    static final int[][] KEI = {{0, 3}, {1, 10}, {10, 7}, {2, 5}, {5, 8}, {4, 4}, {9, 9}, {6, 6}};

    static boolean kei(int a, int b) {
        for (int[] k : KEI) if ((k[0] == a && k[1] == b) || (k[0] == b && k[1] == a)) return true;
        return false;
    }
    static boolean chu(int a, int b) { return (a + 6) % 12 == b; }

    public static final class Judge {
        public int tsuhen;       // 通変星
        public int score;        // −2〜+2（はみ出したら端にそろえる）
        public int raw;          // そろえる前の点
        public java.util.List<String> reasons = new java.util.ArrayList<>();
        public String level() { return LEVEL[score + 2]; }
    }

    public static Judge judge(Chart c, int dayNo) {
        int k = Koyomi.kanshi(dayNo);
        Judge j = new Judge();
        j.tsuhen = tsuhen(c.me(), k % 10);
        int es = stemElem(k % 10), b = k % 12, eb = BRANCH_ELEM[b];
        int p = 0;
        p += c.good[es] ? 1 : -1;
        j.reasons.add("天干「" + Koyomi.KAN[k % 10] + "」は" + GOGYO[es] + "：" + (c.good[es] ? "あなたに吉の五行（+1）" : "あなたに負担の五行（−1）"));
        p += c.good[eb] ? 1 : -1;
        j.reasons.add("地支「" + Koyomi.SHI[b] + "」は" + GOGYO[eb] + "：" + (c.good[eb] ? "あなたに吉の五行（+1）" : "あなたに負担の五行（−1）"));
        int db = c.day % 12, mb = c.month % 12;
        if (chu(b, db)) { p--; j.reasons.add("生まれの日の「" + Koyomi.SHI[db] + "」と今日の「" + Koyomi.SHI[b] + "」がぶつかる（冲、−1）"); }
        if (chu(b, mb)) { p--; j.reasons.add("生まれの月の「" + Koyomi.SHI[mb] + "」と今日の「" + Koyomi.SHI[b] + "」がぶつかる（冲、−1）"); }
        if (kei(b, db)) { p--; j.reasons.add("生まれの日の「" + Koyomi.SHI[db] + "」と今日の「" + Koyomi.SHI[b] + "」が刑（−1）"); }
        j.raw = p;
        j.score = Math.max(-2, Math.min(2, p));
        return j;
    }

    /** 判定ごとの過ごし方（占いの言い伝えではなく、このアプリの目安） */
    public static final String[] LEVEL_TIP = {
            "無理をしない日。予定を詰めず、早めに休む",
            "段取りが崩れやすいつもりで、余裕を持って動く",
            "いつもどおりに",
            "動きやすい日。後回しにしていたことを片付ける",
            "思い切って始めごとをするのに向く日"};

    /** 選んだ日のひとこと（例：大吉 印綬（学び・支え・守り）） */
    public static String dailyText(Chart c, int dayNo) {
        int[] r = daily(c, dayNo);
        return MARK[r[1]] + " " + TSUHEN[r[0]] + "（" + TSUHEN_MEAN[r[0]] + "）";
    }
}
