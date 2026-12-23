import jp.michi.core.Graph;
import jp.michi.core.Router;
import jp.michi.core.Vehicle;

import java.io.FileInputStream;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/** 道のデータと道順探しの試験。1つでも NG があれば終了コード1 */
public class CoreTest {
    static int ng = 0;
    static void ok(boolean c, String s) { System.out.println((c ? "OK  " : "NG  ") + s); if (!c) ng++; }

    public static void main(String[] a) throws Exception {
        Graph g = new Graph(new FileInputStream(a[0]));
        System.out.printf(Locale.ROOT, "点 %d / 区間 %d / 線の点 %d / 規制の種類 %d%n", g.nNodes, g.nEdges, g.nPts, g.nBans);
        ok(g.nEdges > 10000, "区間が1万より多い");

        // つながり：いちばん大きな塊に入る点の割合
        int[] comp = new int[g.nNodes]; java.util.Arrays.fill(comp, -1);
        int best = 0, nc = 0;
        for (int s = 0; s < g.nNodes; s++) {
            if (comp[s] >= 0) continue;
            int size = 0; ArrayDeque<Integer> q = new ArrayDeque<>(); q.add(s); comp[s] = nc;
            while (!q.isEmpty()) {
                int u = q.poll(); size++;
                for (int k = g.adjStart[u]; k < g.adjStart[u + 1]; k++) {
                    int e = g.adj[k], w = g.eA[e] == u ? g.eB[e] : g.eA[e];
                    if (comp[w] < 0) { comp[w] = nc; q.add(w); }
                }
            }
            best = Math.max(best, size); nc++;
        }
        System.out.printf(Locale.ROOT, "いちばん大きな塊：%.1f%%（塊 %d 個）%n", 100.0 * best / g.nNodes, nc);
        ok(best > g.nNodes * 0.8, "点の8割以上が1つにつながっている（タイルの境目でも切れていない）");

        Vehicle truck = new Vehicle();
        Vehicle car = new Vehicle(); car.large = false; car.avoidNarrow = false; car.heightM = 1.5; car.weightT = 1;
        Router r = new Router(g);
        double[][] cases = {
                {35.66655, 138.56850, 35.49830, 138.76850},   // 甲府駅 → 河口湖駅
                {35.60840, 138.46500, 35.66655, 138.56850},   // 南アルプス市役所 → 甲府駅
                {35.49830, 138.76850, 35.60840, 138.46500},   // 河口湖駅 → 南アルプス市役所
        };
        String[] names = {"甲府駅→河口湖駅", "南アルプス市役所→甲府駅", "河口湖駅→南アルプス市役所"};
        for (int i = 0; i < cases.length; i++) {
            double[] c = cases[i];
            int s = g.nearestNode(c[0], c[1], truck), t = g.nearestNode(c[2], c[3], truck);
            long t0 = System.nanoTime();
            Router.Route rt = r.route(s, t, truck);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            ok(rt != null, names[i] + "：トラックの道順が見つかる（" + ms + "ms）");
            if (rt == null) continue;
            double[] km = new double[6]; int wrong = 0, ban = 0, tooLow = 0;
            for (int k = 0; k < rt.edges.size(); k++) {
                int e = rt.edges.get(k);
                km[Graph.u(g.eW[e])] += g.eLen10[e] / 10000.0;
                if (!Vehicle.dirOk(g, e, rt.forward.get(k))) wrong++;
                if (g.eBan[e] > 0 && (g.banKind[g.eBan[e]] == 1 || g.banKind[g.eBan[e]] == 2)) ban++;
                int h = Graph.u(g.eH[e]); if (h > 0 && h < 39) tooLow++;
            }
            System.out.printf(Locale.ROOT, "  距離 %.1fkm　道幅別km：不明%.1f 3m未満%.1f 3-5.5m%.1f 5.5-13m%.1f 13-19.5m%.1f 19.5m以上%.1f%n",
                    rt.meters / 1000, km[0], km[1], km[2], km[3], km[4], km[5]);
            ok(km[1] == 0, names[i] + "：3m未満の道を通らない");
            ok(wrong == 0, names[i] + "：一方通行を逆に走らない");
            ok(ban == 0, names[i] + "：大型車の通行止めを通らない");
            ok(tooLow == 0, names[i] + "：3.9m未満の高さ制限を通らない");
            Router.Route rc = r.route(g.nearestNode(c[0], c[1], car), g.nearestNode(c[2], c[3], car), car);
            if (rc != null) {
                double narrow = 0;
                for (int e : rc.edges) { int w = Graph.u(g.eW[e]); if (w == 1 || w == 2) narrow += g.eLen10[e] / 10000.0; }
                System.out.printf(Locale.ROOT, "  （比べる：普通車の道順 %.1fkm、うち5.5m未満の道 %.1fkm → トラックは %.1fkm）%n",
                        rc.meters / 1000, narrow, km[1] + km[2]);
            }
            List<double[]> wps = Router.waypoints(rt, 9);
            ok(wps.size() <= 9, names[i] + "：経由地は9か所以内（" + wps.size() + "か所）");
            System.out.println("  " + Router.googleUrl(c[0], c[1], c[2], c[3], wps, true));
        }

        // 一方通行の向き：一方通行の区間を逆向きに通る道順を頼んでも、その区間を逆に使わない
        int tested = 0;
        for (int e = 0; e < g.nEdges && tested < 30; e++) {
            int f = g.eFlags[e];
            if ((f & 3) == 0 || !truck.allows(g, e)) continue;
            boolean fwdOnly = (f & 1) != 0;
            int s = fwdOnly ? g.eB[e] : g.eA[e], t = fwdOnly ? g.eA[e] : g.eB[e];
            Router.Route rt = r.route(s, t, truck);
            tested++;
            if (rt == null) continue;
            for (int k = 0; k < rt.edges.size(); k++)
                if (!Vehicle.dirOk(g, rt.edges.get(k), rt.forward.get(k))) { ok(false, "一方通行の逆走 区間" + rt.edges.get(k)); break; }
        }
        ok(tested > 0, "一方通行の区間を逆向きに頼む試験を " + tested + " 件した");
        System.out.println(ng == 0 ? "合格" : "不合格 " + ng + " 件");
        System.exit(ng == 0 ? 0 : 1);
    }
}
