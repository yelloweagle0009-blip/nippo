package jp.nippo.unkou;

// お天気アプリの判定（赤・黄・緑・灰）を、パソコンの Java でアプリと同じコード（Tenki.java）に通す試験用の入口
//  使い方：java -cp … jp.nippo.unkou.JudgeMain データの置き場所 今の時刻(ミリ秒)
//  置き場所の中の fc.json・wn.json・rd.json・jt_offer.json・jt_r19.json・am_<地点>.json・am_<地点>_1.json・am_<地点>_2.json を読む。
//  無いファイルは「読めていない」として扱う（アプリでデータが取れていないときと同じ）
//  出力はアプリのログと同じ「判定|名前|色|理由；理由…」

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

import org.json.JSONObject;

public class JudgeMain {
    static String read(Path p) { try { return new String(Files.readAllBytes(p), StandardCharsets.UTF_8); } catch (Exception e) { return null; } }

    public static void main(String[] a) throws Exception {
        Path d = Paths.get(a[0]);
        long now = Long.parseLong(a[1]);
        String s;
        Tenki.Forecast fc = (s = read(d.resolve("fc.json"))) == null ? null : Tenki.forecast(s);
        Tenki.Warn wn = (s = read(d.resolve("wn.json"))) == null ? null : Tenki.warning(s);
        Tenki.Road rd = (s = read(d.resolve("rd.json"))) == null ? null : Tenki.road(s);
        String o = read(d.resolve("jt_offer.json")), r = read(d.resolve("jt_r19.json"));
        Tenki.Jartic jt = o == null || r == null ? null : Tenki.jartic(o, r);
        Map<String, Tenki.Obs> obs = new LinkedHashMap<>();
        for (String id : Tenki.AMEDAS_IDS) {
            String cur = read(d.resolve("am_" + id + ".json"));
            if (cur == null) continue;
            Tenki.Obs ob = Tenki.amedas(id, cur);
            for (int k = 1; k <= 2; k++) { String pv = read(d.resolve("am_" + id + "_" + k + ".json")); if (pv != null) Tenki.addHourly(ob, new JSONObject(pv)); }
            obs.put(id, ob);
        }
        // パソコンでの試験では「アプリが最近読めているか」は、ファイルがあるかどうかで決める
        Map<String, Tenki.Judge> place = new LinkedHashMap<>();
        for (String[] pl : Tenki.PLACES) place.put(pl[0], Tenki.judgePlace(pl, fc, fc != null, wn, wn != null, obs.get(pl[4]), obs.get(pl[5]), now));
        Tenki.Judge route = Tenki.judgeRoute(place.get("積地"), place.get("卸地"), rd, rd != null, jt, jt != null, now);
        System.out.println("判定|御坂峠ルート|" + Tenki.LEVEL_NAME[route.level] + "|" + String.join("；", route.reasons()));
        for (Map.Entry<String, Tenki.Judge> e : place.entrySet())
            System.out.println("判定|" + e.getKey() + "|" + Tenki.LEVEL_NAME[e.getValue().level] + "|" + String.join("；", e.getValue().reasons()));
    }
}
