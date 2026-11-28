package com.shabeebsara.plinth.tools;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Preview;
import com.shabeebsara.plinth.edit.Snap;
import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Ray;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Mesh;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Line, Rectangle, Circle and Arc tools. */
public final class DrawTools {
    private DrawTools() {}

    /** Plane to draw on, given the first click: face under it, else horizontal through it. */
    static Plane drawingPlane(Editor ed, Snap s) {
        if (ed.axisLock != null) {
            // a locked axis acts as the plane normal
            return new Plane(s.point, ed.axisLock);
        }
        if (s.facePlane != null) return s.facePlane;
        return new Plane(s.point, Vec3.Z);
    }

    /** Project the cursor onto a plane, but honor endpoint/midpoint snaps (projected). */
    static Vec3 onPlane(Editor ed, Plane pl, double x, double y, Snap s) {
        if (s != null && (s.type == Snap.Type.ENDPOINT || s.type == Snap.Type.MIDPOINT || s.type == Snap.Type.ON_EDGE)) {
            return pl.project(s.point);
        }
        Ray r = ed.camera.ray(x, y);
        double t = pl.intersect(r);
        if (Double.isNaN(t) || t < 0) return s != null ? pl.project(s.point) : pl.origin;
        return r.at(t);
    }

    /** In-plane axes: horizontal planes use X/Y, vertical planes use horizontal + Z. */
    static Vec3[] planeAxes(Plane pl) {
        Vec3 n = pl.normal;
        if (Math.abs(n.z) > 0.999) return new Vec3[]{Vec3.X, Vec3.Y};
        if (Math.abs(n.z) < 1e-6) {
            Vec3 u = Vec3.Z.cross(n).normalize();
            return new Vec3[]{u, Vec3.Z};
        }
        return new Vec3[]{pl.u, pl.v};
    }

    // =====================================================================================

    public static final class LineTool extends Tool {
        private final List<Vec3> pts = new ArrayList<>(); // world
        private Vec3 cur;
        private Snap lastSnap;
        private Plane startFacePlane;

        public LineTool(Editor ed) { super(ed); }

        @Override public String id() { return "line"; }

        @Override public String title() { return "Line"; }

        @Override public String hint() {
            return pts.isEmpty() ? "Pick the start point. Arrow keys lock an axis (→ X, ← Y, ↑ Z)."
                    : "Pick the next point or type a length. Esc / double-tap to finish.";
        }

        @Override public String vcbLabel() { return "Length"; }

        @Override public boolean busy() { return !pts.isEmpty(); }

        @Override
        public void reset() {
            pts.clear();
            cur = null;
            startFacePlane = null;
            super.reset();
        }

        @Override
        public void hover(double x, double y) {
            Vec3 anchor = pts.isEmpty() ? null : pts.get(pts.size() - 1);
            Snap s = ed.snap(x, y, anchor, anchor != null && startFacePlane != null && ed.axisLock == null ? startFacePlane : null);
            lastSnap = s;
            cur = s.point;
            ed.preview.clear();
            showSnap(s);
            if (anchor != null) {
                int col = s.type == Snap.Type.ON_AXIS ? Preview.axisColor(s.axis) : Preview.COL_LINE;
                ed.preview.line(anchor, cur, col);
                ed.preview.label(cur, ed.fmt(anchor.dist(cur)));
                status(ed.fmt(anchor.dist(cur)));
            }
            for (int i = 0; i + 1 < pts.size(); i++) ed.preview.line(pts.get(i), pts.get(i + 1), Preview.COL_LINE);
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            hover(x, y);
            if (cur == null) return;
            addPoint(cur, lastSnap);
        }

