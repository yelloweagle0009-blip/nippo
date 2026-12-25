package jp.michi.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;

/** 車の大きさに合わせて道順を探す（A*） */
public final class Router {
    public static final class Route {
        public final List<Integer> edges = new ArrayList<>();
        public final List<Boolean> forward = new ArrayList<>();
        public final List<double[]> line = new ArrayList<>();   // [緯度, 経度]
        public double meters;
        public int from, to;
    }

    private final Graph g;
    public Router(Graph g) { this.g = g; }

    /** 出発・目的地：始められる点（または着ける点）と、そこまでの重み・道のり・線 */
    public static final class End {
        public int[] nodes; public double[] cost, len;
        public List<List<double[]>> path = new ArrayList<>();   // 出発なら 位置→点、目的地なら 点→位置 の線
        public double lat = Double.NaN, lon = Double.NaN;
        public static End node(Graph g, int n) {
            End x = new End(); x.nodes = new int[]{n}; x.cost = new double[]{0}; x.len = new double[]{0};
            List<double[]> p = new ArrayList<>(); x.path.add(p);
            return x;
        }
    }

    /**
     * 位置を道の上に乗せる。いちばん近い通れる区間に垂線を下ろし、そこから区間の両端へ（一方通行なら行ける向きだけ）。
     * 区間の途中から出る・入るので、近くの点に回り込むための無駄な遠回りをしない
     */
    public End end(double lat, double lon, Vehicle v, boolean start) {
        Graph.Snap sn = g.snap(lat, lon, v, 300);
        if (sn == null) { int n = g.nearestNode(lat, lon, v); return n < 0 ? null : End.node(g, n); }
        int e = sn.edge;
        double L = Math.max(0.1, g.eLen10[e] / 10.0), k = v.cost(g, e) / L;
        List<Integer> ns = new ArrayList<>(); List<Double> cs = new ArrayList<>(), ls = new ArrayList<>(); List<List<double[]>> ps = new ArrayList<>();
        // 出発：位置→B は区間の向き（forward）、位置→A は逆向き。目的地：A→位置 は forward、B→位置 は逆向き
        boolean toB = Vehicle.dirOk(g, e, start), toA = Vehicle.dirOk(g, e, !start);
        if (toB) { ns.add(g.eB[e]); cs.add(sn.toB * k); ls.add(sn.toB); ps.add(orient(sn.pathB, start)); }
        if (toA) { ns.add(g.eA[e]); cs.add(sn.toA * k); ls.add(sn.toA); ps.add(orient(sn.pathA, start)); }
        if (ns.isEmpty()) { int n = g.nearestNode(lat, lon, v); return n < 0 ? null : End.node(g, n); }
        End x = new End();
        x.nodes = new int[ns.size()]; x.cost = new double[ns.size()]; x.len = new double[ns.size()];
        for (int i = 0; i < ns.size(); i++) { x.nodes[i] = ns.get(i); x.cost[i] = cs.get(i); x.len[i] = ls.get(i); }
        x.path = ps; x.lat = sn.lat; x.lon = sn.lon;
        return x;
    }

    private static List<double[]> orient(List<double[]> pathFromPoint, boolean start) {
        List<double[]> p = new ArrayList<>(pathFromPoint);
        if (!start) java.util.Collections.reverse(p);
        return p;
    }

    public Route route(int from, int to, Vehicle v) { return route(End.node(g, from), End.node(g, to), v); }

