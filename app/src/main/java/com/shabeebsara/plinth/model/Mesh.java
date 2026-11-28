package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Loose edges and faces inside one definition (or the model root). */
public final class Mesh {
    public static final double MERGE_TOL = 1e-4; // 0.1 mm
    private static final double CELL = 0.01;

    public final List<Vertex> vertices = new ArrayList<>();
    public final List<Edge> edges = new ArrayList<>();
    public final List<Face> faces = new ArrayList<>();

    private int nextId = 1;
    /** Increments on every change; renderer caches use it. */
    public int version;

    private final Map<Long, List<Vertex>> grid = new HashMap<>();
    private boolean gridDirty;

    public void touch() { version++; }

    private static long key(long ix, long iy, long iz) {
        return (ix & 0x1FFFFF) | ((iy & 0x1FFFFF) << 21) | ((iz & 0x1FFFFF) << 42);
    }

    private long cellKey(Vec3 p) {
        return key((long) Math.floor(p.x / CELL), (long) Math.floor(p.y / CELL), (long) Math.floor(p.z / CELL));
    }

    private void rebuildGrid() {
        grid.clear();
        for (Vertex v : vertices) gridAdd(v);
        gridDirty = false;
    }

    private void gridAdd(Vertex v) {
        long k = cellKey(v.p);
        List<Vertex> l = grid.get(k);
        if (l == null) grid.put(k, l = new ArrayList<>(2));
        l.add(v);
    }

    public void markGridDirty() { gridDirty = true; }

    public Vertex findVertex(Vec3 p, double tol) {
        if (gridDirty) rebuildGrid();
        long ix = (long) Math.floor(p.x / CELL), iy = (long) Math.floor(p.y / CELL), iz = (long) Math.floor(p.z / CELL);
        Vertex best = null;
        double bd = tol;
        for (long dx = -1; dx <= 1; dx++)
            for (long dy = -1; dy <= 1; dy++)
                for (long dz = -1; dz <= 1; dz++) {
                    List<Vertex> l = grid.get(key(ix + dx, iy + dy, iz + dz));
                    if (l == null) continue;
                    for (Vertex v : l) {
                        double d = v.p.dist(p);
                        if (d <= bd) {
                            bd = d;
                            best = v;
                        }
                    }
                }
        return best;
    }

    /** Find or create a vertex at p. */
    public Vertex vertex(Vec3 p) {
        Vertex v = findVertex(p, MERGE_TOL);
        if (v != null) return v;
        v = new Vertex(nextId++, p);
        vertices.add(v);
        gridAdd(v);
        touch();
        return v;
    }

    /** Find or create an edge. Returns null for zero-length. */
    public Edge edge(Vertex a, Vertex b) {
        if (a == b) return null;
        Edge e = a.edgeTo(b);
        if (e != null) return e;
        e = new Edge(a, b);
        edges.add(e);
        a.edges.add(e);
        b.edges.add(e);
        touch();
        return e;
    }

    public Edge edge(Vec3 a, Vec3 b) { return edge(vertex(a), vertex(b)); }

    public Face addFace(List<Vertex> outer, List<List<Vertex>> holes) {
        outer = cleanLoop(outer);
        if (outer.size() < 3) return null;
        List<List<Vertex>> hs = new ArrayList<>();
        if (holes != null) for (List<Vertex> h : holes) {
            List<Vertex> c = cleanLoop(h);
            if (c.size() >= 3) hs.add(c);
        }
        Face existing = findFace(outer);
        if (existing != null) return existing;
        Face f = new Face(new ArrayList<>(outer), hs);
        if (f.normal().lengthSq() < 0.5) return null; // degenerate
        faces.add(f);
        for (List<Vertex> loop : f.loops()) {
            int n = loop.size();
            for (int i = 0; i < n; i++) {
                Edge e = edge(loop.get(i), loop.get((i + 1) % n));
                if (e != null && !e.faces.contains(f)) e.faces.add(f);
            }
        }
        touch();
        return f;
    }

    public Face addFaceFromPoints(List<Vec3> pts) {
        List<Vertex> l = new ArrayList<>();
        for (Vec3 p : pts) l.add(vertex(p));
        return addFace(l, null);
    }

    private static List<Vertex> cleanLoop(List<Vertex> loop) {
        List<Vertex> r = new ArrayList<>(loop.size());
        for (Vertex v : loop) {
            if (!r.isEmpty() && r.get(r.size() - 1) == v) continue;
            r.add(v);
        }
        while (r.size() > 1 && r.get(0) == r.get(r.size() - 1)) r.remove(r.size() - 1);
        return r;
    }

