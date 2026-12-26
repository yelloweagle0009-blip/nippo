package jp.nippo.unkou;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.MapsInitializer;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.PolylineOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * 混雑チェック：Google の地図に、トラックみちで作った道順（青線）と Google の交通情報（緑・橙・赤）を重ねて見る画面。
 * ・国土地理院の地図とは別の画面にする（Google マップの利用規約：Google の内容を Google 以外の地図と一緒に・近くに出さない）
 * ・Google の交通情報は見るだけ。道順の計算には使わない（利用規約）
 * ・地図の表示は Maps SDK for Android。Google の説明では、スマホでの地図の表示は無制限で無料
 */
public class MichiTraffic extends Activity {
    MapView mv;
    GoogleMap gmap;
    Button bType;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MapsInitializer.initialize(getApplicationContext(), MapsInitializer.Renderer.LATEST, r -> MichiCore.log("混雑|地図の部品|" + r));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(Color.parseColor("#1f3a5f"));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(8);
        bar.setPadding(p, p, p, p);
        TextView t = new TextView(this);
        t.setText("混雑チェック\n緑＝順調　橙＝やや混雑　赤＝渋滞（Google の交通情報）");
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bType = btn("航空写真");
        bType.setOnClickListener(v -> {
            if (gmap == null) return;
            boolean sat = gmap.getMapType() != GoogleMap.MAP_TYPE_HYBRID;
            gmap.setMapType(sat ? GoogleMap.MAP_TYPE_HYBRID : GoogleMap.MAP_TYPE_NORMAL);
            bType.setText(sat ? "ふつうの地図" : "航空写真");
            MichiCore.log("混雑|地図の種類|" + (sat ? "航空写真" : "ふつう"));
        });
        bar.addView(bType);
        Button close = btn("閉じる");
        close.setOnClickListener(v -> finish());
        bar.addView(close);
        root.addView(bar);
        mv = new MapView(this);
        mv.onCreate(b);
        root.addView(mv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        final List<LatLng> pts = new ArrayList<>();
        jp.michi.core.Router.Route r = MichiCore.route;
        if (r != null) for (double[] q : r.line) pts.add(new LatLng(q[0], q[1]));
        MichiCore.log("混雑|画面を開いた|" + pts.size() + "点");
        mv.getMapAsync(g -> {
            gmap = g;
            MichiCore.log("混雑|地図の準備ができた");
            g.setTrafficEnabled(true);
            g.getUiSettings().setZoomControlsEnabled(true);
            g.getUiSettings().setMapToolbarEnabled(false);
            g.getUiSettings().setRotateGesturesEnabled(false);
            if (pts.size() >= 2) {
                g.addPolyline(new PolylineOptions().addAll(pts).color(Color.WHITE).width(dp(9)).zIndex(1));
                g.addPolyline(new PolylineOptions().addAll(pts).color(Color.parseColor("#1a73e8")).width(dp(5)).zIndex(2));
                g.addMarker(new MarkerOptions().position(pts.get(0)).title("出発")
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)));
                g.addMarker(new MarkerOptions().position(pts.get(pts.size() - 1)).title("目的地"));
            }
            g.setOnMapLoadedCallback(() -> {
                if (pts.size() >= 2) {
                    LatLngBounds.Builder bb = LatLngBounds.builder();
                    for (LatLng q : pts) bb.include(q);
                    try { g.moveCamera(CameraUpdateFactory.newLatLngBounds(bb.build(), dp(40))); } catch (Exception e) { MichiCore.log("混雑|寄せ失敗|" + e); }
                } else {
                    g.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(35.6624, 138.5683), 11));
                }
                MichiCore.log("混雑|地図を読んだ|交通=" + g.isTrafficEnabled() + "|線=" + pts.size());
            });
        });
    }

    Button btn(String s) {
        Button x = new Button(this);
        x.setText(s);
        x.setTextSize(13);
        x.setAllCaps(false);
        return x;
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onStart() { super.onStart(); mv.onStart(); }
    @Override protected void onResume() { super.onResume(); mv.onResume(); MichiCore.log("混雑|表示中"); }
    @Override protected void onPause() { mv.onPause(); super.onPause(); }
    @Override protected void onStop() { mv.onStop(); super.onStop(); }
    @Override protected void onDestroy() { MichiCore.log("混雑|閉じた"); mv.onDestroy(); super.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mv.onLowMemory(); }
    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); mv.onSaveInstanceState(o); }
}
