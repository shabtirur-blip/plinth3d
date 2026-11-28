package com.shabeebsara.plinth.tools;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.FaceBuilder;
import com.shabeebsara.plinth.edit.Ops;
import com.shabeebsara.plinth.edit.Picker;
import com.shabeebsara.plinth.edit.Snap;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Vertex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Base class of all modeling tools. Coordinates passed in are screen pixels. */
public abstract class Tool {
    protected final Editor ed;

    protected Tool(Editor ed) { this.ed = ed; }

    public abstract String id();

    public abstract String title();

    public abstract String hint();

    public String vcbLabel() { return ""; }

    public void activate() { reset(); }

    public void deactivate() { reset(); }

    /** Cancel any operation in progress. */
    public void reset() {
        ed.preview.clear();
        status("");
    }

    /** Pointer pressed (touch down or mouse primary button down). */
    public void pointerDown(double x, double y) { hover(x, y); }

    /** Pointer moved; pressed=true while dragging. */
    public void pointerMove(double x, double y, boolean pressed) { hover(x, y); }

    private long lastUp;
    private double lastUpX, lastUpY;

    /** Pointer released: by default this is a "click" (or a double click when quick). */
    public void pointerUp(double x, double y) {
        long now = System.currentTimeMillis();
        boolean dbl = now - lastUp < 350 && Math.hypot(x - lastUpX, y - lastUpY) < 16 * ed.density;
        lastUp = dbl ? 0 : now;
        lastUpX = x;
        lastUpY = y;
        if (dbl) doubleClick(x, y);
        else click(x, y);
    }

    /** A press turned into a navigation gesture (second finger): forget it. */
    public void cancelPress() {}

    public void hover(double x, double y) {}

    public void click(double x, double y) {}

    public void doubleClick(double x, double y) {}

    /** Value typed in the measurement box. Return true if consumed. */
    public boolean value(String text) { return false; }

    /** Keys: "Escape", "Up", "Down", "Left", "Right". Return true if consumed. */
    public boolean key(String k) {
        if (k.equals("Escape")) {
            reset();
            return true;
        }
        if (k.equals("Right")) return toggleLock(Vec3.X);
        if (k.equals("Left")) return toggleLock(Vec3.Y);
        if (k.equals("Up")) return toggleLock(Vec3.Z);
        if (k.equals("Down")) {
            ed.axisLock = null;
            return true;
        }
        return false;
    }

    /** True when the tool is in the middle of an operation (navigation shouldn't cancel it). */
    public boolean busy() { return false; }

    protected boolean toggleLock(Vec3 axis) {
        ed.axisLock = ed.axisLock == axis ? null : axis;
        return true;
    }

    protected void status(String value) { ed.status(hint(), vcbLabel(), value); }

    protected void showSnap(Snap s) {
        ed.preview.snap = s;
    }

    // ---------------------------------------------------------------- helpers

    protected Plane localPlane(Plane world) {
        if (world == null) return null;
        Mat4 inv = ed.ctxWorld().inverse();
        Vec3 o = inv.transformPoint(world.origin);
        Vec3 n = ed.ctxWorld().transformDir(world.normal); // placeholder for orientation
        n = inv.transformNormal(world.normal);
        return new Plane(o, n);
    }

    protected Plane worldPlane(Plane local) {
        Mat4 w = ed.ctxWorld();
        return new Plane(w.transformPoint(local.origin), w.transformNormal(local.normal));
    }