    /** 出発の点（どれか）から目的地の点（どれか）まで、重みのいちばん小さい道順（A*） */
    public Route route(End S, End T, Vehicle v) {
        int n = g.nNodes;
        double[] dist = new double[n]; Arrays.fill(dist, Double.MAX_VALUE);
        int[] prevE = new int[n]; Arrays.fill(prevE, -1);
        int[] srcIdx = new int[n]; Arrays.fill(srcIdx, -1);
        double[][] tgt = new double[T.nodes.length][];
        for (int j = 0; j < T.nodes.length; j++) tgt[j] = new double[]{g.nodeLat[T.nodes[j]] / 1e6, g.nodeLon[T.nodes[j]] / 1e6};
        PriorityQueue<double[]> pq = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        for (int i = 0; i < S.nodes.length; i++) {
            int u = S.nodes[i];
            if (S.cost[i] < dist[u]) { dist[u] = S.cost[i]; srcIdx[u] = i; pq.add(new double[]{dist[u] + h(u, tgt), u}); }
        }
        boolean[] done = new boolean[n];
        double best = Double.MAX_VALUE; int bestT = -1;
        while (!pq.isEmpty()) {
            double[] cur = pq.poll();
            if (cur[0] >= best) break;
            int u = (int) cur[1];
            if (done[u]) continue;
            done[u] = true;
            for (int j = 0; j < T.nodes.length; j++)
                if (T.nodes[j] == u && dist[u] + T.cost[j] < best) { best = dist[u] + T.cost[j]; bestT = j; }
            for (int k = g.adjStart[u]; k < g.adjStart[u + 1]; k++) {
                int e = g.adj[k];
                boolean fwd = g.eA[e] == u;
                int w = fwd ? g.eB[e] : g.eA[e];
                if (done[w] || !v.allows(g, e) || !Vehicle.dirOk(g, e, fwd)) continue;
                double nd = dist[u] + v.cost(g, e);
                if (nd < dist[w]) {
                    dist[w] = nd; prevE[w] = e; srcIdx[w] = -1;
                    pq.add(new double[]{nd + h(w, tgt), w});
                }
            }
        }
        if (bestT < 0) return null;
        int to = T.nodes[bestT];
        Route r = new Route();
        r.to = to;
        List<Integer> es = new ArrayList<>(); List<Boolean> fw = new ArrayList<>();
        int x = to;
        while (prevE[x] >= 0) {
            int e = prevE[x];
            boolean f = g.eB[e] == x;
            es.add(0, e); fw.add(0, f);
            x = f ? g.eA[e] : g.eB[e];
        }
        r.from = x;
        int si = 0;
        for (int i = 0; i < S.nodes.length; i++) if (S.nodes[i] == x) { si = i; break; }
        r.edges.addAll(es); r.forward.addAll(fw);
        for (double[] p : S.path.get(si)) r.line.add(p);
        r.meters += S.len[si];
        for (int i = 0; i < es.size(); i++) {
            int e = es.get(i); boolean f = fw.get(i);
            int s = g.eGeo[e], c = g.eGeoN[e];
            for (int j = 0; j < c; j++) {
                int p = f ? s + j : s + c - 1 - j;
                if (j == 0 && !r.line.isEmpty()) continue;
                r.line.add(new double[]{g.ptLat[p] / 1e6, g.ptLon[p] / 1e6});
            }
            r.meters += g.eLen10[e] / 10.0;
        }
        if (r.line.isEmpty()) r.line.add(new double[]{g.nodeLat[to] / 1e6, g.nodeLon[to] / 1e6});
        List<double[]> tp = T.path.get(bestT);
        for (int j = 0; j < tp.size(); j++) { if (j == 0 && !r.line.isEmpty()) continue; r.line.add(tp.get(j)); }
        r.meters += T.len[bestT];
        return r;
    }

    /** 途中で必ず通る点（経由地）をつないだ道順。nodes[0]=出発、最後=目的地 */
    public Route routeVia(int[] nodes, Vehicle v) {
        End[] es = new End[nodes.length];
        for (int i = 0; i < nodes.length; i++) es[i] = End.node(g, nodes[i]);
        return routeVia(es, es, v);
    }

    /** 経由地つき。starts[i]＝i番目の点から出るとき、ends[i]＝i番目の点に着くとき */
    public Route routeVia(End[] starts, End[] ends, Vehicle v) {
        Route all = null;
        for (int i = 0; i + 1 < starts.length; i++) {
            Route r = route(starts[i], ends[i + 1], v);
            if (r == null) return null;
            if (all == null) { all = r; continue; }
            all.edges.addAll(r.edges); all.forward.addAll(r.forward);
            for (int j = 1; j < r.line.size(); j++) all.line.add(r.line.get(j));
            all.meters += r.meters; all.to = r.to;
        }
        return all;
    }

