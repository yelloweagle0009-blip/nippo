package jp.michi.core;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 道のデータ（build_data.py が書き出す michi_<県>.bin）を読む */
public final class Graph {
    public static final int W_UNKNOWN = 0, W_LT3 = 1, W_3_55 = 2, W_55_13 = 3, W_13_195 = 4, W_GE195 = 5;
    public static final int F_ONEWAY_FWD = 1, F_ONEWAY_REV = 2, F_MOTORWAY = 4, F_TOLL = 8, F_TUNNEL = 16, F_BRIDGE = 32;
    /** OpenStreetMap で幹線（trunk・primary）になっている道（バイパスと旧道を見分ける） */
    public static final int F_MAIN = 64;
    public static final int CAT_KOKUDO = 1, CAT_KENDO = 2, CAT_SHICHOSON = 3, CAT_KOSOKU = 4;

    public final int nNodes, nEdges, nPts, nBans;
    public final int[] nodeLat, nodeLon;          // 1e-6度
    public final int[] eA, eB, eLen10;            // 長さは0.1m単位
    public final byte[] eW, eCat, eFlags, eH, eWt;  // 高さは0.1m単位、重さはt
    public final short[] eBan;
    public final int[] eGeo; public final short[] eGeoN;
    public final int[] ptLat, ptLon;
    public final short[] banT0, banT1; public final byte[] banDow, banKind;
    /** 標高（0.1m単位。データに無ければ null）・区間のいちばん急な勾配（0.5%単位）・100mあたりの曲がり（度） */
    public final int[] nodeZ10; public final byte[] eGrade, eCurve;
    /** 点ごとにつながる区間（CSR形式） */
    public final int[] adjStart, adj;

    public Graph(InputStream in) throws IOException {
        byte[] all = in.readAllBytes();
        ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        byte[] magic = new byte[8]; b.get(magic);
        if (magic[0] != 'M' || magic[5] != '1') throw new IOException("道のデータではない");
        nNodes = b.getInt(); nEdges = b.getInt(); nPts = b.getInt(); nBans = b.getInt();
        nodeLat = new int[nNodes]; nodeLon = new int[nNodes];
        for (int i = 0; i < nNodes; i++) { nodeLat[i] = b.getInt(); nodeLon[i] = b.getInt(); }
        banT0 = new short[nBans]; banT1 = new short[nBans]; banDow = new byte[nBans]; banKind = new byte[nBans];
        for (int i = 0; i < nBans; i++) { banT0[i] = b.getShort(); banT1[i] = b.getShort(); banDow[i] = b.get(); banKind[i] = b.get(); }
        eA = new int[nEdges]; eB = new int[nEdges]; eLen10 = new int[nEdges];
        eW = new byte[nEdges]; eCat = new byte[nEdges]; eFlags = new byte[nEdges]; eH = new byte[nEdges]; eWt = new byte[nEdges];
        eBan = new short[nEdges]; eGeo = new int[nEdges]; eGeoN = new short[nEdges];
        for (int i = 0; i < nEdges; i++) {
            eA[i] = b.getInt(); eB[i] = b.getInt(); eLen10[i] = b.getInt();
            eW[i] = b.get(); eCat[i] = b.get(); eFlags[i] = b.get(); eH[i] = b.get(); eWt[i] = b.get(); b.get();
            eBan[i] = b.getShort(); eGeo[i] = b.getInt(); eGeoN[i] = b.getShort();
        }
        ptLat = new int[nPts]; ptLon = new int[nPts];
        for (int i = 0; i < nPts; i++) { ptLat[i] = b.getInt(); ptLon[i] = b.getInt(); }
        if (b.remaining() >= 4 + nNodes * 2 + nEdges * 2 && b.get() == 'E' && b.get() == 'X' && b.get() == 'T' && b.get() == '1') {
            nodeZ10 = new int[nNodes];
            for (int i = 0; i < nNodes; i++) nodeZ10[i] = b.getShort() & 0xffff;
            eGrade = new byte[nEdges]; b.get(eGrade);
            eCurve = new byte[nEdges]; b.get(eCurve);
        } else { nodeZ10 = null; eGrade = null; eCurve = null; }
        int[] deg = new int[nNodes + 1];
        for (int i = 0; i < nEdges; i++) { deg[eA[i]]++; deg[eB[i]]++; }
        adjStart = new int[nNodes + 1];
        for (int i = 0; i < nNodes; i++) adjStart[i + 1] = adjStart[i] + deg[i];
        adj = new int[adjStart[nNodes]];
        int[] fill = new int[nNodes];
        for (int i = 0; i < nEdges; i++) {
            adj[adjStart[eA[i]] + fill[eA[i]]++] = i;
            adj[adjStart[eB[i]] + fill[eB[i]]++] = i;
        }
    }

