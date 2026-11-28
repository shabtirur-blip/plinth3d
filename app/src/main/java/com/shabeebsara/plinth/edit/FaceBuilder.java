package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Triangulator;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Vertex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Planar topology: splits crossing edges, finds closed loops and turns them into faces.
 * This is what makes "draw lines, get faces" and "draw a rectangle on a wall to cut a window" work.
 */
public final class FaceBuilder {
    public static final double PLANE_TOL = 1e-4;

    private FaceBuilder() {}

    /** Snapshot of a face region in 2D plane coordinates. */
    public static final class Region {
        public final double[][] outer;
        public final List<double[][]> holes = new ArrayList<>();
        public final Material material, back;
        public final boolean frontAlongPlane;

        Region(Face f, Plane pl) {
            outer = Face.ring2D(pl, f.outer);
            for (List<Vertex> h : f.holes) holes.add(Face.ring2D(pl, h));
            material = f.material;
            back = f.backMaterial;
            frontAlongPlane = f.normal().dot(pl.normal) > 0;
        }

        boolean contains(double[] p) {
            if (!Triangulator.pointInRing(p, outer)) return false;
            for (double[][] h : holes) if (Triangulator.pointInRing(p, h)) return false;
            return true;
        }
    }

    public static boolean edgeInPlane(Edge e, Plane pl) {
        return pl.contains(e.a.p, PLANE_TOL) && pl.contains(e.b.p, PLANE_TOL);
    }

    public static boolean faceInPlane(Face f, Plane pl) {
        for (Vertex v : f.outer) if (!pl.contains(v.p, PLANE_TOL)) return false;
        return true;
    }

    /**
     * Call after adding edges that lie in {@code plane}. Splits intersections, splits existing
     * coplanar faces crossed by the new edges and creates faces for newly closed loops.
     *
     * @param preferredNormal orientation for brand-new faces (null = plane normal)
     * @return the faces created
     */
    public static List<Face> imprint(Mesh mesh, Plane plane, Collection<Edge> newEdges, Vec3 preferredNormal) {
        List<Edge> work = new ArrayList<>();
        for (Edge e : newEdges) if (e != null && mesh.edges.contains(e) && edgeInPlane(e, plane)) work.add(e);
        if (work.isEmpty()) return new ArrayList<>();

        // 1) split intersections between new edges and every coplanar edge
        Set<Edge> fresh = splitIntersections(mesh, plane, work);

        // 2) find coplanar faces touched by the new edges
        List<Face> touched = new ArrayList<>();
        for (Face f : new ArrayList<>(mesh.faces)) {
            if (!faceInPlane(f, plane)) continue;
            boolean t = false;
            for (Edge e : fresh) {
                if (f.containsPoint(e.mid()) || f.usesVertex(e.a) || f.usesVertex(e.b)) {
                    t = true;
                    break;
                }
            }
            if (t) touched.add(f);
        }
        List<Region> regions = new ArrayList<>();
        for (Face f : touched) regions.add(new Region(f, plane));
        for (Face f : touched) mesh.removeFace(f);

        return buildFaces(mesh, plane, fresh, regions, preferredNormal, false);
    }

    /** After erasing edges: re-merge coplanar regions that were split by them. */
    public static List<Face> heal(Mesh mesh, Plane plane, List<Region> removedRegions) {
        if (removedRegions.isEmpty()) return new ArrayList<>();
        return buildFaces(mesh, plane, new HashSet<Edge>(), removedRegions, null, false);
    }

    /** Create faces for every closed loop of the given edges' planes (used after a DXF import). */
    public static int makeAllFaces(Mesh mesh, Collection<Edge> scope) {
        // group by horizontal planes (z level) - typical for plans
        Map<Long, List<Edge>> levels = new HashMap<>();
        List<Edge> other = new ArrayList<>();
        for (Edge e : scope) {
            if (Math.abs(e.a.p.z - e.b.p.z) < PLANE_TOL) {
                long k = Math.round(e.a.p.z / PLANE_TOL / 10);
                List<Edge> l = levels.get(k);
                if (l == null) levels.put(k, l = new ArrayList<>());
                l.add(e);
            } else other.add(e);
        }
        int made = 0;
        for (List<Edge> l : levels.values()) {
            Plane pl = new Plane(new Vec3(0, 0, l.get(0).a.p.z), Vec3.Z);
            Set<Edge> fresh = splitIntersections(mesh, pl, l);
            made += buildFaces(mesh, pl, fresh, new ArrayList<Region>(), Vec3.Z, true).size();
        }
        return made;
    }

