package jp.nippo.koyomi;

import android.app.Activity;
import android.content.Context;
import android.widget.Toast;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import java.util.Collections;
import java.util.List;

/**
 * 「広告を消す」（買い切り）。Google Play の支払い（Billing Library 9）で買う。
 * 手順は https://developer.android.com/google/play/billing/integrate のとおり：
 *  買えたら3日以内に「受け取った」と知らせる（acknowledge）。しないと自動で払い戻しになる。
 *  アプリを開くたびに queryPurchasesAsync で、買ってあるかを確かめ直す（別のスマホで買った・入れ直した場合も戻る）。
 */
final class Pay {
    private Pay() {}

    /** Play Console に作る商品の ID（1回買えばずっと広告が出ない） */
    static final String REMOVE_ADS = "remove_ads";

    interface Done { void on(); }

    private static BillingClient client(Context c, Done changed) {
        Context app = c.getApplicationContext();
        return BillingClient.newBuilder(app)
                .setListener((r, purchases) -> {
                    if (r.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                        for (Purchase p : purchases) handle(app, null, p, changed);
                    }
                })
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .build();
    }

    /** アプリを開いたとき：買ってあるかを確かめて、広告を出す／出さないを決め直す */
    static void refresh(Context c, Done changed) {
        BillingClient bc = client(c, changed);
        bc.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult r) {
                if (r.getResponseCode() != BillingClient.BillingResponseCode.OK) { bc.endConnection(); return; }
                bc.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                        (r2, list) -> {
                            if (r2.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                                boolean owned = false;
                                for (Purchase p : list) if (p.getProducts().contains(REMOVE_ADS) && p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                                    owned = true;
                                    handle(c.getApplicationContext(), bc, p, null);
                                }
                                boolean before = Store.adFree(c);
                                Store.setAdFree(c, owned);
                                if (before != owned && changed != null) changed.on();
                            }
                            bc.endConnection();
                        });
            }
            @Override public void onBillingServiceDisconnected() { }
        });
    }

    interface Found { void on(boolean found); }

    /**
     * 「広告を消す」の商品が Play に出ているかを確かめる（出ていなければ、買うボタンを出さない）。
     * 商品を作っていない間・Play ストア以外から入れたときは false。
     */
    static void available(Context c, Found cb) {
        BillingClient bc = client(c, null);
        bc.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult r) {
                if (r.getResponseCode() != BillingClient.BillingResponseCode.OK) { bc.endConnection(); cb.on(false); return; }
                QueryProductDetailsParams q = QueryProductDetailsParams.newBuilder()
                        .setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder()
                                .setProductId(REMOVE_ADS).setProductType(BillingClient.ProductType.INAPP).build()))
                        .build();
                bc.queryProductDetailsAsync(q, (r2, result) -> {
                    boolean ok = r2.getResponseCode() == BillingClient.BillingResponseCode.OK && !result.getProductDetailsList().isEmpty();
                    bc.endConnection();
                    cb.on(ok);
                });
            }
            @Override public void onBillingServiceDisconnected() { }
        });
    }

    /** 設定の「広告を消す」：値段を出して、買う画面を開く */
    static void buy(Activity a, Done changed) {
        BillingClient bc = client(a, changed);
        bc.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult r) {
                if (r.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                    a.runOnUiThread(() -> Toast.makeText(a, "Google Play の支払いが使えません（" + r.getResponseCode() + "）。Play ストアから入れたアプリで使えます。", Toast.LENGTH_LONG).show());
                    bc.endConnection();
                    return;
                }
                QueryProductDetailsParams q = QueryProductDetailsParams.newBuilder()
                        .setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder()
                                .setProductId(REMOVE_ADS).setProductType(BillingClient.ProductType.INAPP).build()))
                        .build();
                bc.queryProductDetailsAsync(q, (r2, result) -> {
                    List<ProductDetails> list = result.getProductDetailsList();
                    if (r2.getResponseCode() != BillingClient.BillingResponseCode.OK || list.isEmpty()) {
                        a.runOnUiThread(() -> Toast.makeText(a, "「広告を消す」が見つかりません（まだ売り出していません）", Toast.LENGTH_LONG).show());
                        bc.endConnection();
                        return;
                    }
                    BillingFlowParams f = BillingFlowParams.newBuilder()
                            .setProductDetailsParamsList(Collections.singletonList(
                                    BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(list.get(0)).build()))
                            .build();
                    a.runOnUiThread(() -> bc.launchBillingFlow(a, f));
                });
            }
            @Override public void onBillingServiceDisconnected() { }
        });
    }

    private static void handle(Context app, BillingClient bc, Purchase p, Done changed) {
        if (!p.getProducts().contains(REMOVE_ADS) || p.getPurchaseState() != Purchase.PurchaseState.PURCHASED) return;
        Store.setAdFree(app, true);
        if (changed != null) changed.on();
        if (!p.isAcknowledged()) {
            BillingClient c = bc != null ? bc : client(app, null);
            Runnable ack = () -> c.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(), r -> { });
            if (c.isReady()) ack.run();
            else c.startConnection(new BillingClientStateListener() {
                @Override public void onBillingSetupFinished(BillingResult r) { if (r.getResponseCode() == BillingClient.BillingResponseCode.OK) ack.run(); }
                @Override public void onBillingServiceDisconnected() { }
            });
        }
    }
}