    public static int u(byte v) { return v & 0xff; }

    /** 区間のいちばん急な勾配（%）。データが無ければ 0 */
    public double gradePct(int e) { return eGrade == null ? 0 : u(eGrade[e]) / 2.0; }
    /** 区間の100mあたりの曲がり（度）。データが無ければ 0 */
    public int curve(int e) { return eCurve == null ? 0 : u(eCurve[e]); }
    /** 点の標高（m）。データが無ければ NaN */
    public double z(int node) { return nodeZ10 == null ? Double.NaN : nodeZ10[node] / 10.0; }

    /** 2点間の距離（m）。緯度経度は度 */
    public static double meters(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371008.8, p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * R * Math.asin(Math.sqrt(h));
    }

    // ───────── 近くの区間を速く探すための升目（約500m。最初に使うときに作る） ─────────
    static final double CELL = 0.005;
    private java.util.HashMap<Long, int[]> grid;

    private static long key(int cx, int cy) { return ((long) cx << 32) ^ (cy & 0xffffffffL); }

    private synchronized java.util.HashMap<Long, int[]> grid() {
        if (grid != null) return grid;
        java.util.HashMap<Long, java.util.ArrayList<Integer>> tmp = new java.util.HashMap<>();
        for (int e = 0; e < nEdges; e++) {
            int s = eGeo[e], c = eGeoN[e];
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            for (int j = 0; j < c; j++) {
                int cx = (int) Math.floor(ptLon[s + j] / 1e6 / CELL), cy = (int) Math.floor(ptLat[s + j] / 1e6 / CELL);
                minX = Math.min(minX, cx); maxX = Math.max(maxX, cx); minY = Math.min(minY, cy); maxY = Math.max(maxY, cy);
            }
            for (int cx = minX; cx <= maxX; cx++) for (int cy = minY; cy <= maxY; cy++)
                tmp.computeIfAbsent(key(cx, cy), k -> new java.util.ArrayList<>()).add(e);
        }
        java.util.HashMap<Long, int[]> out = new java.util.HashMap<>();
        for (java.util.Map.Entry<Long, java.util.ArrayList<Integer>> en : tmp.entrySet()) {
            int[] a = new int[en.getValue().size()];
            for (int i = 0; i < a.length; i++) a[i] = en.getValue().get(i);
            out.put(en.getKey(), a);
        }
        grid = out;
        return grid;
    }