    // ------------------------------------------------------------------

    private static List<Face> buildFaces(Mesh mesh, Plane plane, Set<Edge> fresh, List<Region> regions,
                                         Vec3 preferredNormal, boolean all) {
        List<Edge> planeEdges = new ArrayList<>();
        for (Edge e : mesh.edges) if (edgeInPlane(e, plane)) planeEdges.add(e);
        List<Cycle> cycles = findCycles(plane, planeEdges);
        List<Face> created = new ArrayList<>();
        boolean flipNew = preferredNormal != null && preferredNormal.dot(plane.normal) < 0;
        for (Cycle c : cycles) {
            if (c.area <= 1e-12) continue;
            double[] inside = c.interiorPoint();
            if (inside == null) continue;
            Region owner = null;
            for (Region r : regions) if (r.contains(inside)) { owner = r; break; }
            boolean hasFresh = false;
            if (owner == null && !all) {
                for (int i = 0; i < c.loop.size(); i++) {
                    Edge e = c.loop.get(i).edgeTo(c.loop.get((i + 1) % c.loop.size()));
                    if (fresh.contains(e)) { hasFresh = true; break; }
                }
                if (!hasFresh) continue;
            }
            List<Vertex> outer = new ArrayList<>(c.loop);
            List<List<Vertex>> holes = new ArrayList<>();
            for (Cycle h : c.holes) holes.add(new ArrayList<>(h.loop));
            boolean flip = owner != null ? !owner.frontAlongPlane : flipNew;
            // existing identical face? keep it
            Face ex = mesh.findFace(outer);
            if (ex != null) {
                if (ex.holes.size() != holes.size()) {
                    Material m = ex.material, b = ex.backMaterial;
                    boolean exFlip = ex.normal().dot(plane.normal) < 0;
                    mesh.removeFace(ex);
                    Face nf = addOriented(mesh, outer, holes, exFlip);
                    if (nf != null) { nf.material = m; nf.backMaterial = b; created.add(nf); }
                }
                continue;
            }
            Face f = addOriented(mesh, outer, holes, flip);
            if (f != null) {
                if (owner != null) {
                    f.material = owner.material;
                    f.backMaterial = owner.back;
                }
                created.add(f);
            }
        }
        return created;
    }

    private static Face addOriented(Mesh mesh, List<Vertex> outer, List<List<Vertex>> holes, boolean flip) {
        // cycles are CCW around plane normal; holes CW
        if (flip) {
            Collections.reverse(outer);
            for (List<Vertex> h : holes) Collections.reverse(h);
        }
        return mesh.addFace(outer, holes);
    }

