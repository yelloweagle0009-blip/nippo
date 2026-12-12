package jp.nippo.unkou;

// この先の天気：週間天気予報・2週間気温予報・早期注意情報（警報級の可能性）・天気概況
//  2026-12-13 に気象庁の画面が裏で読み込んでいるものを開いて確かめた：
//   週間天気予報：forecast/data/forecast/190000.json の2つ目（[1]）。天気は番号だけなので、番号と言葉の対応は
//     気象庁の天気予報の画面の中の表（Forecast.Const.TELOPS の4番目の値）を写した（下の TELOPS）
//   天気概況：forecast/data/overview_forecast/190000.json（甲府地方気象台）
//   早期注意情報：probability/data/probability/r8/190000.json（[0]＝明後日まで6時間ごと・地域ごと、[1]＝5日先まで1日ごと・山梨県）
//     値が空なら「－」（[高][中]なし）。気象庁の早期注意情報の画面と同じ
//   2週間気温予報：https://www.data.jma.go.jp/cpd/twoweek/data/Latest/data_47638.json（甲府。河口湖 47640 は無い＝404）
//     elem 2＝最高気温・3＝最低気温、rank 2＝かなり高い 1＝高い 0＝平年並 -1＝低い -2＝かなり低い（画面の表と照らした）
//     wk2 は中心の日の前後2日を足した5日間の平均
//   週間天気予報解説資料：気象庁の PDF（https://www.data.jma.go.jp/yoho/data/jishin/kaisetsu_shukan_latest.pdf）。山梨県の週間の解説文の JSON は無い（overview_week/190000.json は 404）

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class Outlook {
    static final String OVERVIEW = "https://www.jma.go.jp/bosai/forecast/data/overview_forecast/190000.json";
    static final String PROB = "https://www.jma.go.jp/bosai/probability/data/probability/r8/190000.json";
    static final String TWOWEEK = "https://www.data.jma.go.jp/cpd/twoweek/data/Latest/data_47638.json";
    static final String TWOWEEK_PAGE = "https://www.data.jma.go.jp/cpd/twoweek/?fuk=49";
    static final String WEEK_PDF = "https://www.data.jma.go.jp/yoho/data/jishin/kaisetsu_shukan_latest.pdf";
    static final String[] RANK = {"かなり低い", "低い", "平年並", "高い", "かなり高い"};

    static final String TELOPS_SRC = "100:晴,101:晴時々曇,102:晴一時雨,103:晴時々雨,104:晴一時雪,105:晴時々雪,106:晴一時雨か雪,107:晴時々雨か雪,108:晴一時雨か雷雨,110:晴後時々曇,111:晴後曇,112:晴後一時雨,113:晴後時々雨,114:晴後雨,115:晴後一時雪,116:晴後時々雪,117:晴後雪,118:晴後雨か雪,119:晴後雨か雷雨,120:晴朝夕一時雨,121:晴朝の内一時雨,122:晴夕方一時雨,123:晴山沿い雷雨,124:晴山沿い雪,125:晴午後は雷雨,126:晴昼頃から雨,127:晴夕方から雨,128:晴夜は雨,130:朝の内霧後晴,131:晴明け方霧,132:晴朝夕曇,140:晴時々雨で雷を伴う,160:晴一時雪か雨,170:晴時々雪か雨,181:晴後雪か雨,"
            + "200:曇,201:曇時々晴,202:曇一時雨,203:曇時々雨,204:曇一時雪,205:曇時々雪,206:曇一時雨か雪,207:曇時々雨か雪,208:曇一時雨か雷雨,209:霧,210:曇後時々晴,211:曇後晴,212:曇後一時雨,213:曇後時々雨,214:曇後雨,215:曇後一時雪,216:曇後時々雪,217:曇後雪,218:曇後雨か雪,219:曇後雨か雷雨,220:曇朝夕一時雨,221:曇朝の内一時雨,222:曇夕方一時雨,223:曇日中時々晴,224:曇昼頃から雨,225:曇夕方から雨,226:曇夜は雨,228:曇昼頃から雪,229:曇夕方から雪,230:曇夜は雪,231:曇海上海岸は霧か霧雨,240:曇時々雨で雷を伴う,250:曇時々雪で雷を伴う,260:曇一時雪か雨,270:曇時々雪か雨,281:曇後雪か雨,"
            + "300:雨,301:雨時々晴,302:雨時々止む,303:雨時々雪,304:雨か雪,306:大雨,308:雨で暴風を伴う,309:雨一時雪,311:雨後晴,313:雨後曇,314:雨後時々雪,315:雨後雪,316:雨か雪後晴,317:雨か雪後曇,320:朝の内雨後晴,321:朝の内雨後曇,322:雨朝晩一時雪,323:雨昼頃から晴,324:雨夕方から晴,325:雨夜は晴,326:雨夕方から雪,327:雨夜は雪,328:雨一時強く降る,329:雨一時みぞれ,340:雪か雨,350:雨で雷を伴う,361:雪か雨後晴,371:雪か雨後曇,"
            + "400:雪,401:雪時々晴,402:雪時々止む,403:雪時々雨,405:大雪,406:風雪強い,407:暴風雪,409:雪一時雨,411:雪後晴,413:雪後曇,414:雪後雨,420:朝の内雪後晴,421:朝の内雪後曇,422:雪昼頃から雨,423:雪夕方から雨,425:雪一時強く降る,426:雪後みぞれ,427:雪一時みぞれ,450:雪で雷を伴う";
    static final Map<String, String> TELOPS = new HashMap<>();
    static { for (String kv : TELOPS_SRC.split(",")) { int i = kv.indexOf(':'); TELOPS.put(kv.substring(0, i), kv.substring(i + 1)); } }
    static String telop(String code) { String s = TELOPS.get(code); return s == null ? "（番号 " + code + "）" : s; }

    // ===== 週間天気予報 =====
    static class Week { long report; String area = "", tempName = ""; long[] days = new long[0]; String[] codes, pops, rels, tmin, tmax; }
    static Week week(String forecastBody) throws Exception {
        JSONObject w = new JSONArray(forecastBody).getJSONObject(1);
        Week r = new Week();
        r.report = Tenki.iso(w.getString("reportDatetime"));
        JSONArray ts = w.getJSONArray("timeSeries");
        JSONObject t0 = ts.getJSONObject(0), a0 = t0.getJSONArray("areas").getJSONObject(0);
        JSONArray td = t0.getJSONArray("timeDefines");
        int n = td.length();
        r.days = new long[n]; for (int i = 0; i < n; i++) r.days[i] = Tenki.iso(td.getString(i));
        r.area = a0.getJSONObject("area").optString("name");
        r.codes = strs(a0.optJSONArray("weatherCodes"), n); r.pops = strs(a0.optJSONArray("pops"), n); r.rels = strs(a0.optJSONArray("reliabilities"), n);
        r.tmin = new String[n]; r.tmax = new String[n];
        if (ts.length() > 1) {
            JSONObject t1 = ts.getJSONObject(1), a1 = t1.getJSONArray("areas").getJSONObject(0);
            r.tempName = a1.getJSONObject("area").optString("name");
            JSONArray td1 = t1.getJSONArray("timeDefines");
            String[] mn = strs(a1.optJSONArray("tempsMin"), td1.length()), mx = strs(a1.optJSONArray("tempsMax"), td1.length());
            for (int k = 0; k < td1.length(); k++) {
                String dk = Tenki.day(Tenki.iso(td1.getString(k)));
                for (int i = 0; i < n; i++) if (Tenki.day(r.days[i]).equals(dk)) { r.tmin[i] = mn[k]; r.tmax[i] = mx[k]; }
            }
        }
        for (int i = 0; i < n; i++) { if (r.tmin[i] == null) r.tmin[i] = ""; if (r.tmax[i] == null) r.tmax[i] = ""; }
        return r;
    }
    static String[] strs(JSONArray a, int n) { String[] s = new String[n]; for (int i = 0; i < n; i++) s[i] = a == null ? "" : a.optString(i, ""); return s; }
    static String weekLine(Week w, int i) {
        StringBuilder s = new StringBuilder(Tenki.fmt("d日(E) ", w.days[i])).append(telop(w.codes[i]));
        if (!w.pops[i].isEmpty()) s.append(" 降水確率").append(w.pops[i]).append("%");
        if (!w.rels[i].isEmpty()) s.append(" 信頼度").append(w.rels[i]);
        if (!w.tmin[i].isEmpty() || !w.tmax[i].isEmpty())
            s.append(" ").append(w.tempName).append(" 最低").append(w.tmin[i].isEmpty() ? "－" : w.tmin[i] + "℃").append("・最高").append(w.tmax[i].isEmpty() ? "－" : w.tmax[i] + "℃");
        return s.toString();
    }

    // ===== 天気概況 =====
    static class Overview { long report; String office = "", text = ""; }
    static Overview overview(String body) throws Exception {
        JSONObject o = new JSONObject(body); Overview r = new Overview();
        r.report = Tenki.iso(o.getString("reportDatetime")); r.office = o.optString("publishingOffice"); r.text = o.optString("text");
        return r;
    }
    static List<String> paragraphs(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\n")) { String t = l.replace('　', ' ').trim(); if (!t.isEmpty()) out.add(t); }
        return out;
    }

    // ===== 早期注意情報（警報級の可能性） =====
    static class Prob { long report; Map<String, String> text = new java.util.LinkedHashMap<>(); List<String> hits = new ArrayList<>(); long until; }
    static final Map<String, String> AREA = new HashMap<>();
    static { AREA.put("190010", "中・西部"); AREA.put("190020", "東部・富士五湖"); AREA.put("190000", "山梨県"); }
    static String kind(String type) { return type.replace("の警報級の可能性", ""); }
    static Prob prob(String body) throws Exception {
        JSONArray a = new JSONArray(body); Prob r = new Prob();
        for (int part = 0; part < a.length(); part++) {
            JSONObject p = a.getJSONObject(part);
            if (part == 0) r.report = Tenki.iso(p.getString("reportDatetime"));
            JSONArray ts = p.getJSONArray("timeSeries");
            for (int t = 0; t < ts.length(); t++) {
                JSONObject s = ts.getJSONObject(t);
                JSONArray tda = s.optJSONArray("timeDefineArray");
                JSONArray areas = s.getJSONArray("areas");
                for (int k = 0; k < areas.length(); k++) {
                    JSONObject ar = areas.getJSONObject(k);
                    String code = ar.optString("code"), name = AREA.containsKey(code) ? AREA.get(code) : code;
                    if (part == 0 && ar.has("text")) r.text.put(name, ar.optString("text"));
                    JSONArray props = ar.optJSONArray("properties");
                    if (props != null) for (int q = 0; q < props.length(); q++) {
                        JSONObject pr = props.getJSONObject(q);
                        JSONArray v = pr.optJSONArray("probabilities");
                        if (v != null) for (int i = 0; i < v.length(); i++) {
                            String val = v.optString(i, "");
                            if (tda == null || i >= tda.length()) continue;
                            JSONObject tdo = tda.getJSONObject(i);
                            long st = Tenki.iso(tdo.getString("dateTime")); long len = dur(tdo.optString("duration"));
                            r.until = Math.max(r.until, st + len);
                            if (val.isEmpty()) continue;
                            r.hits.add(name + " " + span(st, len) + " " + kind(pr.optString("type")) + "［" + val + "］");
                        }
                    }
                }
            }
        }
        return r;
    }
    static long dur(String d) {   // PT6H・PT12H・P1D だけ使われている
        if (d.startsWith("PT") && d.endsWith("H")) return Long.parseLong(d.substring(2, d.length() - 1)) * 3600_000L;
        if (d.startsWith("P") && d.endsWith("D")) return Long.parseLong(d.substring(1, d.length() - 1)) * 86400_000L;
        return 0;
    }
    static String span(long st, long len) {
        if (len >= 86400_000L) return Tenki.fmt("d日(E)", st);
        return Tenki.fmt("d日(E) H", st) + "〜" + Tenki.fmt("H", st + len).replaceAll("^0$", "24") + "時";
    }

    // ===== 2週間気温予報（甲府） =====
    static class Two { long report; List<String> wk1 = new ArrayList<>(), wk2 = new ArrayList<>(); }
    static Two two(String body) throws Exception {
        JSONObject o = new JSONObject(body); Two r = new Two();
        JSONObject rd = o.getJSONObject("reportDate");
        Calendar c = Calendar.getInstance(Tenki.JST); c.clear(); c.set(rd.getInt("yy"), rd.getInt("mm") - 1, rd.getInt("dd"), rd.optInt("hh"), 0);
        r.report = c.getTimeInMillis();
        r.wk1 = rows(o.optJSONArray("wk1"), false); r.wk2 = rows(o.optJSONArray("wk2"), true);
        return r;
    }
    static long date(JSONObject x) { Calendar c = Calendar.getInstance(Tenki.JST); c.clear(); c.set(x.optInt("yy"), x.optInt("mm") - 1, x.optInt("dd")); return c.getTimeInMillis(); }
    static String rank(JSONObject x) { int k = x.optInt("rank", 99); return k >= -2 && k <= 2 ? RANK[k + 2] : "?"; }
    static String val(JSONObject x) { double v = x.optDouble("fcst"); return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }
    static List<String> rows(JSONArray a, boolean avg) {
        TreeMap<Long, JSONObject[]> m = new TreeMap<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i); if (x == null || !x.has("fcst")) continue;
            int e = x.optInt("elem"); if (e != 2 && e != 3) continue;
            JSONObject[] p = m.get(date(x)); if (p == null) { p = new JSONObject[2]; m.put(date(x), p); }
            p[e == 2 ? 0 : 1] = x;
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<Long, JSONObject[]> en : m.entrySet()) {
            long d = en.getKey(); JSONObject mx = en.getValue()[0], mn = en.getValue()[1];
            String head = avg ? Tenki.fmt("d", d - 2 * 86400_000L) + "〜" + Tenki.fmt("d日の5日間平均", d + 2 * 86400_000L) : Tenki.fmt("d日(E)", d);
            StringBuilder s = new StringBuilder(head);
            if (mx != null) s.append(" 最高").append(val(mx)).append("℃（").append(rank(mx)).append("）");
            if (mn != null) s.append(" 最低").append(val(mn)).append("℃（").append(rank(mn)).append("）");
            out.add(s.toString());
        }
        return out;
    }

    // ===== 画面とログに出す文字（試験もこの文字で照らす） =====
    static String when(long ms) { return ms == 0 ? "?" : Tenki.fmt("d日 H時mm分", ms); }
    static void text(StringBuilder sb, Prob pb, Week wk, Two tw, Overview ov) {
        sb.append("早期注意情報（警報級の可能性） 山梨県");
        if (pb == null) sb.append("：まだ読めていません\n");
        else {
            sb.append("　").append(when(pb.report)).append(" 発表\n");
            if (pb.hits.isEmpty()) sb.append("　［高］［中］の日：なし（").append(Tenki.fmt("d日", pb.until - 1)).append("まで）\n");
            else for (String h : pb.hits) sb.append("　・").append(h).append("\n");
            for (String t : pb.text.values()) sb.append("　").append(t.trim()).append("\n");
        }
        sb.append("週間天気予報 ").append(wk == null ? "山梨県" : wk.area);
        if (wk == null) sb.append("：まだ読めていません\n");
        else { sb.append("　").append(when(wk.report)).append(" 発表\n"); for (int i = 0; i < wk.days.length; i++) sb.append("　").append(weekLine(wk, i)).append("\n"); }
        sb.append("2週間気温予報 甲府");
        if (tw == null) sb.append("：まだ読めていません\n");
        else {
            sb.append("　").append(when(tw.report)).append(" 更新（かっこの中は平年と比べて）\n");
            for (String s : tw.wk1) sb.append("　").append(s).append("\n");
            for (String s : tw.wk2) sb.append("　").append(s).append("\n");
        }
        sb.append("天気概況 ").append(ov == null ? "山梨県" : ov.office);
        if (ov == null) sb.append("：まだ読めていません\n");
        else { sb.append("　").append(when(ov.report)).append(" 発表\n"); for (String p : paragraphs(ov.text)) sb.append("　").append(p).append("\n"); }
    }
}