        private void addPoint(Vec3 p, Snap s) {
            if (pts.isEmpty()) {
                pts.add(p);
                startFacePlane = s != null ? s.facePlane : null;
                status("");
                return;
            }
            Vec3 prev = pts.get(pts.size() - 1);
            if (prev.dist(p) < 1e-6) return;
            ed.beginOp();
            Mesh m = ed.ctxDef().mesh;
            Edge e = m.edge(ed.toLocal(prev), ed.toLocal(p));
            List<Edge> es = new ArrayList<>();
            es.add(e);
            List<Plane> planes = new ArrayList<>();
            if (startFacePlane != null) planes.add(localPlane(startFacePlane));
            if (s != null && s.facePlane != null) planes.add(localPlane(s.facePlane));
            boolean closed = pts.size() >= 2 && p.dist(pts.get(0)) < 1e-6;
            if (pts.size() >= 2) {
                List<Vec3> chain = new ArrayList<>();
                for (Vec3 q : pts) chain.add(ed.toLocal(q));
                Plane cp = Plane.fromPolygon(chain);
                if (cp != null) planes.add(cp);
            }
            imprintAll(m, es, planes, null);
            ed.changed();
            int faces = m.faces.size();
            if (closed || (s != null && s.type == Snap.Type.ENDPOINT && faceClosed(m, e))) {
                reset();
                status("Closed (" + faces + " faces)");
                return;
            }
            pts.add(p);
        }

        private boolean faceClosed(Mesh m, Edge e) {
            return e != null && m.edges.contains(e) && !e.faces.isEmpty();
        }

        @Override
        public void doubleClick(double x, double y) { reset(); ed.changed(); }

        @Override
        public boolean value(String text) {
            if (pts.isEmpty() || cur == null) return false;
            double len = ed.parseLength(text);
            if (Double.isNaN(len) || len <= 0) return false;
            Vec3 a = pts.get(pts.size() - 1);
            Vec3 dir = cur.sub(a);
            if (dir.length() < 1e-9) return false;
            addPoint(a.add(dir.normalize().mul(len)), null);
            return true;
        }
    }

    // =====================================================================================

    public static final class RectTool extends Tool {
        private Vec3 p0;
        private Plane plane;
        private Vec3[] corners;

        public RectTool(Editor ed) { super(ed); }

        @Override public String id() { return "rect"; }

        @Override public String title() { return "Rectangle"; }

        @Override public String hint() {
            return p0 == null ? "Pick the first corner (on a face to draw on it)." : "Pick the opposite corner or type width,height.";
        }

        @Override public String vcbLabel() { return "Dimensions"; }

        @Override public boolean busy() { return p0 != null; }

        @Override
        public void reset() {
            p0 = null;
            plane = null;
            corners = null;
            super.reset();
        }

        @Override
        public void hover(double x, double y) {
            Snap s = ed.snap(x, y, null, null);
            ed.preview.clear();
            showSnap(s);
            if (p0 != null) {
                Vec3 p1 = onPlane(ed, plane, x, y, s);
                Vec3[] ax = planeAxes(plane);
                double a = p1.sub(p0).dot(ax[0]), b = p1.sub(p0).dot(ax[1]);
                corners = cornersOf(ax, a, b);
                ed.preview.loop(java.util.Arrays.asList(corners), Preview.COL_LINE);
                ed.preview.poly(java.util.Arrays.asList(corners));
                status(ed.fmt(Math.abs(a)) + ", " + ed.fmt(Math.abs(b)));
            }
            ed.changed();
        }

        private Vec3[] cornersOf(Vec3[] ax, double a, double b) {
            return new Vec3[]{p0, p0.add(ax[0].mul(a)), p0.add(ax[0].mul(a)).add(ax[1].mul(b)), p0.add(ax[1].mul(b))};
        }

        @Override
        public void click(double x, double y) {
            if (p0 == null) {
                Snap s = ed.snap(x, y, null, null);
                p0 = s.point;
                plane = drawingPlane(ed, s);
                return;
            }
            hover(x, y);
            commit();
        }

        private void commit() {
            if (corners == null) return;
            if (corners[0].dist(corners[1]) < 1e-6 || corners[0].dist(corners[3]) < 1e-6) return;
            ed.beginOp();
            Mesh m = ed.ctxDef().mesh;
            List<Edge> es = new ArrayList<>();
            for (int i = 0; i < 4; i++) es.add(m.edge(ed.toLocal(corners[i]), ed.toLocal(corners[(i + 1) % 4])));
            List<Plane> planes = new ArrayList<>();
            Plane lp = localPlane(plane);
            planes.add(lp);
            imprintAll(m, es, planes, Math.abs(lp.normal.z) > 0.9 ? Vec3.Z : towardCamera(lp.normal));
            reset();
            ed.changed();
        }