    /** Splits every crossing / T-junction between work edges and the other coplanar edges. */
    static Set<Edge> splitIntersections(Mesh mesh, Plane plane, List<Edge> work) {
        Set<Edge> fresh = new LinkedHashSet<>(work);
        List<Edge> queue = new ArrayList<>(work);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 200000) {
            Edge ne = queue.remove(queue.size() - 1);
            if (!mesh.edges.contains(ne)) continue;
            boolean split = false;
            for (Edge oe : new ArrayList<>(mesh.edges)) {
                if (oe == ne || !mesh.edges.contains(oe) || !edgeInPlane(oe, plane)) continue;
                if (oe.has(ne.a) && oe.has(ne.b)) continue;
                double[] hit = intersect2D(plane, ne, oe);
                if (hit == null) continue;
                Vec3 p = plane.from2D(hit[0], hit[1]);
                // snap to the exact 3D position on the new edge
                p = ne.a.p.lerp(ne.b.p, hit[2]);
                boolean splitNe = hit[2] > 1e-6 && hit[2] < 1 - 1e-6 && p.dist(ne.a.p) > Mesh.MERGE_TOL && p.dist(ne.b.p) > Mesh.MERGE_TOL;
                boolean splitOe = hit[3] > 1e-6 && hit[3] < 1 - 1e-6 && p.dist(oe.a.p) > Mesh.MERGE_TOL && p.dist(oe.b.p) > Mesh.MERGE_TOL;
                if (!splitNe && !splitOe) continue;
                Vertex m = null;
                if (splitOe) {
                    Vertex a = oe.a, b = oe.b;
                    boolean wasFresh = fresh.remove(oe);
                    m = mesh.splitEdge(oe, splitNe ? p : (hit[2] < 0.5 ? ne.a.p : ne.b.p));
                    if (wasFresh) {
                        Edge x = a.edgeTo(m), y = m.edgeTo(b);
                        if (x != null) { fresh.add(x); queue.add(x); }
                        if (y != null) { fresh.add(y); queue.add(y); }
                    }
                }
                if (splitNe) {
                    Vertex a = ne.a, b = ne.b;
                    fresh.remove(ne);
                    Vertex mm = mesh.splitEdge(ne, m != null ? m.p : (hit[3] < 0.5 ? oe.a.p : oe.b.p));
                    Edge x = a.edgeTo(mm), y = mm.edgeTo(b);
                    if (x != null) { fresh.add(x); queue.add(x); }
                    if (y != null) { fresh.add(y); queue.add(y); }
                    split = true;
                    break;
                }
            }
            if (split) continue;
        }
        Set<Edge> live = new LinkedHashSet<>();
        for (Edge e : fresh) if (mesh.edges.contains(e)) live.add(e);
        return live;
    }

    /** Returns {x, y, tOnA, tOnB} or null. Handles proper crossings and T-junctions. */
    private static double[] intersect2D(Plane pl, Edge A, Edge B) {
        double[] a0 = pl.to2D(A.a.p), a1 = pl.to2D(A.b.p), b0 = pl.to2D(B.a.p), b1 = pl.to2D(B.b.p);
        double rx = a1[0] - a0[0], ry = a1[1] - a0[1];
        double sx = b1[0] - b0[0], sy = b1[1] - b0[1];
        double den = rx * sy - ry * sx;
        double la = Math.hypot(rx, ry), lb = Math.hypot(sx, sy);
        if (la < 1e-12 || lb < 1e-12) return null;
        double tol = Mesh.MERGE_TOL;
        if (Math.abs(den) < 1e-12 * la * lb) {
            // parallel: collinear overlap -> report endpoints of one lying inside the other
            double cross = (b0[0] - a0[0]) * ry - (b0[1] - a0[1]) * rx;
            if (Math.abs(cross) / la > tol) return null;
            double[][] cand = {b0, b1};
            for (int i = 0; i < 2; i++) {
                double[] c = cand[i];
                double t = ((c[0] - a0[0]) * rx + (c[1] - a0[1]) * ry) / (la * la);
                if (t * la > tol && (1 - t) * la > tol) return new double[]{c[0], c[1], t, i};
            }
            double[][] cand2 = {a0, a1};
            for (int i = 0; i < 2; i++) {
                double[] c = cand2[i];
                double u = ((c[0] - b0[0]) * sx + (c[1] - b0[1]) * sy) / (lb * lb);
                if (u * lb > tol && (1 - u) * lb > tol) return new double[]{c[0], c[1], i, u};
            }
            return null;
        }
        double qpx = b0[0] - a0[0], qpy = b0[1] - a0[1];
        double t = (qpx * sy - qpy * sx) / den;
        double u = (qpx * ry - qpy * rx) / den;
        double et = tol / la, eu = tol / lb;
        if (t < -et || t > 1 + et || u < -eu || u > 1 + eu) return null;
        t = Math.max(0, Math.min(1, t));
        u = Math.max(0, Math.min(1, u));
        return new double[]{a0[0] + rx * t, a0[1] + ry * t, t, u};
    }

    // ---------------- cycle finding ----------------

    static final class Cycle {
        final List<Vertex> loop;
        final double[][] ring;
        final double area; // signed
        final List<Cycle> holes = new ArrayList<>();
        int comp;

        Cycle(List<Vertex> loop, Plane pl) {
            this.loop = loop;
            this.ring = Face.ring2D(pl, loop);
            this.area = Triangulator.signedArea(ring);
        }

        double[] interiorPoint() {
            List<double[][]> hr = new ArrayList<>();
            for (Cycle h : holes) hr.add(h.ring);
            int[] tri = Triangulator.triangulate(ring, hr);
            List<double[]> all = new ArrayList<>();
            Collections.addAll(all, ring);
            for (double[][] h : hr) Collections.addAll(all, h);
            double best = -1;
            double[] bp = null;
            for (int i = 0; i + 2 < tri.length; i += 3) {
                double[] a = all.get(tri[i]), b = all.get(tri[i + 1]), c = all.get(tri[i + 2]);
                double ar = Math.abs((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]));
                if (ar > best) {
                    best = ar;
                    bp = new double[]{(a[0] + b[0] + c[0]) / 3, (a[1] + b[1] + c[1]) / 3};
                }
            }
            return bp;
        }
    }

    static List<Cycle> findCycles(Plane pl, List<Edge> edgesIn) {
        // prune dangling edges
        Set<Edge> es = new HashSet<>(edgesIn);
        Map<Vertex, List<Edge>> adj = new HashMap<>();
        for (Edge e : es) {
            add(adj, e.a, e);
            add(adj, e.b, e);
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<Vertex, List<Edge>> en : new ArrayList<>(adj.entrySet())) {
                if (en.getValue().size() == 1) {
                    Edge e = en.getValue().get(0);
                    es.remove(e);
                    adj.get(e.a).remove(e);
                    adj.get(e.b).remove(e);
                    changed = true;
                }
                if (en.getValue().isEmpty()) adj.remove(en.getKey());
            }
        }
        // sort outgoing by angle
        final Map<Vertex, double[]> pos = new HashMap<>();
        for (Vertex v : adj.keySet()) pos.put(v, pl.to2D(v.p));
        final Map<Vertex, List<Vertex>> out = new HashMap<>();
        for (Map.Entry<Vertex, List<Edge>> en : adj.entrySet()) {
            final Vertex v = en.getKey();
            List<Vertex> ns = new ArrayList<>();
            for (Edge e : en.getValue()) ns.add(e.other(v));
            final double[] pv = pos.get(v);
            Collections.sort(ns, (p, q) -> {
                double[] a = pos.get(p), b = pos.get(q);
                return Double.compare(Math.atan2(a[1] - pv[1], a[0] - pv[0]), Math.atan2(b[1] - pv[1], b[0] - pv[0]));
            });
            out.put(v, ns);
        }
        // union-find components
        Map<Vertex, Vertex> parent = new HashMap<>();
        for (Vertex v : adj.keySet()) parent.put(v, v);
        for (Edge e : es) union(parent, e.a, e.b);

        Set<Long> used = new HashSet<>();
        List<Cycle> cycles = new ArrayList<>();
        for (Vertex start : out.keySet()) {
            for (Vertex nb : out.get(start)) {
                long k = hk(start, nb);
                if (used.contains(k)) continue;
                List<Vertex> loop = new ArrayList<>();
                Vertex u = start, v = nb;
                int guard = 0;
                boolean ok = true;
                while (guard++ < 100000) {
                    long kk = hk(u, v);
                    if (used.contains(kk)) { ok = (u == start && v == nb); break; }
                    used.add(kk);
                    loop.add(u);
                    List<Vertex> ns = out.get(v);
                    int idx = ns.indexOf(u);
                    Vertex w = ns.get((idx - 1 + ns.size()) % ns.size());
                    u = v;
                    v = w;
                }
                if (!ok || loop.size() < 3) continue;
                // a loop visiting a vertex twice (bridged by a single edge) - keep as is
                Cycle c = new Cycle(loop, pl);
                c.comp = find(parent, start).id;
                cycles.add(c);
            }
        }
        // assign holes: negative cycles into smallest containing positive cycle of another component
        List<Cycle> pos2 = new ArrayList<>();
        List<Cycle> neg = new ArrayList<>();
        for (Cycle c : cycles) (c.area > 0 ? pos2 : neg).add(c);
        for (Cycle n : neg) {
            Cycle best = null;
            double[] p = n.ring[0];
            // use midpoint of first edge to avoid shared vertices
            double[] q = n.ring[1 % n.ring.length];
            double[] mid = {(p[0] + q[0]) / 2, (p[1] + q[1]) / 2};
            for (Cycle c : pos2) {
                if (c.comp == n.comp) continue;
                if (c.area < -n.area) continue;
                if (!Triangulator.pointInRing(mid, c.ring)) continue;
                if (best == null || c.area < best.area) best = c;
            }
            if (best != null) best.holes.add(n);
        }
        // a hole is only valid for the smallest container; make sure nested islands stay correct
        return pos2;
    }

    private static void add(Map<Vertex, List<Edge>> adj, Vertex v, Edge e) {
        List<Edge> l = adj.get(v);
        if (l == null) adj.put(v, l = new ArrayList<>());
        l.add(e);
    }

    private static long hk(Vertex a, Vertex b) { return ((long) a.id << 32) | (b.id & 0xffffffffL); }

    private static Vertex find(Map<Vertex, Vertex> p, Vertex v) {
        Vertex r = v;
        while (p.get(r) != r) r = p.get(r);
        while (p.get(v) != r) {
            Vertex n = p.get(v);
            p.put(v, r);
            v = n;
        }
        return r;
    }

    private static void union(Map<Vertex, Vertex> p, Vertex a, Vertex b) {
        Vertex ra = find(p, a), rb = find(p, b);
        if (ra != rb) p.put(ra, rb);
    }
}