    /** Face with exactly this outer vertex set, if any. */
    public Face findFace(List<Vertex> outer) {
        if (outer.isEmpty()) return null;
        Set<Vertex> s = new HashSet<>(outer);
        Vertex v0 = outer.get(0);
        for (Edge e : v0.edges) {
            for (Face f : e.faces) {
                if (f.outer.size() == outer.size() && s.containsAll(f.outer)) return f;
            }
        }
        return null;
    }

    public void removeFace(Face f) {
        if (!faces.remove(f)) return;
        for (List<Vertex> loop : f.loops()) {
            int n = loop.size();
            for (int i = 0; i < n; i++) {
                Edge e = loop.get(i).edgeTo(loop.get((i + 1) % n));
                if (e != null) e.faces.remove(f);
            }
        }
        touch();
    }

    /** Removes the edge and any face bounded by it. Orphan vertices are removed too. */
    public void removeEdge(Edge e) {
        if (!edges.contains(e)) return;
        for (Face f : new ArrayList<>(e.faces)) removeFace(f);
        edges.remove(e);
        e.a.edges.remove(e);
        e.b.edges.remove(e);
        removeIfOrphan(e.a);
        removeIfOrphan(e.b);
        touch();
    }

    /** Removes an edge only if no face uses it. */
    public void removeEdgeIfFree(Edge e) {
        if (e.faces.isEmpty()) removeEdge(e);
    }

    public void removeIfOrphan(Vertex v) {
        if (v.edges.isEmpty()) {
            vertices.remove(v);
            gridDirty = true;
        }
    }

    /** Split edge e at point p (assumed on it). Returns new middle vertex. */
    public Vertex splitEdge(Edge e, Vec3 p) {
        if (p.dist(e.a.p) <= MERGE_TOL) return e.a;
        if (p.dist(e.b.p) <= MERGE_TOL) return e.b;
        Vertex a = e.a, b = e.b;
        Vertex m = findVertex(p, MERGE_TOL);
        if (m == null) {
            m = new Vertex(nextId++, p);
            vertices.add(m);
            gridAdd(m);
        }
        List<Face> fs = new ArrayList<>(e.faces);
        edges.remove(e);
        a.edges.remove(e);
        b.edges.remove(e);
        Edge e1 = edge(a, m), e2 = edge(m, b);
        e1.soft = e.soft;
        e2.soft = e.soft;
        for (Face f : fs) {
            for (List<Vertex> loop : f.loops()) {
                int n = loop.size();
                for (int i = 0; i < n; i++) {
                    Vertex x = loop.get(i), y = loop.get((i + 1) % n);
                    if ((x == a && y == b) || (x == b && y == a)) {
                        loop.add(i + 1, m);
                        break;
                    }
                }
            }
            if (!e1.faces.contains(f)) e1.faces.add(f);
            if (!e2.faces.contains(f)) e2.faces.add(f);
            f.invalidate();
        }
        touch();
        return m;
    }

    public void reverseFace(Face f) {
        Collections.reverse(f.outer);
        for (List<Vertex> h : f.holes) Collections.reverse(h);
        Material t = f.material;
        f.material = f.backMaterial;
        f.backMaterial = t;
        f.invalidate();
        touch();
    }

    public void transformVertices(Collection<Vertex> vs, Mat4 m) {
        for (Vertex v : vs) v.p = m.transformPoint(v.p);
        Set<Face> fs = new HashSet<>();
        for (Vertex v : vs) for (Edge e : v.edges) fs.addAll(e.faces);
        for (Face f : fs) f.invalidate();
        if (m.determinant3() < 0) for (Face f : fs) {
            // mirrored: keep orientation consistent
            Collections.reverse(f.outer);
            for (List<Vertex> h : f.holes) Collections.reverse(h);
            f.invalidate();
        }
        gridDirty = true;
        touch();
    }

    public void transformAll(Mat4 m) { transformVertices(new ArrayList<>(vertices), m); }

    public List<Face> facesOfVertex(Vertex v) {
        Set<Face> s = new HashSet<>();
        for (Edge e : v.edges) s.addAll(e.faces);
        return new ArrayList<>(s);
    }

    public void clear() {
        vertices.clear();
        edges.clear();
        faces.clear();
        grid.clear();
        touch();
    }

    public void invalidateAll() {
        for (Face f : faces) f.invalidate();
        gridDirty = true;
        touch();
    }

    /** Bounding box {minx,miny,minz,maxx,maxy,maxz} or null if empty. */
    public double[] bounds() {
        if (vertices.isEmpty()) return null;
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (Vertex v : vertices) {
            b[0] = Math.min(b[0], v.p.x);
            b[1] = Math.min(b[1], v.p.y);
            b[2] = Math.min(b[2], v.p.z);
            b[3] = Math.max(b[3], v.p.x);
            b[4] = Math.max(b[4], v.p.y);
            b[5] = Math.max(b[5], v.p.z);
        }
        return b;
    }
}