        @Override
        public boolean value(String text) {
            if (p0 == null) return false;
            double[] v = parsePair(text);
            if (v.length < 2 || Double.isNaN(v[0]) || Double.isNaN(v[1])) return false;
            Vec3[] ax = planeAxes(plane);
            double sa = 1, sb = 1;
            if (corners != null) {
                sa = Math.signum(corners[1].sub(p0).dot(ax[0]));
                sb = Math.signum(corners[3].sub(p0).dot(ax[1]));
                if (sa == 0) sa = 1;
                if (sb == 0) sb = 1;
            }
            corners = cornersOf(ax, v[0] * sa, v[1] * sb);
            commit();
            return true;
        }
    }

    // =====================================================================================

    public static final class CircleTool extends Tool {
        private Vec3 c;
        private Plane plane;
        private double radius;
        private Vec3 dir = Vec3.X;
        public int segments = 24;

        public CircleTool(Editor ed) { super(ed); }

        @Override public String id() { return "circle"; }

        @Override public String title() { return "Circle"; }

        @Override public String hint() {
            return c == null ? "Pick the center (on a face to draw on it). Type e.g. 36s for 36 sides." : "Pick the radius or type it.";
        }

        @Override public String vcbLabel() { return c == null ? "Sides" : "Radius"; }

        @Override public boolean busy() { return c != null; }

        @Override
        public void reset() {
            c = null;
            plane = null;
            super.reset();
        }

        private List<Vec3> pts() {
            Vec3[] ax = planeAxes(plane);
            Vec3 u = dir.sub(plane.normal.mul(dir.dot(plane.normal))).normalize();
            if (u.lengthSq() < 0.5) u = ax[0];
            Vec3 v = plane.normal.cross(u).normalize();
            List<Vec3> l = new ArrayList<>();
            for (int i = 0; i < segments; i++) {
                double t = 2 * Math.PI * i / segments;
                l.add(c.add(u.mul(radius * Math.cos(t))).add(v.mul(radius * Math.sin(t))));
            }
            return l;
        }

        @Override
        public void hover(double x, double y) {
            Snap s = ed.snap(x, y, null, null);
            ed.preview.clear();
            showSnap(s);
            if (c != null) {
                Vec3 p = onPlane(ed, plane, x, y, s);
                radius = p.dist(c);
                if (radius > 1e-9) dir = p.sub(c);
                if (radius > 1e-9) {
                    List<Vec3> l = pts();
                    ed.preview.loop(l, Preview.COL_LINE);
                    ed.preview.poly(l);
                    ed.preview.dashed(c, p, Preview.COL_GUIDE);
                }
                status(ed.fmt(radius));
            } else status(segments + "s");
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            if (c == null) {
                Snap s = ed.snap(x, y, null, null);
                c = s.point;
                plane = drawingPlane(ed, s);
                return;
            }
            hover(x, y);
            commit();
        }

        private void commit() {
            if (radius < 1e-6) return;
            ed.beginOp();
            Mesh m = ed.ctxDef().mesh;
            List<Vec3> l = pts();
            List<Edge> es = new ArrayList<>();
            for (int i = 0; i < l.size(); i++) es.add(m.edge(ed.toLocal(l.get(i)), ed.toLocal(l.get((i + 1) % l.size()))));
            List<Plane> planes = new ArrayList<>();
            Plane lp = localPlane(plane);
            planes.add(lp);
            imprintAll(m, es, planes, Math.abs(lp.normal.z) > 0.9 ? Vec3.Z : towardCamera(lp.normal));
            reset();
            ed.changed();
        }

        @Override
        public boolean value(String text) {
            String t = text.trim().toLowerCase(Locale.US);
            if (t.endsWith("s")) {
                try {
                    int n = Integer.parseInt(t.substring(0, t.length() - 1).trim());
                    if (n >= 3 && n <= 720) {
                        segments = n;
                        status(n + "s");
                        return true;
                    }
                } catch (NumberFormatException ignored) {}
                return false;
            }
            if (c == null) return false;
            double r = ed.parseLength(text);
            if (Double.isNaN(r) || r <= 0) return false;
            radius = r;
            commit();
            return true;
        }
    }

    // =====================================================================================

    public static final class ArcTool extends Tool {
        private Vec3 a, b;
        private Plane plane;
        private List<Vec3> arc;
        public int segments = 12;

        public ArcTool(Editor ed) { super(ed); }

        @Override public String id() { return "arc"; }

        @Override public String title() { return "Arc"; }

        @Override public String hint() {
            if (a == null) return "Pick the arc start point.";
            if (b == null) return "Pick the arc end point.";
            return "Pick the bulge (or type the bulge distance).";
        }

