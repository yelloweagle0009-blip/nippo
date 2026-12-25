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

        // 回り道：12/24、南アルプス市の県道（幅19.5m以上）の34mの区間に、交差点の右左折レーンの一方通行が乗ってしまい、
        // 東へ行けずに北へ1km回り道した。まっすぐ300mの所が450m以内で行けること
        {
            int s = g.nearestNode(35.63668, 138.49888, truck), t = g.nearestNode(35.63676, 138.50225, truck);
            Router.Route rt = r.route(s, t, truck);
            ok(rt != null && rt.meters < 450, String.format(Locale.ROOT, "幹線道路の短い区間で回り道しない（まっすぐ約300mの所が %.0fm）", rt == null ? -1 : rt.meters));
            int wide = 0;
            for (int e = 0; e < g.nEdges; e++) if ((g.eFlags[e] & 3) != 0 && Graph.u(g.eW[e]) >= Graph.W_13_195) wide++;
            System.out.println("  幅13m以上で一方通行の区間：" + wide);
        }

        // 候補：南アルプス市役所 → 富士河口湖町勝山の南部。2本以上で、重なりが6割未満。精進湖線を通る候補と、通らない候補がある
        {
            int s = g.nearestNode(35.60840, 138.46500, truck), t = g.nearestNode(35.47860, 138.73030, truck);
            long t0 = System.nanoTime();
            List<Router.Route> cs = r.alternatives(s, t, truck, 3);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            ok(cs.size() >= 2, "道順の候補が2本以上（" + cs.size() + "本、" + ms + "ms）");
            boolean viaShoji = false, notShoji = false;
            for (int k = 0; k < cs.size(); k++) {
                Router.Route rk = cs.get(k);
                double near = 1e9;
                for (double[] p : rk.line) near = Math.min(near, Graph.meters(p[0], p[1], 35.53524, 138.598192));
                if (near < 200) viaShoji = true; else notShoji = true;
                for (int j = 0; j < k; j++) ok(r.shared(cs.get(j), rk) < 0.6 * rk.meters, "候補" + (j + 1) + "と候補" + (k + 1) + "の重なりが6割未満");
                System.out.printf(Locale.ROOT, "  候補%d %.1fkm（精進湖線の点まで %.0fm）%n", k + 1, rk.meters / 1000, near);
            }
            ok(viaShoji && notShoji, "精進湖線を通る候補と通らない候補の両方がある");
            // この道を通らない：精進湖線の点から同じ国道を前後3kmずつ外すと、精進湖線を通らない
            int e0 = g.nearestEdge(35.53524, 138.598192, 40);
            java.util.Set<Integer> chain = g.roadChain(e0, 3000);
            double len = 0; for (int e : chain) len += g.eLen10[e] / 10.0;
            ok(len > 3000, String.format(Locale.ROOT, "「この道を通らない」で同じ道を %.1fkm 外せる（%d区間）", len / 1000, chain.size()));
            Vehicle tv = new Vehicle(); tv.blocked.addAll(chain);
            Router.Route ra = r.route(s, t, tv);
            double near = 1e9;
            if (ra != null) for (double[] p : ra.line) near = Math.min(near, Graph.meters(p[0], p[1], 35.53524, 138.598192));
            ok(ra != null && near > 1000, String.format(Locale.ROOT, "精進湖線を外すと、別の道を通る（%.1fkm、精進湖線の点まで %.0fm）", ra == null ? -1 : ra.meters / 1000, near));
            // 経由地：御坂みちの入口を通る
            Router.Route rv = r.routeVia(new int[]{s, g.nearestNode(35.61614, 138.69351, truck), t}, truck);
            double nv = 1e9;
            if (rv != null) for (double[] p : rv.line) nv = Math.min(nv, Graph.meters(p[0], p[1], 35.61614, 138.69351));
            ok(rv != null && nv < 100, String.format(Locale.ROOT, "経由地（御坂みちの入口）を通る（%.1fkm、経由地まで %.0fm）", rv == null ? -1 : rv.meters / 1000, nv));
        }
        // 標高：国土地理院の標高 API（getelevation.php、1m レーザ）で確かめた値と、いちばん近い道の点の標高を比べる
        {
            ok(g.nodeZ10 != null, "標高・坂・カーブのデータが入っている");
            if (g.nodeZ10 != null) {
                double[][] zs = {{35.66655, 138.56850, 274.6, 15}, {35.49830, 138.76850, 857, 15}, {35.60840, 138.46500, 286, 15}};
                String[] zn = {"甲府駅", "河口湖駅", "南アルプス市役所"};
                for (int i = 0; i < zs.length; i++) {
                    int n = g.nearestNode(zs[i][0], zs[i][1], truck);
                    double d = Graph.meters(zs[i][0], zs[i][1], g.nodeLat[n] / 1e6, g.nodeLon[n] / 1e6);
                    ok(Math.abs(g.z(n) - zs[i][2]) <= zs[i][3], String.format(Locale.ROOT, "%sのそばの道の標高 %.1fm（国土地理院 %.1fm、点まで %.0fm）", zn[i], g.z(n), zs[i][2], d));
                }
                int s = g.nearestNode(35.60840, 138.46500, truck), t = g.nearestNode(35.47860, 138.73030, truck);
                for (int pass = 0; pass < 2; pass++) {
                    Vehicle tv = new Vehicle(); tv.avoidSteep = pass == 1;
                    List<Router.Route> cs = r.alternatives(s, t, tv, 3);
                    for (int k = 0; k < cs.size(); k++) {
                        Router.Route rk = cs.get(k);
                        double[] cl = Router.climb(g, rk);
                        double near = 1e9;
                        for (double[] p : rk.line) near = Math.min(near, Graph.meters(p[0], p[1], 35.53524, 138.598192));
                        System.out.printf(Locale.ROOT, "  坂を%s 候補%d %.1fkm 上り%.0fm 下り%.0fm 最大%.1f%% 最高%.0fm 6%%以上%.1fkm 9%%以上%.1fkm（精進湖線の点まで %.0fm）%n",
                                pass == 1 ? "避ける" : "見ない", k + 1, rk.meters / 1000, cl[0], cl[1], cl[2], cl[3], cl[4] / 1000, cl[5] / 1000, near);
                    }
                }
                int steep = 0; for (int e = 0; e < g.nEdges; e++) if (g.gradePct(e) >= 15 && (g.eFlags[e] & 48) == 0 && Graph.u(g.eW[e]) >= 3) steep++;
                System.out.println("  幅5.5m以上で勾配15%以上の区間（多すぎるなら標高の計算がおかしい）：" + steep);
            }
        }
        System.out.println(ng == 0 ? "合格" : "不合格 " + ng + " 件");
        System.exit(ng == 0 ? 0 : 1);
    }
}
