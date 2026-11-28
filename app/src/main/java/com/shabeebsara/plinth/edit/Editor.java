package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Ray;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.io.SceneIO;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Vertex;
import com.shabeebsara.plinth.render.Camera;
import com.shabeebsara.plinth.tools.Tool;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Document + editing state shared by the UI, tools and renderer. Access under {@code synchronized(editor)}. */
public final class Editor {
    public interface Listener {
        void onModelChanged();

        void onStatus(String hint, String vcbLabel, String vcbValue);
    }

    public Scene scene = new Scene();
    public final Camera camera = new Camera();
    public final Picker picker = new Picker();
    public final Preview preview = new Preview();
    public final List<Instance> contextPath = new ArrayList<>();
    public final Set<Object> selection = new LinkedHashSet<>();
    public Material currentMaterial;
    public Tool tool;
    public Listener listener;
    public float density = 2f;
    public boolean lastInputMouse = false;
    /** Axis constraint set by arrow keys (null = free). */
    public Vec3 axisLock;
    public boolean showGrid = true;
    public boolean xray = false;
    public boolean modifierCtrl, modifierShift;
    /** A copy toggle for touch users (same as holding Ctrl in Move). */
    public boolean copyMode;

    public String fileName = "Untitled";
    public boolean dirty;
    /** Bumps when render caches must refresh (materials, selection, tags). */
    public int renderVersion;

    private final Deque<byte[]> undo = new ArrayDeque<>();
    private final Deque<byte[]> redo = new ArrayDeque<>();
    private long undoBytes = 0;
    private static final long UNDO_LIMIT = 96L * 1024 * 1024;

    // ------------------------------------------------------------ context

    public ComponentDef ctxDef() {
        return contextPath.isEmpty() ? scene.root : contextPath.get(contextPath.size() - 1).def;
    }

    public Mat4 ctxWorld() {
        Mat4 m = Mat4.IDENTITY;
        for (Instance i : contextPath) m = m.mul(i.transform);
        return m;
    }

    public void enterContext(Instance i) {
        contextPath.add(i);
        selection.clear();
        changed();
    }

    public void exitContext() {
        if (contextPath.isEmpty()) return;
        Instance last = contextPath.remove(contextPath.size() - 1);
        selection.clear();
        selection.add(last);
        changed();
    }

    // ------------------------------------------------------------ undo

    public void beginOp() {
        byte[] snap = SceneIO.snapshot(scene);
        undo.push(snap);
        undoBytes += snap.length;
        while (undoBytes > UNDO_LIMIT && undo.size() > 1) undoBytes -= undo.removeLast().length;
        redo.clear();
        dirty = true;
    }

