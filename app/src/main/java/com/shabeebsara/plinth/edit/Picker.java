package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Ray;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Vertex;
import com.shabeebsara.plinth.render.Camera;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Ray / screen-space picking through the instance hierarchy. */
public final class Picker {
    public enum Kind { NONE, VERTEX, EDGE, FACE }

    public static final class Hit {
        public Kind kind = Kind.NONE;
        public Vec3 point;          // world
        public double depth = Double.MAX_VALUE; // distance from eye along ray
        public List<Instance> path = new ArrayList<>();
        public Mat4 world = Mat4.IDENTITY; // transform of the def containing the element
        public ComponentDef def;
        public Face face;
        public Edge edge;
        public Vertex vertex;
        public double screenDist;

        public Hit copy() {
            Hit h = new Hit();
            h.kind = kind; h.point = point; h.depth = depth; h.path = new ArrayList<>(path);
            h.world = world; h.def = def; h.face = face; h.edge = edge; h.vertex = vertex; h.screenDist = screenDist;
            return h;
        }
    }

    private final Map<ComponentDef, double[]> boundsCache = new IdentityHashMap<>();
    private final Map<ComponentDef, Integer> boundsVer = new IdentityHashMap<>();

    private double[] localBounds(ComponentDef d) {
        Integer v = boundsVer.get(d);
        int cur = d.mesh.version * 31 + d.children.size();
        if (v == null || v != cur) {
            boundsCache.put(d, Ops.defBounds(d, 0));
            boundsVer.put(d, cur);
        }
        return boundsCache.get(d);
    }

    public void invalidate() {
        boundsCache.clear();
        boundsVer.clear();
    }

    private static boolean rayHitsBox(Ray r, double[] b, double pad) {
        double tmin = -1e30, tmax = 1e30;
        double[] o = {r.origin.x, r.origin.y, r.origin.z}, d = {r.dir.x, r.dir.y, r.dir.z};
        for (int i = 0; i < 3; i++) {
            double lo = b[i] - pad, hi = b[i + 3] + pad;
            if (Math.abs(d[i]) < 1e-15) {
                if (o[i] < lo || o[i] > hi) return false;
            } else {
                double t1 = (lo - o[i]) / d[i], t2 = (hi - o[i]) / d[i];
                if (t1 > t2) { double t = t1; t1 = t2; t2 = t; }
                tmin = Math.max(tmin, t1);
                tmax = Math.min(tmax, t2);
                if (tmin > tmax) return false;
            }
        }
        return tmax >= 0;
    }

    /**
     * Pick the nearest face plus nearby edges/vertices.
     * @param radiusPx screen tolerance for edges and vertices
     * @param onlyFaces skip edges/vertices
     */
    public Hit pick(Scene scene, Camera cam, double sx, double sy, double radiusPx, boolean onlyFaces) {
        Ray ray = cam.ray(sx, sy);
        Hit faceHit = new Hit();
        Hit lineHit = new Hit();
        lineHit.screenDist = radiusPx;
        Hit vertHit = new Hit();
        vertHit.screenDist = radiusPx;
        Vec3 eye = cam.ortho ? ray.origin : cam.eye();
        walk(scene.root, Mat4.IDENTITY, new ArrayList<Instance>(), ray, cam, sx, sy, eye, faceHit, lineHit, vertHit, onlyFaces, 0, radiusPx);
        double faceDepth = faceHit.kind == Kind.FACE ? faceHit.depth : Double.MAX_VALUE;
        double tol = faceDepth * 0.002 + 1e-3;
        if (vertHit.kind == Kind.VERTEX && vertHit.depth <= faceDepth + tol + vertHit.depth * 0.01) return vertHit;
        if (lineHit.kind == Kind.EDGE && lineHit.depth <= faceDepth + tol + lineHit.depth * 0.01) return lineHit;
        return faceHit;
    }