    /**
     * 規制（高さ・重量・大型車通行止め）のせいで遠回りしたか：規制を見ないで作った道順と比べて、
     * その道順が通る区間のうち、この車では規制で通れない区間を返す（遠回りが minExtra メートル未満なら空）。
     * 戻り値の route は規制を見ない道順（null もある）
     */
    public static final class Avoided { public Route free; public List<Integer> edges = new ArrayList<>(); public double extra; }

    public Avoided avoided(End S, End T, Vehicle v, Route best, double minExtra) {
        Avoided out = new Avoided();
        if (best == null) return out;
        Vehicle fv = v.copy(); fv.ignoreLimits = true;
        Route free = route(S, T, fv);
        out.free = free;
        if (free == null) return out;
        out.extra = best.meters - free.meters;
        if (out.extra < minExtra) return out;
        for (int e : free.edges) if (v.limited(g, e)) out.edges.add(e);
        return out;
    }

    /** 2つの道順で同じ区間を通る長さ（m） */
    public double shared(Route a, Route b) {
        java.util.HashSet<Integer> s = new java.util.HashSet<>(a.edges);
        double m = 0;
        for (int e : b.edges) if (s.contains(e)) m += g.eLen10[e] / 10.0;
        return m;
    }

    /**
     * 道順の候補を最大 max 本。いちばん良い道順の区間の重みを少しずつ上げて探し直し、
     * 重なりが6割未満・長さが1.4倍以内のものだけを候補にする
     */
    public List<Route> alternatives(int from, int to, Vehicle v, int max) { return alternatives(End.node(g, from), End.node(g, to), v, max); }

    public List<Route> alternatives(End from, End to, Vehicle v, int max) {
        List<Route> out = new ArrayList<>();
        Route best = route(from, to, v);
        if (best == null) return out;
        out.add(best);
        double[] keep = v.penalty;
        double[] pen = new double[g.nEdges];
        Arrays.fill(pen, 1.0);
        v.penalty = pen;
        try {
            for (int e : best.edges) pen[e] *= 1.5;
            for (int it = 0; it < 6 && out.size() < max; it++) {
                Route r = route(from, to, v);
                if (r == null) break;
                boolean okLen = r.meters <= best.meters * 1.4;
                boolean distinct = true;
                for (Route a : out) if (shared(a, r) > 0.6 * r.meters) { distinct = false; break; }
                if (okLen && distinct) out.add(r);
                if (!okLen) break;
                for (int e : r.edges) pen[e] *= 1.5;
            }
        } finally { v.penalty = keep; }
        return out;
    }

    /** 道順の高低差：{上りの合計m, 下りの合計m, いちばん急な勾配%（200m以上の平均）, 最高地点の標高m, 6%以上の坂の長さm, 9%以上の坂の長さm}。標高が無ければ null */
    public static double[] climb(Graph g, Route r) {
        if (g.nodeZ10 == null || r.edges.isEmpty()) return null;
        double up = 0, down = 0, maxG = 0, top = -1e9, s6 = 0, s9 = 0;
        int n = r.edges.size();
        double[] dd = new double[n + 1], zz = new double[n + 1];
        for (int k = 0; k < n; k++) {
            int e = r.edges.get(k);
            boolean f = r.forward.get(k);
            double za = g.z(f ? g.eA[e] : g.eB[e]), zb = g.z(f ? g.eB[e] : g.eA[e]);
            if (zb > za) up += zb - za; else down += za - zb;
            top = Math.max(top, Math.max(za, zb));
            double gr = g.gradePct(e), len = g.eLen10[e] / 10.0;
            if (gr >= 6) s6 += len;
            if (gr >= 9) s9 += len;
            if (k == 0) zz[0] = za;
            dd[k + 1] = dd[k] + len; zz[k + 1] = zb;
        }
        // いちばん急な坂：道順に沿って 200m 以上の区間ごとの平均の勾配のいちばん大きいところ
        int j = 0;
        for (int i = 0; i <= n; i++) {
            while (j <= n && dd[j] - dd[i] < 200) j++;
            if (j > n) break;
            maxG = Math.max(maxG, Math.abs(zz[j] - zz[i]) / (dd[j] - dd[i]) * 100);
        }
        return new double[]{up, down, maxG, top, s6, s9};
    }

