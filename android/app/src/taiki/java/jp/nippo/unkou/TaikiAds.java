package jp.nippo.unkou;

import android.app.Activity;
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
 * 待機アラームの広告（AdMob のバナー）。画面の一番下にだけ出す（ズバリ暦と同じ作り）。
 *  ・同意が要る地域の人には、同意の確認（UMP）を先に出す https://developers.google.com/admob/android/privacy
 *  ・広告の内容の上限は「T」（ティーン向けまで） https://developers.google.com/admob/android/targeting
 *  ・MobileAds.initialize() はアプリを開いたとき1回だけ（別のスレッドで） https://developers.google.com/admob/android/quick-start
 *  ・バナーは画面の幅に合わせた「アンカー アダプティブ」 https://developers.google.com/admob/android/banner
 * MainActivity（運行日報と共通）からは、待機アラームのときだけ名前で呼ばれる（ほかのアプリにはこのクラスも広告の部品も入らない）
 */
public final class TaikiAds {
    private TaikiAds() {}
    private static boolean started, ready;

    public static void show(Activity a, FrameLayout box) {
        if (ready) { load(a, box); return; }
        if (started) return;
        started = true;
        ConsentInformation ci = UserMessagingPlatform.getConsentInformation(a);
        ci.requestConsentInfoUpdate(a, new ConsentRequestParameters.Builder().build(),
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(a, err -> start(a, box, ci)),
                err -> start(a, box, ci));
    }

    private static void start(Activity a, FrameLayout box, ConsentInformation ci) {
        if (!ci.canRequestAds()) return;
        MobileAds.setRequestConfiguration(MobileAds.getRequestConfiguration().toBuilder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_T).build());
        new Thread(() -> MobileAds.initialize(a.getApplicationContext(), status -> a.runOnUiThread(() -> {
            ready = true;
            if (!a.isFinishing()) load(a, box);
        }))).start();
    }

    private static void load(Activity a, FrameLayout box) {
        if (box.getChildCount() > 0) return;
        AdView v = new AdView(a);
        v.setAdUnitId(BuildConfig.AD_UNIT);
        int widthDp = Math.round(a.getResources().getDisplayMetrics().widthPixels / a.getResources().getDisplayMetrics().density);
        v.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(a, widthDp));
        box.addView(v);
        // 読み込めたか・読めなかった理由をログに出す（試験で広告が出たかを確かめるため）
        v.setAdListener(new com.google.android.gms.ads.AdListener() {
            @Override public void onAdLoaded() { android.util.Log.i("taiki", "広告：読み込めた"); }
            @Override public void onAdFailedToLoad(com.google.android.gms.ads.LoadAdError e) { android.util.Log.w("taiki", "広告：読めなかった code=" + e.getCode() + " " + e.getMessage()); }
        });
        v.loadAd(new AdRequest.Builder().build());
    }
}