    /**
     * After adding edges (local coordinates) let faces form/split on every plausible plane.
     */
    protected void imprintAll(Mesh mesh, List<Edge> edges, List<Plane> extraPlanes, Vec3 preferredNormal) {
        List<Plane> planes = new ArrayList<>();
        if (extraPlanes != null) for (Plane p : extraPlanes) if (p != null) addPlane(planes, p);
        for (Edge e : edges) {
            if (e == null) continue;
            Vec3 d = e.b.p.sub(e.a.p).normalize();
            // horizontal edge -> horizontal plane
            if (Math.abs(d.z) < 1e-6) addPlane(planes, new Plane(e.a.p, Vec3.Z));
            if (Math.abs(d.x) < 1e-6) addPlane(planes, new Plane(e.a.p, Vec3.X));
            if (Math.abs(d.y) < 1e-6) addPlane(planes, new Plane(e.a.p, Vec3.Y));
            // planes of faces that share a vertex and contain the edge
            for (Vertex v : new Vertex[]{e.a, e.b}) {
                for (Face f : mesh.facesOfVertex(v)) {
                    Plane fp = f.plane();
                    if (fp.contains(e.a.p, 1e-4) && fp.contains(e.b.p, 1e-4)) addPlane(planes, fp);
                }
            }
        }
        // faces whose region contains the edge (drawing a line across a face)
        for (Face f : new ArrayList<>(mesh.faces)) {
            Plane fp = f.plane();
            for (Edge e : edges) {
                if (e == null) continue;
                if (fp.contains(e.a.p, 1e-4) && fp.contains(e.b.p, 1e-4) && (f.containsPoint(e.mid()) || f.containsPoint(e.a.p) || f.containsPoint(e.b.p))) {
                    addPlane(planes, fp);
                    break;
                }
            }
        }
        for (Plane p : planes) {
            Vec3 pn = preferredNormal;
            if (pn == null || Math.abs(pn.dot(p.normal)) < 0.5) pn = Math.abs(p.normal.z) > 0.9 ? Vec3.Z : towardCamera(p.normal);
            FaceBuilder.imprint(mesh, p, edges, pn);
        }
    }

    protected Vec3 towardCamera(Vec3 localNormal) {
        Vec3 wn = ed.ctxWorld().transformDir(localNormal);
        return wn.dot(ed.camera.forward()) > 0 ? localNormal.neg() : localNormal;
    }

    private static void addPlane(List<Plane> planes, Plane p) {
        for (Plane q : planes) if (q.sameAs(p, 1e-6, 1e-4)) return;
        planes.add(p);
    }

    /** World-space segments that outline the current selection (for move/rotate previews). */
    protected List<Vec3[]> selectionSegments(Collection<Object> sel) {
        List<Vec3[]> out = new ArrayList<>();
        Mat4 w = ed.ctxWorld();
        java.util.Set<Edge> es = new java.util.LinkedHashSet<>();
        for (Object o : sel) {
            if (o instanceof Edge) es.add((Edge) o);
            else if (o instanceof Face) {
                for (List<Vertex> l : ((Face) o).loops()) {
                    int k = l.size();
                    for (int i = 0; i < k; i++) {
                        Edge e = l.get(i).edgeTo(l.get((i + 1) % k));
                        if (e != null) es.add(e);
                    }
                }
            } else if (o instanceof Instance) {
                Instance in = (Instance) o;
                double[] b = Ops.defBounds(in.def, 0);
                if (b == null) continue;
                Mat4 m = w.mul(in.transform);
                Vec3[] c = new Vec3[8];
                for (int i = 0; i < 8; i++)
                    c[i] = m.transformPoint(new Vec3((i & 1) == 0 ? b[0] : b[3], (i & 2) == 0 ? b[1] : b[4], (i & 4) == 0 ? b[2] : b[5]));
                int[][] E = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
                for (int[] e : E) out.add(new Vec3[]{c[e[0]], c[e[1]]});
                // also a few real edges for shape feedback
                int n = 0;
                for (Edge e : in.def.mesh.edges) {
                    if (e.soft) continue;
                    if (n++ > 400) break;
                    out.add(new Vec3[]{m.transformPoint(e.a.p), m.transformPoint(e.b.p)});
                }
            }
        }
        int n = 0;
        for (Edge e : es) {
            if (n++ > 3000) break;
            out.add(new Vec3[]{w.transformPoint(e.a.p), w.transformPoint(e.b.p)});
        }
        return out;
    }

    /** Face under the cursor in the active context (or null). */
    protected Picker.Hit faceInContext(double x, double y) {
        Picker.Hit h = ed.pick(x, y, true);
        if (h.kind != Picker.Kind.FACE || !ed.inContext(h) || h.path.size() != ed.contextPath.size()) return null;
        return h;
    }

    /** Parse "a,b" or "a;b" pairs of lengths. */
    protected double[] parsePair(String text) {
        String[] parts = text.split("[,;]");
        double[] r = new double[parts.length];
        for (int i = 0; i < parts.length; i++) r[i] = ed.parseLength(parts[i]);
        return r;
    }
}