    /** 道順の標高の断面：[ [出発からのkm, 標高m], ... ]（およそ step メートルおき） */
    public static List<double[]> profile(Graph g, Route r, double step) {
        List<double[]> out = new ArrayList<>();
        if (g.nodeZ10 == null || r.edges.isEmpty()) return out;
        double acc = 0, next = 0;
        for (int k = 0; k < r.edges.size(); k++) {
            int e = r.edges.get(k);
            boolean f = r.forward.get(k);
            int a = f ? g.eA[e] : g.eB[e], b = f ? g.eB[e] : g.eA[e];
            if (acc >= next) { out.add(new double[]{acc / 1000, g.z(a)}); next = acc + step; }
            acc += g.eLen10[e] / 10.0;
            if (k == r.edges.size() - 1) out.add(new double[]{acc / 1000, g.z(b)});
        }
        return out;
    }

    private double h(int node, double[][] tgt) {
        // 重みの最小は 0.8（道幅）×0.85（国道）×0.75（幹線）×0.5（通ったことのある道）なので、それを掛けて下回らないようにする
        double la = g.nodeLat[node] / 1e6, lo = g.nodeLon[node] / 1e6, m = Double.MAX_VALUE;
        for (double[] t : tgt) m = Math.min(m, Graph.meters(la, lo, t[0], t[1]));
        return m * Vehicle.MIN_K;
    }

    /** Google マップに渡す経由地を道順の形から選ぶ（最大 max 個。道の上の点） */
    public static List<double[]> waypoints(Route r, int max) {
        List<double[]> L = r.line;
        List<double[]> out = new ArrayList<>();
        if (L.size() < 3 || max <= 0) return out;
        double tol = 30;
        boolean[] keep;
        while (true) {
            keep = new boolean[L.size()];
            dp(L, 0, L.size() - 1, tol, keep);
            int c = 0; for (int i = 1; i < L.size() - 1; i++) if (keep[i]) c++;
            if (c <= max) break;
            tol *= 1.5;
        }
        for (int i = 1; i < L.size() - 1; i++) if (keep[i]) out.add(L.get(i));
        return out;
    }

    private static void dp(List<double[]> L, int a, int b, double tol, boolean[] keep) {
        if (b <= a + 1) return;
        double[] A = L.get(a), B = L.get(b);
        double best = -1; int bi = -1;
        for (int i = a + 1; i < b; i++) {
            double d = segDist(L.get(i), A, B);
            if (d > best) { best = d; bi = i; }
        }
        if (best > tol) { keep[bi] = true; dp(L, a, bi, tol, keep); dp(L, bi, b, tol, keep); }
    }

    private static double segDist(double[] p, double[] a, double[] b) {
        double k = 111320 * Math.cos(Math.toRadians(p[0]));
        double ax = (a[1] - p[1]) * k, ay = (a[0] - p[0]) * 110540, bx = (b[1] - p[1]) * k, by = (b[0] - p[0]) * 110540;
        double vx = bx - ax, vy = by - ay, l2 = vx * vx + vy * vy;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * vx + ay * vy) / l2));
        return Math.hypot(ax + t * vx, ay + t * vy);
    }

    /** Google マップでナビを始める URL（Google Maps URLs, api=1） */
    public static String googleUrl(double oLat, double oLon, double dLat, double dLon, List<double[]> wps, boolean origin) {
        StringBuilder sb = new StringBuilder("https://www.google.com/maps/dir/?api=1");
        if (origin) sb.append("&origin=").append(f(oLat)).append("%2C").append(f(oLon));
        sb.append("&destination=").append(f(dLat)).append("%2C").append(f(dLon));
        if (!wps.isEmpty()) {
            sb.append("&waypoints=");
            for (int i = 0; i < wps.size(); i++) {
                if (i > 0) sb.append("%7C");
                sb.append(f(wps.get(i)[0])).append("%2C").append(f(wps.get(i)[1]));
            }
        }
        sb.append("&travelmode=driving&dir_action=navigate");
        return sb.toString();
    }

    private static String f(double v) { return String.format(Locale.ROOT, "%.6f", v); }
}