    /** (lat,lon) から r メートル以内にかかる升目の区間（重複あり） */
    private java.util.List<int[]> cellsNear(double lat, double lon, double r) {
        java.util.HashMap<Long, int[]> gr = grid();
        double dLat = r / 110540.0, dLon = r / (111320.0 * Math.cos(Math.toRadians(lat)));
        int x0 = (int) Math.floor((lon - dLon) / CELL), x1 = (int) Math.floor((lon + dLon) / CELL);
        int y0 = (int) Math.floor((lat - dLat) / CELL), y1 = (int) Math.floor((lat + dLat) / CELL);
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int cx = x0; cx <= x1; cx++) for (int cy = y0; cy <= y1; cy++) { int[] a = gr.get(key(cx, cy)); if (a != null) out.add(a); }
        return out;
    }

    /** いちばん近い点（車が通れる区間の端の点。3km 以内を探す） */
    public int nearestNode(double lat, double lon, Vehicle v) {
        int best = -1; double bd = Double.MAX_VALUE;
        for (double r : new double[]{300, 3000}) {
            for (int[] a : cellsNear(lat, lon, r)) for (int e : a) {
                if (!v.allows(this, e)) continue;
                for (int n : new int[]{eA[e], eB[e]}) {
                    double d = meters(lat, lon, nodeLat[n] / 1e6, nodeLon[n] / 1e6);
                    if (d < bd) { bd = d; best = n; }
                }
            }
            if (best >= 0) break;
        }
        return best;
    }

    /** 道の上の「ここ」：近くの区間に垂線を下ろした点と、そこから区間の両端までの道のり */
    public static final class Snap {
        public int edge = -1;
        public double lat, lon;               // 区間の上の点
        public double toA, toB;               // そこから端 A・端 B までの道のり（m）
        public java.util.List<double[]> pathA = new java.util.ArrayList<>(), pathB = new java.util.ArrayList<>();  // 点→端A／点→端B の線
        public double dist;                   // 元の位置から区間までの距離（m）
    }

    /** (lat,lon) にいちばん近い、車が通れる区間の上の点（maxR メートル以内。無ければ null） */
    public Snap snap(double lat, double lon, Vehicle v, double maxR) {
        Snap best = null;
        double k = 111320 * Math.cos(Math.toRadians(lat));
        for (int[] a : cellsNear(lat, lon, maxR)) for (int e : a) {
            if (best != null && best.edge == e) continue;
            if (!v.allows(this, e)) continue;
            int s = eGeo[e], c = eGeoN[e];
            for (int j = 0; j + 1 < c; j++) {
                double ax = (ptLon[s + j] / 1e6 - lon) * k, ay = (ptLat[s + j] / 1e6 - lat) * 110540;
                double bx = (ptLon[s + j + 1] / 1e6 - lon) * k, by = (ptLat[s + j + 1] / 1e6 - lat) * 110540;
                double vx = bx - ax, vy = by - ay, l2 = vx * vx + vy * vy;
                double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * vx + ay * vy) / l2));
                double d = Math.hypot(ax + t * vx, ay + t * vy);
                if (d <= maxR && (best == null || d < best.dist - 1e-9)) {
                    if (best == null) best = new Snap();
                    best.edge = e; best.dist = d;
                    best.lat = (ptLat[s + j] + (ptLat[s + j + 1] - ptLat[s + j]) * t) / 1e6;
                    best.lon = (ptLon[s + j] + (ptLon[s + j + 1] - ptLon[s + j]) * t) / 1e6;
                    best.toA = j;   // 一時的に「どの線分か」と t を入れておく
                    best.toB = t;
                }
            }
        }
        if (best == null) return null;
        int e = best.edge, s = eGeo[e], c = eGeoN[e], j = (int) best.toA;
        double[] P = {best.lat, best.lon};
        best.pathA.add(P);
        double accA = 0, px = best.lat, py = best.lon;
        for (int q = j; q >= 0; q--) {
            double la = ptLat[s + q] / 1e6, lo = ptLon[s + q] / 1e6;
            accA += meters(px, py, la, lo); best.pathA.add(new double[]{la, lo}); px = la; py = lo;
        }
        best.pathB.add(P);
        double accB = 0; px = best.lat; py = best.lon;
        for (int q = j + 1; q < c; q++) {
            double la = ptLat[s + q] / 1e6, lo = ptLon[s + q] / 1e6;
            accB += meters(px, py, la, lo); best.pathB.add(new double[]{la, lo}); px = la; py = lo;
        }
        // 線の長さの合計と区間の長さの比で合わせる
        double sum = accA + accB, L = eLen10[e] / 10.0;
        best.toA = sum > 0 ? accA * L / sum : 0; best.toB = sum > 0 ? accB * L / sum : 0;
        return best;
    }

    /**
     * 走った跡（GPS の点の並び）を区間に当てはめる。進む向きが区間の向き（どちら向きでも）と40度以内で、
     * 25m 以内のいちばん近い区間。当てはまった区間の番号を返す
     */
    public java.util.Set<Integer> matchTrack(java.util.List<double[]> pts) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        for (int i = 1; i < pts.size(); i++) {
            double[] p0 = pts.get(i - 1), p1 = pts.get(i);
            if (p0 == null || p1 == null) continue;
            double dm = meters(p0[0], p0[1], p1[0], p1[1]);
            if (dm < 5 || dm > 400) continue;
            double k = Math.cos(Math.toRadians(p1[0]));
            double brg = Math.atan2(p1[0] - p0[0], (p1[1] - p0[1]) * k);
            double mla = (p0[0] + p1[0]) / 2, mlo = (p0[1] + p1[1]) / 2;
            int best = -1; double bd = 25;
            for (int[] a : cellsNear(mla, mlo, 25)) for (int e : a) {
                double d = distToEdge(e, mla, mlo);
                if (d >= bd) continue;
                double eb = segBearing(e, mla, mlo);
                double diff = Math.abs(((eb - brg) % Math.PI + 1.5 * Math.PI) % Math.PI - Math.PI / 2);   // 向きは前後どちらでもよい
                if (diff > Math.toRadians(40)) continue;
                bd = d; best = e;
            }
            if (best >= 0) out.add(best);
        }
        return out;
    }

    /** 区間 e の、(lat,lon) にいちばん近い線分の向き（ラジアン） */
    double segBearing(int e, double lat, double lon) {
        double k = 111320 * Math.cos(Math.toRadians(lat)), bd = Double.MAX_VALUE, brg = 0;
        int s = eGeo[e], c = eGeoN[e];
        for (int j = 0; j + 1 < c; j++) {
            double ax = (ptLon[s + j] / 1e6 - lon) * k, ay = (ptLat[s + j] / 1e6 - lat) * 110540;
            double bx = (ptLon[s + j + 1] / 1e6 - lon) * k, by = (ptLat[s + j + 1] / 1e6 - lat) * 110540;
            double vx = bx - ax, vy = by - ay, l2 = vx * vx + vy * vy;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * vx + ay * vy) / l2));
            double d = Math.hypot(ax + t * vx, ay + t * vy);
            if (d < bd) { bd = d; brg = Math.atan2(vy, vx); }
        }
        return brg;
    }

    /** (lat,lon) から r メートル以内を通る区間 */
    public java.util.List<Integer> edgesNear(double lat, double lon, double r) {
        java.util.Set<Integer> out = new java.util.LinkedHashSet<>();
        for (int[] a : cellsNear(lat, lon, r)) for (int e : a) if (!out.contains(e) && distToEdge(e, lat, lon) <= r) out.add(e);
        return new java.util.ArrayList<>(out);
    }

    /** (lat,lon) と区間 e の線のいちばん近い距離（m） */
    public double distToEdge(int e, double lat, double lon) {
        double k = 111320 * Math.cos(Math.toRadians(lat)), best = Double.MAX_VALUE;
        int s = eGeo[e], c = eGeoN[e];
        for (int j = 0; j + 1 < c; j++) {
            double ax = (ptLon[s + j] / 1e6 - lon) * k, ay = (ptLat[s + j] / 1e6 - lat) * 110540;
            double bx = (ptLon[s + j + 1] / 1e6 - lon) * k, by = (ptLat[s + j + 1] / 1e6 - lat) * 110540;
            if (Math.abs(ax) > 2000 && Math.abs(bx) > 2000) return Double.MAX_VALUE;
            double vx = bx - ax, vy = by - ay, l2 = vx * vx + vy * vy;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * vx + ay * vy) / l2));
            best = Math.min(best, Math.hypot(ax + t * vx, ay + t * vy));
        }
        return best;
    }

    /** (lat,lon) にいちばん近い区間（r メートル以内。無ければ -1） */
    public int nearestEdge(double lat, double lon, double r) {
        int best = -1; double bd = r;
        for (int[] a : cellsNear(lat, lon, r)) for (int e : a) {
            double d = distToEdge(e, lat, lon);
            if (d <= bd) { bd = d; best = e; }
        }
        return best;
    }

    /** 区間 e の、点 node の側から外へ向かう向き（ラジアン。東=0、北=π/2） */
    public double bearingFrom(int e, int node) {
        int st = eGeo[e], n = eGeoN[e];
        int p0, p1;
        if (eA[e] == node) { p0 = st; p1 = st + Math.min(n - 1, 2); }
        else { p0 = st + n - 1; p1 = st + Math.max(0, n - 3); }
        double k = Math.cos(Math.toRadians(ptLat[p0] / 1e6));
        return Math.atan2(ptLat[p1] - ptLat[p0], (ptLon[p1] - ptLon[p0]) * k);
    }

    /**
     * 「この道を通らない」用：区間 e から、同じ種類の道（国道・県道は同じ種類、それ以外は同じ道幅）を
     * まっすぐ（曲がりが45度以内）たどれるだけ、両側にそれぞれ maxEach メートルまで集める
     */
    public java.util.Set<Integer> roadChain(int e0, double maxEach) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        out.add(e0);
        int cat0 = u(eCat[e0]), w0 = u(eW[e0]);
        boolean byCat = cat0 == CAT_KOKUDO || cat0 == CAT_KENDO;
        for (int side = 0; side < 2; side++) {
            int prev = e0, node = side == 0 ? eA[e0] : eB[e0];
            double acc = 0;
            while (acc < maxEach) {
                double in = bearingFrom(prev, node) + Math.PI;   // 来た向き
                int best = -1; double bestTurn = Math.toRadians(45);
                for (int k = adjStart[node]; k < adjStart[node + 1]; k++) {
                    int e = adj[k];
                    if (e == prev || out.contains(e)) continue;
                    if (byCat ? u(eCat[e]) != cat0 : u(eW[e]) != w0) continue;
                    double d = Math.abs(((bearingFrom(e, node) - in) % (2 * Math.PI) + 3 * Math.PI) % (2 * Math.PI) - Math.PI);
                    if (d < bestTurn) { bestTurn = d; best = e; }
                }
                if (best < 0) break;
                out.add(best);
                acc += eLen10[best] / 10.0;
                node = eA[best] == node ? eB[best] : eA[best];
                prev = best;
            }
        }
        return out;
    }
}
