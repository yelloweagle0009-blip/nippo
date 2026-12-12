package jp.nippo.koyomi;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Set;

/** アラーム1つ分の設定と、「次に鳴る時刻」の計算 */
public final class Alarm {
    public int id;
    public boolean enabled = true;
    public int hour = 6, minute = 0;
    /** 鳴らす曜日。ビット0=日曜 … ビット6=土曜。0 なら「1回だけ」 */
    public int days = 0b0111110;
    /** 祝日（振替休日・国民の休日を含む）は鳴らさない */
    public boolean skipHoliday = true;
    /** 自分の休みの日（カレンダーで印を付けた日）は鳴らさない */
    public boolean skipOffDay = true;
    /** 年末年始（12/29〜1/3）は鳴らさない */
    public boolean skipNewYear = false;
    /** 次の1回だけ休む日（日の番号。0 ならなし） */
    public int skipOnce = 0;
    /** 「日付を決めた1回だけ」のアラームの日（日の番号。0 なら、次にその時刻が来たときの1回）。曜日を決めたアラーム（days != 0）では使わない */
    public int date = 0;
    public String label = "";
    public int snoozeMin = 5;
    /** スヌーズを何回まで（0=無制限） */
    public int snoozeMax = 3;
    public boolean vibrate = true;
    /** だんだん大きくする（秒。0 なら最初から最大） */
    public int rampSec = 30;
    /** 鳴る音（空ならスマホのアラーム音） */
    public String sound = "";
    /** 音量（0〜100） */
    public int volume = 80;
    /** 鳴り続ける長さ（分）。過ぎたら自動で止める */
    public int ringMin = 10;

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id); o.put("on", enabled); o.put("h", hour); o.put("m", minute); o.put("days", days);
        o.put("skipHol", skipHoliday); o.put("skipOff", skipOffDay); o.put("skipNY", skipNewYear); o.put("skipOnce", skipOnce); o.put("date", date);
        o.put("label", label); o.put("snooze", snoozeMin); o.put("snoozeMax", snoozeMax); o.put("vib", vibrate);
        o.put("ramp", rampSec); o.put("sound", sound); o.put("vol", volume); o.put("ringMin", ringMin);
        return o;
    }

    public static Alarm fromJson(JSONObject o) {
        Alarm a = new Alarm();
        a.id = o.optInt("id"); a.enabled = o.optBoolean("on", true); a.hour = o.optInt("h", 6); a.minute = o.optInt("m");
        a.days = o.optInt("days", 0b0111110); a.skipHoliday = o.optBoolean("skipHol", true); a.skipOffDay = o.optBoolean("skipOff", true);
        a.skipNewYear = o.optBoolean("skipNY", false); a.skipOnce = o.optInt("skipOnce", 0); a.date = o.optInt("date", 0);
        a.label = o.optString("label", ""); a.snoozeMin = o.optInt("snooze", 5); a.snoozeMax = o.optInt("snoozeMax", 3);
        a.vibrate = o.optBoolean("vib", true); a.rampSec = o.optInt("ramp", 30); a.sound = o.optString("sound", "");
        a.volume = o.optInt("vol", 80); a.ringMin = o.optInt("ringMin", 10);
        return a;
    }

    /** この日（日の番号）に鳴らすか。理由も返す（鳴らすなら null） */
    public String skipReason(int dayNo, Set<Integer> offDays) {
        if (days != 0 && (days & (1 << Koyomi.weekday(dayNo))) == 0) return "曜日";
        if (days == 0 && date != 0 && dayNo != date) return "日付";
        if (skipOnce == dayNo) return "この日だけ休み";
        if (days != 0) {
            if (skipHoliday) { String h = Koyomi.holiday(dayNo); if (h != null) return h; }
            if (skipOffDay && offDays != null && offDays.contains(dayNo)) return "自分の休み";
            if (skipNewYear) {
                int[] d = Koyomi.ymd(dayNo);
                if ((d[1] == 12 && d[2] >= 29) || (d[1] == 1 && d[2] <= 3)) return "年末年始";
            }
        }
        return null;
    }

    /** 今より後で、次に鳴る時刻（ミリ秒）。鳴る日が見つからなければ -1 */
    public long nextFire(long now, Set<Integer> offDays) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        int y = c.get(Calendar.YEAR), mo = c.get(Calendar.MONTH) + 1, d = c.get(Calendar.DAY_OF_MONTH);
        int today = Koyomi.dayNo(y, mo, d);
        for (int i = 0; i < 800; i++) {
            int dn = today + i;
            int[] ymd = Koyomi.ymd(dn);
            Calendar t = Calendar.getInstance();
            t.clear();
            t.set(ymd[0], ymd[1] - 1, ymd[2], hour, minute, 0);
            long at = t.getTimeInMillis();
            if (at <= now) continue;
            if (skipReason(dn, offDays) == null) return at;
        }
        return -1;
    }

    /** 鳴らす曜日の文字（例：月〜金、毎日、1回だけ） */
    public String daysText() {
        if (days == 0) return date != 0 ? Ui.shortMd(date) + "だけ" : "1回だけ";
        if (days == 0b1111111) return "毎日";
        if (days == 0b0111110) return "月〜金";
        if (days == 0b1000001) return "土・日";
        String[] w = {"日", "月", "火", "水", "木", "金", "土"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) { if (sb.length() > 0) sb.append("・"); sb.append(w[i]); }
        return sb.toString();
    }
}
