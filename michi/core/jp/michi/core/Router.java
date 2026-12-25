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

    public Route route(int from, int to, Vehicle v) {
        int n = g.nNodes;
        double[] dist = new double[n]; Arrays.fill(dist, Double.MAX_VALUE);
        int[] prevE = new int[n]; Arrays.fill(prevE, -1);
        double tLat = g.nodeLat[to] / 1e6, tLon = g.nodeLon[to] / 1e6;
        PriorityQueue<double[]> pq = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        dist[from] = 0;
        pq.add(new double[]{h(from, tLat, tLon), from});
        boolean[] done = new boolean[n];
        while (!pq.isEmpty()) {
            double[] cur = pq.poll();
            int u = (int) cur[1];
            if (done[u]) continue;
            done[u] = true;
            if (u == to) break;
            for (int k = g.adjStart[u]; k < g.adjStart[u + 1]; k++) {
                int e = g.adj[k];
                boolean fwd = g.eA[e] == u;
                int w = fwd ? g.eB[e] : g.eA[e];
                if (done[w] || !v.allows(g, e) || !Vehicle.dirOk(g, e, fwd)) continue;
                double nd = dist[u] + v.cost(g, e);
                if (nd < dist[w]) {
                    dist[w] = nd; prevE[w] = e;
                    pq.add(new double[]{nd + h(w, tLat, tLon), w});
                }
            }
        }
        if (prevE[to] < 0 && from != to) return null;
        Route r = new Route();
        r.from = from; r.to = to;
        List<Integer> es = new ArrayList<>(); List<Boolean> fw = new ArrayList<>();
        int x = to;
        while (x != from) {
            int e = prevE[x];
            boolean f = g.eB[e] == x;
            es.add(0, e); fw.add(0, f);
            x = f ? g.eA[e] : g.eB[e];
        }
        r.edges.addAll(es); r.forward.addAll(fw);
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
        return r;
    }

    /** 途中で必ず通る点（経由地）をつないだ道順。nodes[0]=出発、最後=目的地 */
    public Route routeVia(int[] nodes, Vehicle v) {
        Route all = null;
        for (int i = 0; i + 1 < nodes.length; i++) {
            Route r = route(nodes[i], nodes[i + 1], v);
            if (r == null) return null;
            if (all == null) { all = r; continue; }
            all.edges.addAll(r.edges); all.forward.addAll(r.forward);
            for (int j = 1; j < r.line.size(); j++) all.line.add(r.line.get(j));
            all.meters += r.meters; all.to = r.to;
        }
        return all;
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
    public List<Route> alternatives(int from, int to, Vehicle v, int max) {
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

    private double h(int node, double tLat, double tLon) {
        // 重みの最小は 0.8×0.85 なので、それを掛けて下回らないようにする
        return Graph.meters(g.nodeLat[node] / 1e6, g.nodeLon[node] / 1e6, tLat, tLon) * 0.68;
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
