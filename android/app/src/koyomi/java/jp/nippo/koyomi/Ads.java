package jp.nippo.koyomi;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;

import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.RequestConfiguration;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

/**
 * 広告（AdMob のバナー）。カレンダーの画面の一番下にだけ出す。「広告を消す」を買った人には出さない。
 * 手順は Google の説明どおり：
 *  ・広告の内容の上限（対象を 13 歳以上にしたので「T」＝ティーン向けまで）を、初期化の前に決める
 *    https://developers.google.com/admob/android/targeting
 *  ・同意が要る地域の人には、同意の確認（UMP）を先に出す https://developers.google.com/admob/android/privacy
 *  ・MobileAds.initialize() はアプリを開いたとき1回だけ（別のスレッドで）
 *    https://developers.google.com/admob/android/quick-start
 *  ・バナーは画面の幅に合わせた「アンカー アダプティブ」（ふつうの高さ）。大きい版は小さいスマホで日の欄が狭くなるので使わない。loadAd は画面のスレッドで
 *    https://developers.google.com/admob/android/banner
 */
final class Ads {
    private Ads() {}

    private static boolean started;
    private static boolean ready;
    private static boolean forced;

    /**
     * GitHub から入れる版（APK。広告は Google の試し用 ID）は、広告を出さない（ハジメさん自分用。2026-12-13「オレ用のアプリは広告うざいいらない」）。
     * Google Play の版（AAB。本物の ID）は今までどおり出す。試験では、開くときに test_ads を付けると試し用の広告を出す。
     */
    static boolean off(Activity a) {
        if (a.getIntent() != null && a.getIntent().getBooleanExtra("test_ads", false)) forced = true;
        return !forced && jp.nippo.unkou.BuildConfig.AD_UNIT.startsWith("ca-app-pub-3940256099942544/");
    }

    /** カレンダーの画面から呼ぶ。box は画面の一番下の入れ物 */
    static void show(Activity a, FrameLayout box) {
        if (Store.adFree(a) || off(a)) { box.removeAllViews(); box.setVisibility(View.GONE); return; }
        box.setVisibility(View.VISIBLE);
        if (ready) { load(a, box); return; }
        if (started) return;
        started = true;
        // 同意の確認（同意が要らない地域・設定なら、すぐに「広告を出してよい」になる）
        ConsentInformation ci = UserMessagingPlatform.getConsentInformation(a);
        ci.requestConsentInfoUpdate(a, new ConsentRequestParameters.Builder().build(),
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(a, err -> start(a, box, ci)),
                err -> start(a, box, ci));
    }

    private static void start(Activity a, FrameLayout box, ConsentInformation ci) {
        if (!ci.canRequestAds()) return;
        RequestConfiguration rc = MobileAds.getRequestConfiguration().toBuilder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_T)
                .build();
        MobileAds.setRequestConfiguration(rc);
        new Thread(() -> MobileAds.initialize(a.getApplicationContext(), status -> a.runOnUiThread(() -> {
            ready = true;
            if (!a.isFinishing() && !Store.adFree(a)) load(a, box);
        }))).start();
    }

    private static void load(Activity a, FrameLayout box) {
        if (box.getChildCount() > 0) return;     // もう出している
        AdView v = new AdView(a);
        v.setAdUnitId(jp.nippo.unkou.BuildConfig.AD_UNIT);
        int widthDp = Math.round(a.getResources().getDisplayMetrics().widthPixels / a.getResources().getDisplayMetrics().density);
        v.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(a, widthDp));
        box.addView(v);
        v.loadAd(new AdRequest.Builder().build());
    }

    /** 「広告を消す」を買ったときに、すぐ消す */
    static void hide(FrameLayout box) {
        if (box == null) return;
        for (int i = 0; i < box.getChildCount(); i++) if (box.getChildAt(i) instanceof AdView) ((AdView) box.getChildAt(i)).destroy();
        box.removeAllViews();
        box.setVisibility(View.GONE);
    }
}
