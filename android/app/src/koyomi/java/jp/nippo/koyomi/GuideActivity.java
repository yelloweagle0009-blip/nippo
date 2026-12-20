package jp.nippo.koyomi;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 暦の言葉の意味（六曜・吉日・凶日・月の満ち欠け・二十四節気）。
 * 中身は 国立国会図書館「日本の暦」・国立天文台 暦計算室・ベストカレンダー の説明をもとに、短く書き直したもの。
 */
public class GuideActivity extends Activity {

    /** {名前, 読み, 意味, 決め方} */
    static final String[][] ROKUYO = {
            {"大安", "たいあん", "万事に大吉。特に婚礼によいとされる。", "旧暦の5月・11月の1日が大安。そこから先勝→友引→先負→仏滅→大安→赤口の順に1日ずつ。"},
            {"友引", "ともびき", "友を引く。祝い事はよいが、葬式などの凶事は避ける。朝と夕は吉、正午は凶。", "旧暦の2月・8月の1日が友引。"},
            {"先勝", "せんしょう", "急ぐことは吉。午前は吉、午後は凶。", "旧暦の1月・7月の1日が先勝。"},
            {"先負", "せんぶ", "何事も控えめにして平静を保つ日。午前は凶、午後は吉。", "旧暦の3月・9月の1日が先負。"},
            {"赤口", "しゃっく", "凶の日。特に祝い事は大凶。火の元と刃物に注意。正午だけ吉、朝と夕は凶。", "旧暦の6月・12月の1日が赤口。"},
            {"仏滅", "ぶつめつ", "万事に凶。葬式や法事はかまわない。", "旧暦の4月・10月の1日が仏滅。"},
    };

    static final String[][] KICHI = {
            {"天赦日", "てんしゃにち", "百神が天に集まり、天がすべてを許す日とされる、暦の上で最上の吉日。何を始めるにもよい（結婚・入籍・開業・引っ越しなど）。1年に5〜7回しかない。", "季節ごとに決まった干支の日。春（立春から）は戊寅、夏（立夏から）は甲午、秋（立秋から）は戊申、冬（立冬から）は甲子の日。"},
            {"一粒万倍日", "いちりゅうまんばいび", "一粒のもみが万倍にも実る日。仕事始め・開店・種まき・財布の使い始めなど「始める」ことによい。増える意味があるので、借金・借り物はよくないとされる。", "節月（立春・啓蟄…の節入りで区切る月）ごとに決まった2つの十二支の日。正月は丑と午、2月は酉と寅、3月は子と卯、4月は卯と辰、5月は巳と午、6月は酉と午、7月は子と未、8月は卯と申、9月は酉と午、10月は酉と戌、11月は亥と子、12月は卯と子。"},
            {"寅の日", "とらのひ", "虎は「千里を行って千里を帰る」といわれることから、出ていったものが戻ってくる日。財布の使い始めや旅行によいとされる。同じ理由で、結婚は「出戻り」に通じるとして避ける考え方もある。", "日の十二支が寅の日。12日ごと。"},
            {"巳の日", "みのひ", "巳（へび）は弁財天の使いとされ、弁財天の縁日。金運・芸事によい日とされる。", "日の十二支が巳の日。12日ごと。"},
            {"己巳の日", "つちのとみのひ", "巳の日のうち、特に弁財天の力が強まるとされる日。60日に1度。", "日の干支が己巳の日。"},
            {"甲子の日", "きのえねのひ", "六十干支のはじめの日で、吉とされる。大黒天を祭る甲子祭が行われてきた。", "日の干支が甲子の日。60日に1度。"},
    };

    static final String[][] KYO = {
            {"不成就日", "ふじょうじゅび", "何事も成就しないとされる日。結婚・引っ越し・開業・契約など、何かを始めることは避けるとよいとされる。", "旧暦の月ごとに決まった日。1・7月は3・11・19・27日、2・8月は2・10・18・26日、3・9月は1・9・17・25日、4・10月は4・12・20・28日、5・11月は5・13・21・29日、6・12月は6・14・22・30日。"},
            {"三隣亡", "さんりんぼう", "建築に関わることを避ける大凶の日（棟上げ・着工など）。建築以外には関係ないとされる。", "節月と日の十二支で決まる。1・4・7・10月は亥の日、2・5・8・11月は寅の日、3・6・9・12月は午の日。"},
    };

