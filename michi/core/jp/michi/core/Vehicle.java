package jp.michi.core;

import java.util.Calendar;

/** 車の大きさと、道順の好み */
public final class Vehicle {
    public double widthM = 2.49, heightM = 3.8, weightT = 20;
    public boolean large = true;          // 大型（大型車の通行止めを避ける）
    public boolean avoidMotorway = true;  // 高速・有料を使わない
    public boolean avoidNarrow = true;    // 3m〜5.5mの道もなるべく避ける
    public boolean avoidSteep = true;     // 急な坂（勾配）と、きついカーブが続く道（峠のヘアピンなど）をなるべく避ける
    /** 規制の時間を判断する日時（null なら時間に関係なく全部避ける） */
    public Calendar when = null;
    /** 自分で「通れない」と書き込んだ地点のそばの区間（Graph.edgesNear で作る） */
    public java.util.Set<Integer> blocked = new java.util.HashSet<>();
    /** 自分が前に走った区間（Graph.matchTrack で作る。null なら使わない）。いちばん優先する */
    public boolean[] known = null;
    /** 重みの倍率の最小（A* の見積もりに使う） */
    public static final double MIN_K = 0.8 * 0.85 * 0.75 * 0.5;
    /** 別の道順の候補を探すときの、区間ごとの重みの倍率（null なら使わない。1以上） */
    public double[] penalty = null;

    /** 自分で「ここは通れる」と書いた地点のそばの区間（高さ・重量・通行止めの規制を見ない） */
    public java.util.Set<Integer> allowed = new java.util.HashSet<>();
    /** 規制（高さ・重量・大型車通行止め）を全部見ない（「規制が無ければどう走るか」を比べるときだけ使う） */
    public boolean ignoreLimits = false;

    /** 同じ設定の写し */
    public Vehicle copy() {
        Vehicle v = new Vehicle();
        v.widthM = widthM; v.heightM = heightM; v.weightT = weightT; v.large = large; v.avoidMotorway = avoidMotorway;
        v.avoidNarrow = avoidNarrow; v.avoidSteep = avoidSteep; v.when = when; v.blocked = blocked; v.known = known;
        v.allowed = allowed; v.ignoreLimits = ignoreLimits;
        return v;
    }

    /** 規制（高さ・重量・通行止め）のせいで通れないか */
    public boolean limited(Graph g, int e) {
        if (ignoreLimits || allowed.contains(e)) return false;
        int h = Graph.u(g.eH[e]);
        if (h > 0 && h / 10.0 < heightM + 0.05) return true;
        int wt = Graph.u(g.eWt[e]);
        if (wt > 0 && wt < weightT) return true;
        int bi = g.eBan[e];
        if (bi > 0) {
            int kind = g.banKind[bi];
            if ((kind == 1 || (kind == 2 && large)) && banActive(g, bi)) return true;
        }
        return false;
    }

    public boolean allows(Graph g, int e) {
        if (blocked.contains(e)) return false;
        int w = Graph.u(g.eW[e]);
        if (w == Graph.W_LT3) return false;                         // 3m未満は通さない
        if (limited(g, e)) return false;
        int f0 = g.eFlags[e];
        if (avoidMotorway && (f0 & (Graph.F_MOTORWAY | Graph.F_TOLL)) != 0) return false;
        return true;
    }

    boolean banActive(Graph g, int bi) {
        if (when == null) return true;
        int t0 = g.banT0[bi], t1 = g.banT1[bi], dow = g.banDow[bi];
        int now = when.get(Calendar.HOUR_OF_DAY) * 100 + when.get(Calendar.MINUTE);
        boolean inTime = t0 <= t1 ? (now >= t0 && now < t1) : (now >= t0 || now < t1);
        if (!inTime) return false;
        if (dow == 0) return true;
        int d = when.get(Calendar.DAY_OF_WEEK);
        boolean sat = d == Calendar.SATURDAY, sun = d == Calendar.SUNDAY;
        switch (dow) {   // 曜日コード（JARTIC 別記2 No.9）。休日は分からないので日曜と同じに扱う
            case 1: return sat || sun;
            case 2: return sat || sun;
            case 3: return sun;
            case 4: return sat;
            case 5: return sun;
            case 6: return sun;
            default: return true;
        }
    }

    /** 進んでよい向きか（一方通行） */
    public static boolean dirOk(Graph g, int e, boolean forward) {
        int f = g.eFlags[e];
        if ((f & Graph.F_ONEWAY_FWD) != 0 && !forward) return false;
        if ((f & Graph.F_ONEWAY_REV) != 0 && forward) return false;
        return true;
    }

    /** 坂とカーブの重みの倍率（1以上）。勾配は国土地理院の標高タイル、カーブは道の形から計算したもの */
    public static double steepK(Graph g, int e) {
        double gr = g.gradePct(e), k = 1;
        if (gr >= 12) k = 3.0; else if (gr >= 10) k = 2.0; else if (gr >= 8) k = 1.4; else if (gr >= 6) k = 1.15;
        int cv = g.curve(e);
        if (cv >= 180) k *= 1.8; else if (cv >= 90) k *= 1.3;
        return k;
    }

    /** 区間の重み（長さ×道の走りやすさ） */
    public double cost(Graph g, int e) {
        double len = g.eLen10[e] / 10.0, k;
        switch (Graph.u(g.eW[e])) {
            case Graph.W_3_55: k = avoidNarrow ? 3.0 : 1.4; break;
            case Graph.W_55_13: k = 1.0; break;
            case Graph.W_13_195: k = 0.85; break;
            case Graph.W_GE195: k = 0.8; break;
            default: k = 2.0;   // 幅が分からない道
        }
        int c = Graph.u(g.eCat[e]);
        if (c == Graph.CAT_KOKUDO) k *= 0.85; else if (c == Graph.CAT_KENDO) k *= 0.92;
        if ((g.eFlags[e] & Graph.F_MAIN) != 0) k *= 0.75;     // 幹線（バイパスなど）を旧道より先に
        if (known != null && known[e]) k *= 0.5;                // 前に走った道を最優先
        if (avoidSteep) k *= steepK(g, e);
        if (penalty != null) k *= penalty[e];
        return len * k;
    }
}
