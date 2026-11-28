package com.shabeebsara.plinth.tools;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Ops;
import com.shabeebsara.plinth.edit.Picker;
import com.shabeebsara.plinth.edit.Preview;
import com.shabeebsara.plinth.edit.Snap;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Ray;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Dimension;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Tape measure, Dimension, Eraser, Paint bucket and navigation tools. */
public final class OtherTools {
    private OtherTools() {}

    public static final class TapeTool extends Tool {
        private Vec3 a;

        public TapeTool(Editor ed) { super(ed); }

        @Override public String id() { return "tape"; }

        @Override public String title() { return "Tape Measure"; }

        @Override public String hint() { return a == null ? "Pick the first point to measure from." : "Pick the second point."; }

        @Override public String vcbLabel() { return "Length"; }

        @Override public boolean busy() { return a != null; }

        @Override
        public void reset() {
            a = null;
            super.reset();
        }

        @Override
        public void hover(double x, double y) {
            Snap s = ed.snap(x, y, a, null);
            ed.preview.clear();
            showSnap(s);
            if (a != null) {
                ed.preview.dashed(a, s.point, s.type == Snap.Type.ON_AXIS ? Preview.axisColor(s.axis) : Preview.COL_ACCENT);
                ed.preview.label(s.point, ed.fmt(a.dist(s.point)));
                status(ed.fmt(a.dist(s.point)));
            }
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            Snap s = ed.snap(x, y, a, null);
            if (a == null) {
                a = s.point;
                return;
            }
            double d = a.dist(s.point);
            Vec3 dv = s.point.sub(a);
            a = null;
            ed.preview.clear();
            ed.changed();
            status(ed.fmt(d) + String.format(java.util.Locale.US, "  (dx %s, dy %s, dz %s)", ed.fmt(Math.abs(dv.x)), ed.fmt(Math.abs(dv.y)), ed.fmt(Math.abs(dv.z))));
        }
    }

    public static final class DimensionTool extends Tool {
        private Vec3 a, b;

        public DimensionTool(Editor ed) { super(ed); }

        @Override public String id() { return "dimension"; }

        @Override public String title() { return "Dimension"; }

        @Override public String hint() {
            if (a == null) return "Pick the first point (or tap an edge to dimension it).";
            if (b == null) return "Pick the second point.";
            return "Pull the dimension line out and click.";
        }

        @Override public boolean busy() { return a != null; }

        @Override
        public void reset() {
            a = b = null;
            super.reset();
        }

        private Vec3 offsetFor(double x, double y) {
            Vec3 d = b.sub(a).normalize();
            Ray r = ed.camera.ray(x, y);
            // offset perpendicular to the measured line, in the plane facing the camera most
            Vec3 viewN = ed.camera.forward();
            Vec3 perp = d.cross(viewN).normalize();
            if (Math.abs(d.z) < 0.99) {
                // prefer horizontal offsets for horizontal lines when looking from above
                Vec3 hp = d.cross(Vec3.Z).normalize();
                Vec3 vp = Vec3.Z;
                perp = Math.abs(viewN.z) > 0.5 ? hp : (Math.abs(d.z) < 1e-6 ? vp : perp);
            }
            Vec3 mid = a.lerp(b, 0.5);
            double k = r.closestOnLine(mid, perp);
            if (Double.isNaN(k)) k = 0;
            return perp.mul(k);
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            if (b == null) {
                Snap s = ed.snap(x, y, a, null);
                showSnap(s);
                if (a != null) ed.preview.dashed(a, s.point, Preview.COL_ACCENT);
            } else {
                Vec3 off = offsetFor(x, y);
                ed.preview.line(a.add(off), b.add(off), Preview.COL_ACCENT);
                ed.preview.line(a, a.add(off), Preview.COL_GUIDE);
                ed.preview.line(b, b.add(off), Preview.COL_GUIDE);
                ed.preview.label(a.lerp(b, 0.5).add(off), ed.fmt(a.dist(b)));
            }
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            if (a == null) {
                Snap s = ed.snap(x, y, null, null);
                if (s.type == Snap.Type.ON_EDGE && s.hit != null && s.hit.edge != null) {
                    a = s.hit.world.transformPoint(s.hit.edge.a.p);
                    b = s.hit.world.transformPoint(s.hit.edge.b.p);
                    return;
                }
                a = s.point;
                return;
            }
            if (b == null) {
                Snap s = ed.snap(x, y, a, null);
                if (s.point.dist(a) < 1e-6) return;
                b = s.point;
                return;
            }
            Vec3 off = offsetFor(x, y);
            ed.beginOp();
            ed.scene.dims.add(new Dimension(a, b, off));
            reset();
            ed.changed();
        }
    }

    public static final class EraserTool extends Tool {
        private final Set<Object> marked = new LinkedHashSet<>();
        private boolean down;

        public EraserTool(Editor ed) { super(ed); }

        @Override public String id() { return "eraser"; }

        @Override public String title() { return "Eraser"; }

        @Override public String hint() { return "Click edges or objects to erase. Drag across many. Dimensions can be erased too."; }

        @Override
        public void reset() {
            marked.clear();
            down = false;
            super.reset();
        }

        private Object target(double x, double y) {
            // dimensions first
            for (Dimension d : ed.scene.dims) {
                double[] p1 = ed.camera.project(d.a.add(d.offset)), p2 = ed.camera.project(d.b.add(d.offset));
                if (segDist(x, y, p1, p2) < ed.pickRadius()) return d;
            }
            Picker.Hit h = ed.pick(x, y, false);
            Object o = ed.selectable(h);
            if (o instanceof Face) return null; // eraser works on edges like a pencil eraser
            return o;
        }