    /** Drop the snapshot taken by the last beginOp (when the op turned out to do nothing). */
    public void cancelOp() {
        if (!undo.isEmpty()) undoBytes -= undo.pop().length;
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    public void undo() {
        if (undo.isEmpty()) return;
        if (tool != null) tool.reset();
        byte[] cur = SceneIO.snapshot(scene);
        redo.push(cur);
        byte[] prev = undo.pop();
        undoBytes -= prev.length;
        replaceScene(SceneIO.restore(prev), false);
        dirty = true;
    }

    public void redo() {
        if (redo.isEmpty()) return;
        if (tool != null) tool.reset();
        byte[] cur = SceneIO.snapshot(scene);
        undo.push(cur);
        undoBytes += cur.length;
        replaceScene(SceneIO.restore(redo.pop()), false);
        dirty = true;
    }

    public void replaceScene(Scene s, boolean resetHistory) {
        // keep the context if the same path still exists (by index)
        List<Integer> idx = new ArrayList<>();
        ComponentDef d = scene.root;
        for (Instance i : contextPath) {
            idx.add(d.children.indexOf(i));
            d = i.def;
        }
        scene = s;
        contextPath.clear();
        d = scene.root;
        for (int k : idx) {
            if (k < 0 || k >= d.children.size()) break;
            Instance i = d.children.get(k);
            contextPath.add(i);
            d = i.def;
        }
        selection.clear();
        if (currentMaterial != null) {
            Material m = null;
            for (Material x : scene.materials) if (x.name.equals(currentMaterial.name)) m = x;
            currentMaterial = m;
        }
        if (resetHistory) {
            undo.clear();
            redo.clear();
            undoBytes = 0;
            dirty = false;
        }
        picker.invalidate();
        changed();
    }

    // ------------------------------------------------------------ change notification

    public void changed() {
        renderVersion++;
        scene.touch();
        if (listener != null) listener.onModelChanged();
    }

    public void status(String hint, String label, String value) {
        if (listener != null) listener.onStatus(hint, label, value);
    }

    public void setTool(Tool t) {
        if (tool != null) tool.deactivate();
        preview.clear();
        axisLock = null;
        tool = t;
        if (t != null) t.activate();
        changed();
    }

    // ------------------------------------------------------------ selection helpers

    public float pickRadius() { return (lastInputMouse ? 8 : 22) * density; }

    public Picker.Hit pick(double sx, double sy, boolean onlyFaces) {
        return picker.pick(scene, camera, sx, sy, pickRadius(), onlyFaces);
    }

    /** True if the hit's path starts with the current context path. */
    public boolean inContext(Picker.Hit h) {
        if (h.kind == Picker.Kind.NONE) return false;
        if (h.path.size() < contextPath.size()) return false;
        for (int i = 0; i < contextPath.size(); i++) if (h.path.get(i) != contextPath.get(i)) return false;
        return true;
    }

    /** What selecting at this hit would select in the active context (Face, Edge, Instance) or null. */
    public Object selectable(Picker.Hit h) {
        if (!inContext(h)) return null;
        if (h.path.size() > contextPath.size()) return h.path.get(contextPath.size());
        if (h.kind == Picker.Kind.FACE) return h.face;
        if (h.kind == Picker.Kind.EDGE) return h.edge;
        if (h.kind == Picker.Kind.VERTEX) {
            // a vertex selects its first edge
            return h.vertex.edges.isEmpty() ? null : h.vertex.edges.get(0);
        }
        return null;
    }

    public void selectAll() {
        selection.clear();
        ComponentDef d = ctxDef();
        selection.addAll(d.mesh.faces);
        selection.addAll(d.mesh.edges);
        selection.addAll(d.children);
        changed();
    }

    /** Select everything connected to a face/edge (double/triple click). */
    public void selectConnected(Object seed, boolean allConnected) {
        if (seed instanceof Face) {
            Face f = (Face) seed;
            selection.add(f);
            for (List<Vertex> l : f.loops()) {
                int k = l.size();
                for (int i = 0; i < k; i++) {
                    Edge e = l.get(i).edgeTo(l.get((i + 1) % k));
                    if (e != null) selection.add(e);
                }
            }
        } else if (seed instanceof Edge) {
            Edge e = (Edge) seed;
            selection.add(e);
            selection.addAll(e.faces);
        }
        if (allConnected) {
            List<Vertex> stack = new ArrayList<>();
            Set<Vertex> seen = new java.util.HashSet<>();
            for (Object o : new ArrayList<>(selection)) {
                if (o instanceof Edge) { stack.add(((Edge) o).a); stack.add(((Edge) o).b); }
            }
            while (!stack.isEmpty()) {
                Vertex v = stack.remove(stack.size() - 1);
                if (!seen.add(v)) continue;
                for (Edge e : v.edges) {
                    selection.add(e);
                    selection.addAll(e.faces);
                    stack.add(e.other(v));
                }
            }
        }
        changed();
    }

    // ------------------------------------------------------------ inference

    private static final Vec3[] AXES = {Vec3.X, Vec3.Y, Vec3.Z};

    /**
     * Inference snapping at a screen point.
     * @param anchor previous point (for axis inference), or null
     * @param plane  fallback plane when nothing is under the cursor (null = ground)
     */
    public Snap snap(double sx, double sy, Vec3 anchor, Plane plane) {
        Snap s = new Snap();
        Picker.Hit h = pick(sx, sy, false);
        s.hit = h;
        double r = pickRadius();
        Ray ray = camera.ray(sx, sy);
        if (h.kind == Picker.Kind.VERTEX) {
            s.type = Snap.Type.ENDPOINT;
            s.point = h.point;
        } else if (h.kind == Picker.Kind.EDGE) {
            Vec3 mid = h.world.transformPoint(h.edge.mid());
            double[] pm = camera.project(mid);
            if (Math.hypot(pm[0] - sx, pm[1] - sy) < r * 0.8) {
                s.type = Snap.Type.MIDPOINT;
                s.point = mid;
            } else {
                s.type = Snap.Type.ON_EDGE;
                s.point = h.point;
            }
        } else if (h.kind == Picker.Kind.FACE) {
            s.type = Snap.Type.ON_FACE;
            s.point = h.point;
            Vec3 n = h.world.transformNormal(h.face.normal());
            s.facePlane = new Plane(h.point, n);
        } else {
            Plane pl = plane != null ? plane : (anchor != null && axisLock == null ? new Plane(anchor, Vec3.Z) : Plane.GROUND);
            double t = pl.intersect(ray);
            if (!Double.isNaN(t) && t > 0 && t < camera.far()) {
                s.point = ray.at(t);
                s.type = pl == Plane.GROUND ? Snap.Type.ON_GROUND : Snap.Type.NONE;
            } else {
                // looking away from the plane: put the point at the target depth
                Vec3 base = anchor != null ? anchor : camera.target;
                double d = base.sub(ray.origin).dot(ray.dir);
                s.point = ray.at(Math.max(d, camera.near()));
                s.type = Snap.Type.NONE;
            }
            // origin snap
            double[] po = camera.project(Vec3.ZERO);
            if (po[3] == 0 && Math.hypot(po[0] - sx, po[1] - sy) < r) {
                s.point = Vec3.ZERO;
                s.type = Snap.Type.ORIGIN;
            }
        }
        if (anchor != null) {
            if (axisLock != null) {
                Vec3 p;
                if (s.type == Snap.Type.ENDPOINT || s.type == Snap.Type.MIDPOINT || s.type == Snap.Type.ORIGIN) {
                    p = anchor.add(axisLock.mul(s.point.sub(anchor).dot(axisLock)));
                } else {
                    double k = ray.closestOnLine(anchor, axisLock);
                    p = Double.isNaN(k) ? anchor : anchor.add(axisLock.mul(k));
                }
                s.point = p;
                s.type = Snap.Type.ON_AXIS;
                s.axis = axisLock;
                s.locked = true;
            } else if (s.type != Snap.Type.ENDPOINT && s.type != Snap.Type.MIDPOINT && s.type != Snap.Type.ORIGIN) {
                double best = r;
                Vec3 bp = null, ba = null;
                for (Vec3 ax : AXES) {
                    double k = ray.closestOnLine(anchor, ax);
                    if (Double.isNaN(k) || Math.abs(k) < 1e-9) continue;
                    Vec3 q = anchor.add(ax.mul(k));
                    double[] pq = camera.project(q);
                    if (pq[3] > 0) continue;
                    double dd = Math.hypot(pq[0] - sx, pq[1] - sy);
                    if (dd < best) {
                        best = dd;
                        bp = q;
                        ba = ax;
                    }
                }
                if (bp != null) {
                    s.point = bp;
                    s.type = Snap.Type.ON_AXIS;
                    s.axis = ba;
                }
            }
        }
        return s;
    }

    /** Convert a world point into the active context's local coordinates. */
    public Vec3 toLocal(Vec3 world) { return ctxWorld().inverse().transformPoint(world); }

    public Vec3 toWorld(Vec3 local) { return ctxWorld().transformPoint(local); }

    public String fmt(double meters) { return scene.units.format(meters); }

    public double parseLength(String s) { return scene.units.parse(s); }
}