    private void walk(ComponentDef d, Mat4 m, List<Instance> path, Ray ray, Camera cam, double sx, double sy, Vec3 eye,
                      Hit fh, Hit lh, Hit vh, boolean onlyFaces, int depth, double radiusPx) {
        if (depth > 32) return;
        Mat4 inv = m.inverse();
        Ray lr = ray.transform(inv);
        double[] b = localBounds(d);
        if (b == null) return;
        double pad = Math.max(1e-3, (b[3] - b[0] + b[4] - b[1] + b[5] - b[2]) * 0.02);
        // pad in local space for edge picking tolerance
        double pxWorld = cam.pixelSizeAt(m.transformPoint(new Vec3((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2)));
        double scaleInv = 1.0 / Math.max(1e-9, Math.cbrt(Math.abs(m.determinant3())));
        pad = Math.max(pad, pxWorld * radiusPx * 3 * scaleInv);
        if (!rayHitsBox(lr, b, pad)) return;

        for (Face f : d.mesh.faces) {
            int[] t = f.triangles();
            List<Vertex> tv = f.triVerts();
            for (int i = 0; i + 2 < t.length; i += 3) {
                double tt = lr.intersectTriangle(tv.get(t[i]).p, tv.get(t[i + 1]).p, tv.get(t[i + 2]).p);
                if (Double.isNaN(tt)) continue;
                Vec3 wp = m.transformPoint(lr.at(tt));
                double dist = wp.sub(eye).dot(ray.dir);
                if (dist < fh.depth && dist > 0) {
                    fh.kind = Kind.FACE;
                    fh.depth = dist;
                    fh.point = wp;
                    fh.face = f;
                    fh.def = d;
                    fh.world = m;
                    fh.path = new ArrayList<>(path);
                }
            }
        }
        if (!onlyFaces) {
            for (Vertex v : d.mesh.vertices) {
                if (v.edges.isEmpty()) continue;
                Vec3 wp = m.transformPoint(v.p);
                double[] s = cam.project(wp);
                if (s[3] > 0) continue;
                double dd = Math.hypot(s[0] - sx, s[1] - sy);
                if (dd < vh.screenDist || (Math.abs(dd - vh.screenDist) < 1 && depthOf(wp, eye, ray) < vh.depth)) {
                    vh.kind = Kind.VERTEX;
                    vh.screenDist = dd;
                    vh.vertex = v;
                    vh.point = wp;
                    vh.depth = depthOf(wp, eye, ray);
                    vh.def = d;
                    vh.world = m;
                    vh.path = new ArrayList<>(path);
                }
            }
            for (Edge e : d.mesh.edges) {
                Vec3 a = m.transformPoint(e.a.p), bb = m.transformPoint(e.b.p);
                double[] pa = cam.project(a), pb = cam.project(bb);
                if (pa[3] > 0 && pb[3] > 0) continue;
                double dd = segDist(sx, sy, pa[0], pa[1], pb[0], pb[1]);
                if (dd < lh.screenDist) {
                    // closest 3D point on edge to the ray
                    Vec3 dir = bb.sub(a);
                    double s = ray.closestOnLine(a, dir);
                    if (Double.isNaN(s)) s = 0.5;
                    s = Math.max(0, Math.min(1, s));
                    Vec3 wp = a.add(dir.mul(s));
                    lh.kind = Kind.EDGE;
                    lh.screenDist = dd;
                    lh.edge = e;
                    lh.point = wp;
                    lh.depth = depthOf(wp, eye, ray);
                    lh.def = d;
                    lh.world = m;
                    lh.path = new ArrayList<>(path);
                }
            }
        }
        for (Instance i : d.children) {
            if (i.tag != null && !i.tag.visible) continue;
            path.add(i);
            walk(i.def, m.mul(i.transform), path, ray, cam, sx, sy, eye, fh, lh, vh, onlyFaces, depth + 1, radiusPx);
            path.remove(path.size() - 1);
        }
    }

    private static double depthOf(Vec3 p, Vec3 eye, Ray ray) { return p.sub(eye).dot(ray.dir); }

    static double segDist(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double l2 = dx * dx + dy * dy;
        double t = l2 < 1e-12 ? 0 : ((px - ax) * dx + (py - ay) * dy) / l2;
        t = Math.max(0, Math.min(1, t));
        return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }
}
