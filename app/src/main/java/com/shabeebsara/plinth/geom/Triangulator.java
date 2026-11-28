package com.shabeebsara.plinth.geom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ear-clipping triangulation of a simple polygon with optional holes.
 * Vertex indices: outer ring first (0..n-1), then each hole in order.
 */
public final class Triangulator {
    private Triangulator() {}

    public static double signedArea(double[][] ring) {
        double a = 0;
        int n = ring.length;
        for (int i = 0; i < n; i++) {
            double[] p = ring[i], q = ring[(i + 1) % n];
            a += p[0] * q[1] - q[0] * p[1];
        }
        return a / 2;
    }

    /** Returns flat triangle index list. */
    public static int[] triangulate(double[][] outer, List<double[][]> holes) {
        List<double[]> pts = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        int base = 0;
        // outer ring CCW
        List<Integer> outerIdx = new ArrayList<>();
        for (int i = 0; i < outer.length; i++) {
            pts.add(outer[i]);
            outerIdx.add(i);
        }
        if (signedArea(outer) < 0) Collections.reverse(outerIdx);
        base = outer.length;

        List<List<Integer>> holeRings = new ArrayList<>();
        if (holes != null) {
            for (double[][] h : holes) {
                if (h.length < 3) { base += h.length; for (double[] p : h) pts.add(p); continue; }
                List<Integer> r = new ArrayList<>();
                for (int i = 0; i < h.length; i++) {
                    pts.add(h[i]);
                    r.add(base + i);
                }
                if (signedArea(h) > 0) Collections.reverse(r); // holes CW
                holeRings.add(r);
                base += h.length;
            }
        }

        List<Integer> poly = new ArrayList<>(outerIdx);
        // bridge holes, rightmost first
        final List<double[]> P = pts;
        Collections.sort(holeRings, (a, b) -> Double.compare(maxX(P, b), maxX(P, a)));
        for (List<Integer> h : holeRings) {
            poly = bridge(P, poly, h);
        }
        ids.addAll(poly);
        return earClip(P, ids);
    }

    private static double maxX(List<double[]> P, List<Integer> ring) {
        double m = -Double.MAX_VALUE;
        for (int i : ring) m = Math.max(m, P.get(i)[0]);
        return m;
    }

