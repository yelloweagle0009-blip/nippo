package jp.nippo.unkou;

// 運行日報 Android版
// ・画面は GitHub Pages のアプリ（https://yelloweagle0009-blip.github.io/nippo/）をそのまま表示する（アプリの更新は自動で届く）
// ・文字を読む部品（/nippo/m/ と /nippo/m-app/）はアプリの中（assets/m/）から出すので、ダウンロードしない
//   後から部品が増えても、最初の1回だけダウンロードしてアプリの中に保存するので、アプリを入れ直す必要はない
// ・このアプリ自体は「画面を表示する入れ物」なので、画面や読み取りの直しは入れ直さなくても自動で届く
// ・入力した内容や覚えた場所はこのアプリの中に保存されるので、Chrome の閲覧履歴を消しても消えない
// ・写真を撮る／選ぶ、読み取りの記録の書き出し（ダウンロードフォルダへ保存）に対応
// ・待機アラーム（前のトラックが動いたら鳴らす）のカメラと、見張り中に画面を消さない仕組みに対応
// ・同じ作りで「待機アラーム」だけのアプリも作る（開くページ・名前・アイコン・アプリの番号だけが違う。build.gradle の productFlavors）

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.Manifest;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    static final String HOST = "yelloweagle0009-blip.github.io";
    static final String HOME = BuildConfig.HOME;   // 運行日報は /nippo/、待機アラームだけのアプリは /nippo/taiki/
    static final int REQ_FILE = 1;
    static final int REQ_CAM = 2;
    static final int REQ_CAM_PHOTO = 3;
    Intent camIntent;   // カメラの許可を待っているあいだの「写真を撮る」
    PermissionRequest camReq;   // 待機アラームのカメラの許可待ち
    Ringtone ring;               // 待機アラームの音（目覚ましと同じ「アラーム」の音量・音で鳴らす）
    final Handler loop = new Handler(Looper.getMainLooper());
    final Handler retry = new Handler(Looper.getMainLooper());   // 電波が無くて開けなかったときの開き直し
    String failed;   // 開けなかったページ（開けたら null）
    boolean errored;  // いま開いているページでエラーがあったか
    static final String OFFLINE_PAGE = "<!doctype html><html lang=ja><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
            + "<style>body{margin:0;font-family:sans-serif;background:#f5f2fa;color:#221a33;display:flex;min-height:100vh;align-items:center;justify-content:center;text-align:center;padding:24px;box-sizing:border-box}"
            + "h1{font-size:22px;color:#3f1868}p{font-size:16px;line-height:1.6}</style></head><body><div><h1>電波がつながっていません</h1>"
            + "<p>最初の1回だけは、電波のある所で開く必要があります。<br>電波がつながると、自動で開きます（5秒ごとに試しています）。</p></div></body></html>";

    WebView web;
    ValueCallback<Uri[]> pending;
    Uri camUri;
    boolean camMode;
    // 写真のアプリ（カメラ）を開いているあいだに、Android がこの画面を閉じて作り直すことがある（2026-12-01 に見つけた不具合）。
    // 作り直されると、写った写真の渡し先（pending）が消えて、撮った写真が日報に入らなかった。
    // そのときのために、写真の置き場所と「写真を待っている」ことを覚えておき、ページが開き直したら写真をページに渡す
    File camFile;          // カメラで撮った写真の置き場所
    boolean waiting;       // 作り直す前に、写真のアプリを開いていた
    volatile File lateFile;   // 作り直したあとにページへ渡す写真
    String lateMime = "image/jpeg";
    boolean lateReady;     // ページが開いたら渡す
    boolean pageDone;      // ページが開き終わった

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView.setWebContentsDebuggingEnabled(true);
        web = new WebView(this);
        // 待機アラームだけ：画面の一番下に広告（AdMob のバナー）の場所を作る。広告の部品は待機アラームにだけ入っている（TaikiAds）
        android.view.View root = web;
        android.widget.FrameLayout adBox = null;
        if ("taiki".equals(BuildConfig.FLAVOR)) {
            android.widget.LinearLayout col = new android.widget.LinearLayout(this);
            col.setOrientation(android.widget.LinearLayout.VERTICAL);
            col.addView(web, new android.widget.LinearLayout.LayoutParams(-1, 0, 1f));
            adBox = new android.widget.FrameLayout(this);
            col.addView(adBox, new android.widget.LinearLayout.LayoutParams(-1, -2));
            root = col;
        }
        // Android 15 以降を対象にしたアプリ（Google Play 版の待機アラーム）を Android 15 以降の端末で開くと、画面が上下の帯（時計・戻るボタン）の下まで広がる。
        // ページが帯に隠れないように、帯の分だけ内側に寄せる。帯の後ろはページと同じ色にする
        // Android 11〜14 の端末でも同じ見え方（画面の端まで広げて、帯の分だけ内側に寄せる）にする（Play Console の「エッジ ツー エッジ」の推奨への対応、2026-12-12）
        if (Build.VERSION.SDK_INT >= 30 && getApplicationInfo().targetSdkVersion >= 35) {
            final boolean dark = BuildConfig.HOME.contains("/taiki/");
            if (Build.VERSION.SDK_INT < 35) {   // Android 15 以降は最初から広がっている。14 以下は自分で広げて、帯を透明にする
                getWindow().setDecorFitsSystemWindows(false);
                getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
                getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            }
            android.widget.FrameLayout box = new android.widget.FrameLayout(this);
            box.setBackgroundColor(dark ? 0xFF0D0A14 : 0xFFF5F2FA);
            box.addView(root, new android.widget.FrameLayout.LayoutParams(-1, -1));
            setContentView(box);
            box.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets b = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets k = ins.getInsets(android.view.WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, Math.max(b.bottom, k.bottom));
                return android.view.WindowInsets.CONSUMED;
            });
            if (getWindow().getInsetsController() != null)   // 暗い画面では、時計などの文字を白にする
                getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        } else setContentView(root);
        if (adBox != null) {
            try { Class.forName("jp.nippo.unkou.TaikiAds").getMethod("show", Activity.class, android.widget.FrameLayout.class).invoke(null, this, adBox); }
            catch (Exception e) { android.util.Log.w("taiki", "広告を出せない：" + e); }
        }
        // Android 16 以降を対象にしたアプリでは「戻る」の知らせ方が変わるので、新しい方法でも受け取る（ページを1つ戻る／戻れなければ閉じる）
        if (Build.VERSION.SDK_INT >= 33 && getApplicationInfo().targetSdkVersion >= 36)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                if (web.canGoBack()) web.goBack(); else finish();
            });

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setUserAgentString(s.getUserAgentString() + BuildConfig.UA);
        s.setMediaPlaybackRequiresUserGesture(false);   // 待機アラームの音を鳴らせるように

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return part(r.getUrl());
            }

            // 電波が無くて最初の画面を開けないとき：英語のエラー画面ではなく、日本語で知らせて、5秒ごとに自動で開き直す
            // （一度開ければ、ページはスマホに保存されるので、次からは電波が無くても開ける）
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r == null || !r.isForMainFrame()) return;
                String url = r.getUrl() != null ? r.getUrl().toString() : HOME;
                if (!url.startsWith("https://")) return;
                failed = url; errored = true;
                v.loadDataWithBaseURL(null, OFFLINE_PAGE, "text/html", "utf-8", null);
                retry.removeCallbacksAndMessages(null);
                retry.postDelayed(() -> { if (failed != null) web.loadUrl(failed); }, 5000);
            }

            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                if (url != null && url.startsWith("https://")) errored = false;   // 新しく開き始めた（エラーの印を消す）
                pageDone = false;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                // 開けたときだけ開き直しを止める（開けなかったときも onPageFinished は呼ばれるので、エラーの印で見分ける）
                if (url != null && url.startsWith("https://") && !errored) { failed = null; retry.removeCallbacksAndMessages(null); pageDone = true; if (lateReady) giveLate(); }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                return true;
            }
        });
        if (Build.VERSION.SDK_INT >= 24) {
            ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) {
                    return part(r.getUrl());
                }
            });
        }
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                return choose(cb, p);
            }

            // 待機アラーム（taiki.html）がカメラを使うとき：このアプリのページだけ、カメラだけを許可する
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                runOnUiThread(() -> {
                    boolean ours = r.getOrigin() != null && HOST.equals(r.getOrigin().getHost());
                    boolean cam = false;
                    for (String x : r.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x)) cam = true;
                    if (!ours || !cam) { r.deny(); return; }
                    if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                        camReq = r;
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
                    } else r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                });
            }
        });
        web.addJavascriptInterface(new Bridge(), "NippoAndroid");

        if (state != null) {
            waiting = state.getBoolean("nippoWaiting", false);
            camMode = state.getBoolean("nippoCamMode", false);
            String cf = state.getString("nippoCamFile");
            camFile = cf != null ? new File(cf) : null;
            if (waiting) Log.i("nippo-cam", "作り直した（写真のアプリから戻るのを待っている） camMode=" + camMode);
        }
        // 前回カメラで撮った写真が、アプリが止められたせいで渡せていなければ、今回ページが開いたら渡す
        if (state == null) recoverPending();
        // 前の画面の続きを開く（開けなかったら最初の画面を開く）
        if (state == null || web.restoreState(state) == null) web.loadUrl(HOME);
    }

    // 文字を読む部品をアプリの中から出す（無ければ null を返して普通に取りに行く）
    WebResourceResponse part(Uri u) {
        if (u == null || !HOST.equals(u.getHost())) return null;
        String path = u.getPath();
        if (path == null) return null;
        // 作り直したあとにページへ渡す写真
        if ("/nippo/m-app/late-photo".equals(path)) {
            File f = lateFile;
            if (f == null || !f.exists()) return null;
            try {
                Map<String, String> h = new HashMap<>();
                h.put("Access-Control-Allow-Origin", "*");
                h.put("Cache-Control", "no-store");
                return new WebResourceResponse(lateMime, null, 200, "OK", h, new FileInputStream(f));
            } catch (Exception e) { return null; }
        }
        String name;
        if (path.startsWith("/nippo/m-app/")) name = path.substring("/nippo/m-app/".length());
        else if (path.startsWith("/nippo/m/")) name = path.substring("/nippo/m/".length());
        else return null;
        if (name.isEmpty() || name.contains("/") || name.contains("..")) return null;
        String mime = name.endsWith(".wasm") ? "application/wasm"
                : (name.endsWith(".js") || name.endsWith(".mjs")) ? "text/javascript"
                : name.endsWith(".txt") ? "text/plain"
                : "application/octet-stream";
        InputStream in = null;
        // 1) アプリの中に入っている部品
        try { in = getAssets().open("m/" + name); } catch (Exception e) { in = null; }
        // 2) 後から増えた部品は、最初の1回だけダウンロードしてアプリの中（files/parts）に保存し、次からはそれを使う
        //    （部品を新しくしてもアプリを入れ直さなくてよいように）
        if (in == null) {
            try {
                File dir = new File(getFilesDir(), "parts");
                dir.mkdirs();
                File f = new File(dir, name);
                if (!f.exists() || f.length() == 0) {
                    File tmp = new File(dir, name + ".tmp");
                    HttpURLConnection c = (HttpURLConnection) new URL("https://" + HOST + "/nippo/m/" + name).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(60000);
                    if (c.getResponseCode() != 200) { c.disconnect(); return null; }
                    try (InputStream src = c.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = src.read(buf)) > 0) o.write(buf, 0, n);
                    }
                    c.disconnect();
                    if (!tmp.renameTo(f)) return null;
                }
                in = new FileInputStream(f);
            } catch (Exception e) {
                return null;
            }
        }
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, mime.startsWith("text/") ? "utf-8" : null, 200, "OK", h, in);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (req == REQ_CAM_PHOTO && camIntent != null) {
            Intent go = camIntent; camIntent = null;
            if (!ok) {   // 許可されなかったら、保存した写真から選ぶ
                camMode = false;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                go = Intent.createChooser(pick, "写真を選ぶ");
            }
            try { startActivityForResult(go, REQ_FILE); }
            catch (Exception e) { if (pending != null) { pending.onReceiveValue(null); pending = null; } }
            return;
        }
        if (req != REQ_CAM || camReq == null) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) camReq.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
        else camReq.deny();
        camReq = null;
    }

    // 写真を撮る（カメラ）／保存した写真から選ぶ
    boolean choose(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p) {
        if (pending != null) pending.onReceiveValue(null);
        pending = cb;
        camMode = p != null && p.isCaptureEnabled();
        Intent go;
        if (camMode) {
            try {
                File dir = new File(getCacheDir(), "cam");
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                File f = new File(dir, "photo_" + System.currentTimeMillis() + ".jpg");
                camFile = f;
                // 画面の続きを覚える前にアプリが止められても（2026-12-02 の試験で見つけた）、次に開いたときに写真を渡せるように、スマホの中にも書いておく
                getSharedPreferences("cam", MODE_PRIVATE).edit().putString("pending", f.getPath()).putLong("at", System.currentTimeMillis()).commit();
                camUri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
                go = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                go.putExtra(MediaStore.EXTRA_OUTPUT, camUri);
                go.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception e) {
                camMode = false;
                go = null;
            }
        } else go = null;
        if (go == null) {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("image/*");
            go = Intent.createChooser(pick, "写真を選ぶ");
        }
        // カメラの許可（CAMERA）を宣言したアプリは、許可が無いまま撮影を頼むと失敗するので、先に許可をもらう
        if (camMode && Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            camIntent = go;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM_PHOTO);
            return true;
        }
        try {
            startActivityForResult(go, REQ_FILE);
            return true;
        } catch (Exception e) {
            pending.onReceiveValue(null);
            pending = null;
            Toast.makeText(this, "写真のアプリを開けませんでした", Toast.LENGTH_LONG).show();
            return true;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILE) return;
        if (pending == null) {
            // 写真のアプリを開いているあいだに、この画面が作り直された：撮った（選んだ）写真を、ページが開いたら渡す
            boolean was = waiting;
            waiting = false;
            Log.i("nippo-cam", "戻った（渡し先なし） waiting=" + was + " res=" + res + " camMode=" + camMode);
            if (!was || res != RESULT_OK) return;
            keepLate(data);
            return;
        }
        waiting = false;
        clearPending();
        Uri[] out = null;
        if (res == RESULT_OK) {
            if (camMode) out = new Uri[]{camUri};
            else if (data != null && data.getData() != null) out = new Uri[]{data.getData()};
        }
        pending.onReceiveValue(out);
        pending = null;
    }

    // ページから呼ぶ：読み取りの記録をスマホの「ダウンロード」フォルダに保存する
    class Bridge {
        @JavascriptInterface
        public void save(String name, String text) {
            String msg;
            try {
                byte[] b = text.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/運行日報");
                    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(b); }
                    msg = "「ダウンロード／運行日報」に保存しました：" + name;
                } else {
                    File dir = getExternalFilesDir(null);
                    File f = new File(dir, name);
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); }
                    msg = "保存しました：" + f.getAbsolutePath();
                }
            } catch (Exception e) {
                msg = "保存できませんでした：" + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show());
        }

        // 待機アラームの音を、動画の音量ではなく目覚ましと同じ「アラーム」の音量で鳴らす（止めるまで鳴り続ける）
        @JavascriptInterface
        public void alarm(boolean on) {
            runOnUiThread(() -> { if (on) startAlarm(); else stopAlarm(); });
        }

        @JavascriptInterface
        public boolean alarmPlaying() {
            return ring != null && ring.isPlaying();
        }

        // アラームの音量（今の値と最大）。0 なら画面で知らせる
        @JavascriptInterface
        public String alarmVolume() {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return "";
            return am.getStreamVolume(AudioManager.STREAM_ALARM) + "/" + am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
        }

        // 待機アラームで見張っているあいだ、画面を消さない
        @JavascriptInterface
        public void keepOn(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        // 仲間に送る：LINE やメールなどを選んで、文を送る
        @JavascriptInterface
        public void share(String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text);
                try { startActivity(Intent.createChooser(i, "送る先を選ぶ")); }
                catch (Exception e) { Toast.makeText(MainActivity.this, "送るアプリが見つかりませんでした", Toast.LENGTH_LONG).show(); }
            });
        }

        @JavascriptInterface
        public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }
    }

    // 目覚ましの音（端末で設定しているアラーム音）を、アラームの音量で、止めるまで繰り返し鳴らす。振動も止めるまで続ける
    void startAlarm() {
        stopAlarm();
        Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        if (u != null) {
            ring = RingtoneManager.getRingtone(this, u);
            if (ring != null) {
                ring.setAudioAttributes(aa);
                if (Build.VERSION.SDK_INT >= 28) ring.setLooping(true);
                ring.play();
                // 古い Android（9より前）は繰り返しの設定が無いので、止まったらまた鳴らす
                if (Build.VERSION.SDK_INT < 28) loop.postDelayed(new Runnable() { public void run() {
                    if (ring == null) return;
                    if (!ring.isPlaying()) ring.play();
                    loop.postDelayed(this, 1000);
                } }, 1000);
            }
        }
        Vibrator vb = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vb != null) {
            long[] p = {0, 800, 400};
            if (Build.VERSION.SDK_INT >= 26) vb.vibrate(VibrationEffect.createWaveform(p, 0), aa);
            else vb.vibrate(p, 0);
        }
    }

    void stopAlarm() {
        loop.removeCallbacksAndMessages(null);
        if (ring != null) { try { ring.stop(); } catch (Exception e) { } ring = null; }
        Vibrator vb = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vb != null) vb.cancel();
    }

    @Override
    protected void onDestroy() {
        retry.removeCallbacksAndMessages(null);
        stopAlarm();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
        out.putBoolean("nippoWaiting", pending != null || camIntent != null || waiting);
        out.putBoolean("nippoCamMode", camMode);
        if (camFile != null) out.putString("nippoCamFile", camFile.getPath());
    }

    void clearPending() {
        getSharedPreferences("cam", MODE_PRIVATE).edit().clear().commit();
    }

    // カメラを開いたあと、画面の続きを覚える前にアプリが止められた（戻る先が無くなった）ときの写真を拾う。
    // 撮った写真がアプリの中に残っていて（中身があって）、撮り始めてから1時間以内なら、ページに渡す
    void recoverPending() {
        android.content.SharedPreferences cp = getSharedPreferences("cam", MODE_PRIVATE);
        String path = cp.getString("pending", null);
        long at = cp.getLong("at", 0);
        if (path == null) return;
        clearPending();
        File f = new File(path);
        boolean ok = f.exists() && f.length() > 0 && System.currentTimeMillis() - at < 3600_000L;
        Log.i("nippo-cam", "前回の写真 " + f.getName() + " " + (f.exists() ? f.length() : -1) + "バイト → " + (ok ? "ページに渡す" : "渡さない"));
        if (!ok) return;
        camMode = true;
        lateFile = f;
        lateMime = "image/jpeg";
        lateReady = true;
        Toast.makeText(this, "前に撮った写真を読み込みます", Toast.LENGTH_LONG).show();
    }

    // 作り直したあとに届いた写真を、ページに渡せるように取っておく
    void keepLate(Intent data) {
        clearPending();
        File f = null;
        String mime = "image/jpeg";
        try {
            if (camMode) {
                if (camFile != null && camFile.exists() && camFile.length() > 0) f = camFile;
            } else if (data != null && data.getData() != null) {
                // 選んだ写真は、読ませてもらえるのが今だけなので、アプリの中に写しておく
                Uri u = data.getData();
                String t = getContentResolver().getType(u);
                if (t != null && t.startsWith("image/")) mime = t;
                File dir = new File(getCacheDir(), "cam");
                dir.mkdirs();
                File c = new File(dir, "late_" + System.currentTimeMillis());
                try (InputStream in = getContentResolver().openInputStream(u); FileOutputStream o = new FileOutputStream(c)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                }
                if (c.length() > 0) f = c;
            }
        } catch (Exception e) { f = null; }
        Log.i("nippo-cam", "取っておいた写真 " + (f == null ? "なし" : f.getName() + " " + f.length() + "バイト"));
        if (f == null) { Toast.makeText(this, "写真を受け取れませんでした。もう一度撮ってください", Toast.LENGTH_LONG).show(); return; }
        lateFile = f;
        lateMime = mime;
        lateReady = true;
        if (pageDone) giveLate();
    }

    // 取っておいた写真を、ページの「写真を選ぶ」欄に入れる（ページはふつうに選んだときと同じように読み取る）
    void giveLate() {
        lateReady = false;
        String js = "(function(){var t=0,cam=" + camMode + ";function go(){"
                + "var ins=[].slice.call(document.querySelectorAll('input[type=file]'));"
                + "var el=ins.filter(function(x){return cam?x.hasAttribute('capture'):!x.hasAttribute('capture');})[0]||ins[0];"
                + "if(!el||document.readyState!=='complete'){if(++t<60)setTimeout(go,500);return;}"
                + "fetch('/nippo/m-app/late-photo?'+Date.now()).then(function(r){if(!r.ok)throw new Error('no');return r.blob();}).then(function(b){"
                + "var f=new File([b],'photo_'+Date.now()+'.jpg',{type:" + JSONQ(lateMime) + "});var d=new DataTransfer();d.items.add(f);el.files=d.files;"
                + "el.dispatchEvent(new Event('change',{bubbles:true}));}).catch(function(){});}go();})();";
        Log.i("nippo-cam", "ページに渡す");
        web.evaluateJavascript(js, null);
    }

    static String JSONQ(String s) {
        return "'" + s.replaceAll("[^A-Za-z0-9/.+-]", "") + "'";
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