        @Override public String vcbLabel() { return b == null ? "Length" : "Bulge"; }

        @Override public boolean busy() { return a != null; }

        @Override
        public void reset() {
            a = b = null;
            plane = null;
            arc = null;
            super.reset();
        }

        @Override
        public void hover(double x, double y) {
            Snap s = ed.snap(x, y, b == null ? a : null, null);
            ed.preview.clear();
            showSnap(s);
            if (a != null && b == null) {
                Vec3 p = onPlane(ed, plane, x, y, s);
                ed.preview.dashed(a, p, Preview.COL_GUIDE);
                status(ed.fmt(a.dist(p)));
            } else if (b != null) {
                Vec3 p = onPlane(ed, plane, x, y, s);
                Vec3 mid = a.lerp(b, 0.5);
                Vec3 chordDir = b.sub(a).normalize();
                Vec3 perp = plane.normal.cross(chordDir).normalize();
                double bulge = p.sub(mid).dot(perp);
                arc = arcPoints(bulge);
                for (int i = 0; i + 1 < arc.size(); i++) ed.preview.line(arc.get(i), arc.get(i + 1), Preview.COL_LINE);
                status(ed.fmt(Math.abs(bulge)));
            }
            ed.changed();
        }

        private List<Vec3> arcPoints(double bulge) {
            List<Vec3> l = new ArrayList<>();
            Vec3 mid = a.lerp(b, 0.5);
            Vec3 chordDir = b.sub(a).normalize();
            Vec3 perp = plane.normal.cross(chordDir).normalize();
            double half = a.dist(b) / 2;
            if (Math.abs(bulge) < 1e-6) {
                l.add(a);
                l.add(b);
                return l;
            }
            // circle through a, b and the apex (mid + perp * bulge)
            double r = (half * half + bulge * bulge) / (2 * Math.abs(bulge));
            double sgn = Math.signum(bulge);
            Vec3 center = mid.add(perp.mul(sgn * (Math.abs(bulge) - r)));
            Vec3 ua = a.sub(center).normalize();
            Vec3 va = plane.normal.cross(ua).normalize();
            double total = 4 * Math.atan(Math.abs(bulge) / half);
            Vec3 apex = mid.add(perp.mul(bulge));
            Vec3 halfway = ua.mul(Math.cos(total / 2)).add(va.mul(Math.sin(total / 2)));
            if (halfway.dot(apex.sub(center)) < 0) va = va.neg();
            for (int i = 0; i <= segments; i++) {
                double t = total * i / segments;
                l.add(i == segments ? b : center.add(ua.mul(r * Math.cos(t))).add(va.mul(r * Math.sin(t))));
            }
            return l;
        }

        @Override
        public void click(double x, double y) {
            Snap s = ed.snap(x, y, b == null ? a : null, null);
            if (a == null) {
                a = s.point;
                plane = drawingPlane(ed, s);
                return;
            }
            if (b == null) {
                b = onPlane(ed, plane, x, y, s);
                if (b.dist(a) < 1e-6) b = null;
                return;
            }
            hover(x, y);
            commit();
        }

        private void commit() {
            if (arc == null || arc.size() < 2) return;
            ed.beginOp();
            Mesh m = ed.ctxDef().mesh;
            List<Edge> es = new ArrayList<>();
            for (int i = 0; i + 1 < arc.size(); i++) es.add(m.edge(ed.toLocal(arc.get(i)), ed.toLocal(arc.get(i + 1))));
            List<Plane> planes = new ArrayList<>();
            planes.add(localPlane(plane));
            imprintAll(m, es, planes, null);
            reset();
            ed.changed();
        }

        @Override
        public boolean value(String text) {
            String t = text.trim().toLowerCase(Locale.US);
            if (t.endsWith("s")) {
                try {
                    int n = Integer.parseInt(t.substring(0, t.length() - 1).trim());
                    if (n >= 2 && n <= 360) {
                        segments = n;
                        return true;
                    }
                } catch (NumberFormatException ignored) {}
                return false;
            }
            if (b == null) return false;
            double v = ed.parseLength(text);
            if (Double.isNaN(v)) return false;
            arc = arcPoints(v);
            commit();
            return true;
        }
    }

    @SuppressWarnings("unused")
    private static Ray unused() { return null; }
}