    private static List<Integer> bridge(List<double[]> P, List<Integer> poly, List<Integer> hole) {
        // hole vertex with max x
        int hi = 0;
        for (int i = 1; i < hole.size(); i++)
            if (P.get(hole.get(i))[0] > P.get(hole.get(hi))[0]) hi = i;
        double[] M = P.get(hole.get(hi));
        // ray to +x, find closest intersecting edge
        double bestX = Double.MAX_VALUE;
        int bestEdge = -1;
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            double[] a = P.get(poly.get(i)), b = P.get(poly.get((i + 1) % n));
            if ((a[1] > M[1]) == (b[1] > M[1]) && !(a[1] == M[1] || b[1] == M[1])) continue;
            if (Math.abs(b[1] - a[1]) < 1e-15) {
                if (Math.abs(a[1] - M[1]) < 1e-12) {
                    double x = Math.min(a[0], b[0]);
                    if (x >= M[0] && x < bestX) { bestX = x; bestEdge = i; }
                }
                continue;
            }
            double t = (M[1] - a[1]) / (b[1] - a[1]);
            if (t < -1e-12 || t > 1 + 1e-12) continue;
            double x = a[0] + t * (b[0] - a[0]);
            if (x >= M[0] - 1e-12 && x < bestX) { bestX = x; bestEdge = i; }
        }
        int conn;
        if (bestEdge < 0) {
            // fallback: nearest vertex
            conn = 0;
            double bd = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double[] p = P.get(poly.get(i));
                double d = (p[0] - M[0]) * (p[0] - M[0]) + (p[1] - M[1]) * (p[1] - M[1]);
                if (d < bd) { bd = d; conn = i; }
            }
        } else {
            int ia = bestEdge, ib = (bestEdge + 1) % n;
            double[] a = P.get(poly.get(ia)), b = P.get(poly.get(ib));
            conn = a[0] > b[0] ? ia : ib;
            double[] Pp = P.get(poly.get(conn));
            double[] I = new double[]{bestX, M[1]};
            // check reflex vertices inside triangle M, I, Pp
            double bestAng = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (i == conn) continue;
                double[] q = P.get(poly.get(i));
                if (pointInTri(q, M, I, Pp) && isReflex(P, poly, i)) {
                    double ang = Math.abs(Math.atan2(q[1] - M[1], q[0] - M[0]));
                    if (ang < bestAng) { bestAng = ang; conn = i; }
                }
            }
        }
        List<Integer> out = new ArrayList<>(n + hole.size() + 2);
        for (int i = 0; i <= conn; i++) out.add(poly.get(i));
        for (int k = 0; k <= hole.size(); k++) out.add(hole.get((hi + k) % hole.size()));
        out.add(poly.get(conn));
        for (int i = conn + 1; i < n; i++) out.add(poly.get(i));
        return out;
    }

    private static boolean isReflex(List<double[]> P, List<Integer> poly, int i) {
        int n = poly.size();
        double[] a = P.get(poly.get((i - 1 + n) % n)), b = P.get(poly.get(i)), c = P.get(poly.get((i + 1) % n));
        return cross(a, b, c) <= 0;
    }

    private static double cross(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    private static boolean pointInTri(double[] p, double[] a, double[] b, double[] c) {
        double d1 = cross(a, b, p), d2 = cross(b, c, p), d3 = cross(c, a, p);
        boolean neg = d1 < 0 || d2 < 0 || d3 < 0;
        boolean pos = d1 > 0 || d2 > 0 || d3 > 0;
        return !(neg && pos);
    }

    private static int[] earClip(List<double[]> P, List<Integer> poly) {
        List<Integer> V = new ArrayList<>(poly);
        int n = V.size();
        int[] out = new int[Math.max(0, (n - 2) * 3)];
        int o = 0;
        int guard = 0;
        int i = 0;
        while (V.size() > 3 && guard < 100000) {
            guard++;
            int m = V.size();
            boolean clipped = false;
            for (int k = 0; k < m; k++) {
                int ip = (i + k) % m;
                int ia = (ip - 1 + m) % m, ic = (ip + 1) % m;
                double[] a = P.get(V.get(ia)), b = P.get(V.get(ip)), c = P.get(V.get(ic));
                double cr = cross(a, b, c);
                if (cr <= 1e-18) continue; // reflex or degenerate
                boolean ok = true;
                for (int j = 0; j < m; j++) {
                    if (j == ia || j == ip || j == ic) continue;
                    int vj = V.get(j);
                    if (vj == V.get(ia) || vj == V.get(ip) || vj == V.get(ic)) continue;
                    double[] q = P.get(vj);
                    if (strictlyInTri(q, a, b, c)) { ok = false; break; }
                }
                if (!ok) continue;
                if (o + 3 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2 + 3);
                out[o++] = V.get(ia);
                out[o++] = V.get(ip);
                out[o++] = V.get(ic);
                V.remove(ip);
                i = ip % Math.max(1, V.size());
                clipped = true;
                break;
            }
            if (!clipped) {
                // remove degenerate vertex or force-clip to guarantee progress
                int m2 = V.size();
                int rem = -1;
                for (int k = 0; k < m2; k++) {
                    double[] a = P.get(V.get((k - 1 + m2) % m2)), b = P.get(V.get(k)), c = P.get(V.get((k + 1) % m2));
                    if (Math.abs(cross(a, b, c)) <= 1e-18) { rem = k; break; }
                }
                if (rem >= 0) {
                    V.remove(rem);
                } else {
                    int ia = (i - 1 + m2) % m2, ic = (i + 1) % m2;
                    if (o + 3 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2 + 3);
                    out[o++] = V.get(ia);
                    out[o++] = V.get(i % m2);
                    out[o++] = V.get(ic);
                    V.remove(i % m2);
                }
                i = 0;
            }
        }
        if (V.size() == 3) {
            double[] a = P.get(V.get(0)), b = P.get(V.get(1)), c = P.get(V.get(2));
            if (Math.abs(cross(a, b, c)) > 1e-18) {
                if (o + 3 > out.length) out = java.util.Arrays.copyOf(out, out.length + 3);
                out[o++] = V.get(0);
                out[o++] = V.get(1);
                out[o++] = V.get(2);
            }
        }
        return java.util.Arrays.copyOf(out, o);
    }

    private static boolean strictlyInTri(double[] p, double[] a, double[] b, double[] c) {
        double d1 = cross(a, b, p), d2 = cross(b, c, p), d3 = cross(c, a, p);
        double e = 1e-14;
        return d1 > e && d2 > e && d3 > e;
    }

    /** Point in polygon (even-odd) test, 2D. */
    public static boolean pointInRing(double[] p, double[][] ring) {
        boolean in = false;
        int n = ring.length;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double[] a = ring[i], b = ring[j];
            if ((a[1] > p[1]) != (b[1] > p[1])) {
                double x = (b[0] - a[0]) * (p[1] - a[1]) / (b[1] - a[1]) + a[0];
                if (p[0] < x) in = !in;
            }
        }
        return in;
    }
}
