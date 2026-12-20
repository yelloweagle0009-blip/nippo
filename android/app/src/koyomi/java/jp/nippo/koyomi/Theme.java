package jp.nippo.koyomi;

/**
 * お守りことば：画面とウィジェットの色（気分で選べる）。
 * 帯・ボタン・言葉・今日の丸・選んだ日・下の欄の色を、1つの組でまとめて変える。
 * 日曜・祝日の赤と土曜の青は、どの色でも変えない（カレンダーとして読み間違えないように）。
 * この組は Android の部品を使わないので、パソコンの上でも試験できる。
 */
public final class Theme {

    public final String name;
    /** 帯・ボタン・今日の丸 */
    public final int primary;
    /** ステータスバー（帯より少し濃い色） */
    public final int dark;
    /** 言葉・行事の字 */
    public final int accent;
    /** 下の欄・ウィジェットの地の薄い色 */
    public final int light;
    /** 言葉のカードのふち */
    public final int line;

    Theme(String name, int primary, int dark, int accent, int light, int line) {
        this.name = name; this.primary = primary; this.dark = dark; this.accent = accent; this.light = light; this.line = line;
    }

    /** 選んだ日の薄い色（帯の色を薄くしたもの） */
    public int sel() { return (primary & 0x00FFFFFF) | 0x26000000; }

    public static final Theme[] ALL = {
        new Theme("ラベンダー", 0xFF6A4C93, 0xFF4A3470, 0xFF6A4C93, 0xFFF4F0F9, 0xFFE0D7EC),
        new Theme("さくら",     0xFFD0567F, 0xFFA33A5E, 0xFFB83C68, 0xFFFDF0F4, 0xFFF3CFDB),
        new Theme("夕焼け",     0xFFE0662A, 0xFFB04A15, 0xFFB5461A, 0xFFFFF3EB, 0xFFF6D3BF),
        new Theme("こがね",     0xFFB7860B, 0xFF886308, 0xFF946C05, 0xFFFFF9E6, 0xFFEFDDA8),
        new Theme("空",         0xFF1E88E5, 0xFF1565C0, 0xFF1565C0, 0xFFEEF6FD, 0xFFC9E1F7),
        new Theme("夜空",       0xFF303F9F, 0xFF1A237E, 0xFF3949AB, 0xFFEFF0F9, 0xFFCFD3EE),
        new Theme("森",         0xFF00796B, 0xFF004D40, 0xFF00796B, 0xFFEEF6F5, 0xFFC8E3DF),
        new Theme("ココア",     0xFF795548, 0xFF4E342E, 0xFF6D4C41, 0xFFF7F1EE, 0xFFE3D3CC),
        new Theme("すみ",       0xFF455A64, 0xFF263238, 0xFF37474F, 0xFFF2F4F5, 0xFFD5DBDE),
    };

    /** 設定の番号：0〜8＝その色、DAILY＝日替わり（毎日ちがう色） */
    public static final int DAILY = ALL.length;

    /** 設定の番号と日（日替わりのとき使う）から色を決める。おかしな番号はラベンダー */
    public static Theme of(int choice, int day) {
        if (choice == DAILY) return ALL[Math.floorMod(day, ALL.length)];
        if (choice < 0 || choice >= ALL.length) return ALL[0];
        return ALL[choice];
    }

    /** 設定の画面に出す名前 */
    public static String label(int choice) { return choice == DAILY ? "日替わり" : choice >= 0 && choice < ALL.length ? ALL[choice].name : ALL[0].name; }
}