    static final String[][] MOON = {
            {"新月（朔）", "しんげつ", "月と太陽が同じ方向にあり、月が見えない。", "太陽と月の黄経の差が0度になる瞬間。"},
            {"上弦", "じょうげん", "右側が光る半月（満ちていく途中）。", "黄経の差が90度になる瞬間。"},
            {"満月（望）", "まんげつ", "月と太陽が反対の方向にあり、丸く見える。", "黄経の差が180度になる瞬間。"},
            {"下弦", "かげん", "左側が光る半月（欠けていく途中）。", "黄経の差が270度になる瞬間。"},
            {"月齢", "げつれい", "直前の新月から何日たったか。新月の日が0で、満月はおよそ15、約29.5日で一回りする。", "この暦では、その日の正午（日本時間）の値を出している。"},
    };

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(Ui.bar(this, "暦の言葉の意味"));
        ScrollView sv = new ScrollView(this);
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 14);
        f.setPadding(p, p / 2, p, p * 3);
        sv.addView(f);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        section(f, "六曜（ろくよう）", "大安・仏滅など、日の吉凶を6つの順番で表すもの。旧暦の月と日で決まる。意味の受け取り方はいろいろあり、どれが正しいという決まりはない（国立国会図書館）。", ROKUYO, 0xFFC2185B);
        section(f, "吉日（縁起のよい日）", "カレンダーには短く「天赦」「万倍」「己巳」「巳」「寅」「甲子」と出ます。", KICHI, 0xFFB8860B);
        section(f, "凶日（避けるとよい日）", "はじめは出しません。設定の「凶日を出す」で出せます。", KYO, 0xFF757575);
        section(f, "月の満ち欠け", "国立天文台と同じ計算方法で出しています（2026年の新月・上弦・満月・下弦50回を国立天文台の暦要項と比べて、時刻の差は1分以内）。", MOON, 0xFF455A64);

        TextView sk = Ui.bold(this, "二十四節気（にじゅうしせっき）", 18, 0xFF2E7D32);
        sk.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 4));
        f.addView(sk);
        f.addView(Ui.text(this, "1年を太陽の通り道で24に分けた季節の目安（立春・春分・夏至・冬至など）。太陽の黄経が15度ごとの値になる日。カレンダーには緑の字で出ます。節月（立春・啓蟄・清明…の「節」から次の節の前日まで）は、一粒万倍日や三隣亡を決めるのに使います。", 15, MonthView.INK));

        TextView src = Ui.text(this, "出典：国立国会図書館「日本の暦」（第三章 暦の中のことば）、国立天文台 暦計算室（暦Wiki・暦要項）、ベストカレンダー（寅の日・巳の日・己巳の日・不成就日・三隣亡の説明）。", 13, Ui.SUB);
        src.setPadding(0, Ui.dp(this, 24), 0, 0);
        f.addView(src);
        setContentView(root);
        Ui.edge(this, Ui.PRIMARY_DARK);
    }

    private void section(LinearLayout f, String title, String lead, String[][] rows, int color) {
        TextView t = Ui.bold(this, title, 18, color);
        t.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 2));
        f.addView(t);
        f.addView(Ui.text(this, lead, 14, Ui.SUB));
        for (String[] r : rows) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            int p = Ui.dp(this, 12);
            card.setPadding(p, Ui.dp(this, 8), p, Ui.dp(this, 10));
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.WHITE);
            g.setCornerRadius(Ui.dp(this, 10));
            g.setStroke(Ui.dp(this, 1), 0xFFE0E0E0);
            card.setBackground(g);
            TextView name = Ui.bold(this, r[0] + "（" + r[1] + "）", 17, color);
            card.addView(name);
            card.addView(Ui.text(this, r[2], 15, MonthView.INK));
            TextView how = Ui.text(this, "決め方：" + r[3], 13, Ui.SUB);
            how.setPadding(0, Ui.dp(this, 4), 0, 0);
            card.addView(how);
            f.addView(card, Ui.lp(this, 8));
        }
    }
}