        private static double segDist(double px, double py, double[] a, double[] b) {
            double dx = b[0] - a[0], dy = b[1] - a[1];
            double l2 = dx * dx + dy * dy;
            double t = l2 < 1e-12 ? 0 : ((px - a[0]) * dx + (py - a[1]) * dy) / l2;
            t = Math.max(0, Math.min(1, t));
            return Math.hypot(px - (a[0] + t * dx), py - (a[1] + t * dy));
        }

        private void drawMarks() {
            ed.preview.clear();
            List<Object> l = new ArrayList<>(marked);
            for (Vec3[] s : selectionSegments(l)) ed.preview.line(s[0], s[1], 0xffe5484d);
            for (Object o : marked) if (o instanceof Dimension) {
                Dimension d = (Dimension) o;
                ed.preview.line(d.a.add(d.offset), d.b.add(d.offset), 0xffe5484d);
            }
        }

        @Override
        public void cancelPress() {
            down = false;
            marked.clear();
            ed.preview.clear();
        }

        @Override
        public void pointerDown(double x, double y) {
            down = true;
            marked.clear();
            Object o = target(x, y);
            if (o != null) marked.add(o);
            drawMarks();
            ed.changed();
        }

        @Override
        public void pointerMove(double x, double y, boolean pressed) {
            if (pressed && down) {
                Object o = target(x, y);
                if (o != null) marked.add(o);
                drawMarks();
            } else {
                ed.preview.clear();
                Object o = target(x, y);
                if (o != null && !(o instanceof Dimension)) {
                    List<Object> l = new ArrayList<>();
                    l.add(o);
                    for (Vec3[] s : selectionSegments(l)) ed.preview.line(s[0], s[1], 0xffe5484d);
                }
            }
            ed.changed();
        }

        @Override
        public void pointerUp(double x, double y) {
            down = false;
            if (marked.isEmpty()) return;
            ed.beginOp();
            List<Edge> edges = new ArrayList<>();
            for (Object o : marked) {
                if (o instanceof Edge) edges.add((Edge) o);
                else if (o instanceof Instance) ed.ctxDef().children.remove(o);
                else if (o instanceof Dimension) ed.scene.dims.remove(o);
            }
            Ops.eraseEdges(ed.ctxDef().mesh, edges);
            ed.selection.removeAll(marked);
            ed.scene.purgeUnusedDefs();
            marked.clear();
            ed.preview.clear();
            ed.changed();
        }
    }

    public static final class PaintTool extends Tool {
        public PaintTool(Editor ed) { super(ed); }

        @Override public String id() { return "paint"; }

        @Override public String title() { return "Paint"; }

        @Override public String hint() {
            String m = ed.currentMaterial == null ? "Default" : ed.currentMaterial.name;
            return "Tap a face (or an object) to paint it with \"" + m + "\". Shift+click samples a material.";
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            Picker.Hit h = ed.pick(x, y, true);
            Object o = ed.selectable(h);
            if (o instanceof Face) {
                List<Vec3> l = new ArrayList<>();
                for (com.shabeebsara.plinth.model.Vertex v : ((Face) o).outer) l.add(h.world.transformPoint(v.p));
                ed.preview.loop(l, Preview.COL_ACCENT);
            }
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            Picker.Hit h = ed.pick(x, y, true);
            Object o = ed.selectable(h);
            if (o == null) return;
            if (ed.modifierShift) {
                if (o instanceof Face) ed.currentMaterial = ((Face) o).material;
                else if (o instanceof Instance) ed.currentMaterial = ((Instance) o).material;
                status("Sampled " + (ed.currentMaterial == null ? "Default" : ed.currentMaterial.name));
                ed.changed();
                return;
            }
            ed.beginOp();
            if (o instanceof Face) {
                Face f = (Face) o;
                // which side is facing the camera?
                Vec3 n = h.world.transformNormal(f.normal());
                if (n.dot(ed.camera.forward()) > 0) f.backMaterial = ed.currentMaterial;
                else f.material = ed.currentMaterial;
                ed.ctxDef().mesh.touch();
            } else if (o instanceof Instance) {
                ((Instance) o).material = ed.currentMaterial;
            }
            ed.changed();
        }
    }

    public static final class OrbitTool extends Tool {
        private double lx, ly;
        private Vec3 pivot;

        public OrbitTool(Editor ed) { super(ed); }

        @Override public String id() { return "orbit"; }

        @Override public String title() { return "Orbit"; }

        @Override public String hint() { return "Drag to orbit around the model."; }

        @Override
        public void pointerDown(double x, double y) {
            lx = x;
            ly = y;
            Picker.Hit h = ed.pick(x, y, true);
            pivot = h.kind == Picker.Kind.FACE ? h.point : null;
        }

        @Override
        public void pointerMove(double x, double y, boolean pressed) {
            if (!pressed) return;
            ed.camera.orbitAround(pivot, x - lx, y - ly);
            lx = x;
            ly = y;
            ed.changed();
        }

        @Override
        public void pointerUp(double x, double y) {}
    }

    public static final class PanTool extends Tool {
        private double lx, ly;

        public PanTool(Editor ed) { super(ed); }

        @Override public String id() { return "pan"; }

        @Override public String title() { return "Pan"; }

        @Override public String hint() { return "Drag to pan the view."; }

        @Override
        public void pointerDown(double x, double y) {
            lx = x;
            ly = y;
        }

        @Override
        public void pointerMove(double x, double y, boolean pressed) {
            if (!pressed) return;
            ed.camera.pan(x - lx, y - ly);
            lx = x;
            ly = y;
            ed.changed();
        }

        @Override
        public void pointerUp(double x, double y) {}
    }

    @SuppressWarnings("unused")
    private static Mat4 unused() { return null; }
}
