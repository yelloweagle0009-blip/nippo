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
