# Google Play に出すアプリ（待機アラーム・ズバリ暦）の R8（縮小・難読化）の決まり。
# Play Console の「DEX コードの最適化がしきい値を下回っています（難読化 0%）」への対応（2026-12-11）。

# WebView の JavaScript から呼ばれる窓口（MainActivity の Bridge）。名前が変わると画面のボタンが動かなくなる
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# 待機アラームの広告は、運行日報と共通の MainActivity から「名前」で呼ぶので、名前と形を残す
-keep class jp.nippo.unkou.TaikiAds {
    public static void show(android.app.Activity, android.widget.FrameLayout);
}

# 落ちたときの報告で、何行目かを読めるようにする（行番号は残し、ファイル名だけ隠す）
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# AGP 9.5 の R8 では、広告の部品が使う WorkManager のデータベース（Room）が作れずに起動で落ちた（2026-12-12 の試験：
# 「Failed to create an instance of androidx.work.impl.WorkDatabase」）。Room は作られたクラスを名前で探すので、名前と作り方を残す
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# アプリの起動時に名前で作られる部品（androidx.startup）も、作り方を残す
-keep class * implements androidx.startup.Initializer { <init>(); }
