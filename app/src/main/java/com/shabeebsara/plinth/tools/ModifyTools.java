package com.shabeebsara.plinth.tools;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Ops;
import com.shabeebsara.plinth.edit.Picker;
import com.shabeebsara.plinth.edit.Preview;
import com.shabeebsara.plinth.edit.Snap;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Ray;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Vertex;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Push/Pull, Move, Rotate, Scale and Offset. */
public final class ModifyTools {
    private ModifyTools() {}

    // =====================================================================================

    public static final class PushPullTool extends Tool {
        private Face face;
        private Vec3 start;   // world point picked on the face
        private Vec3 normalW; // world normal
        private double dist;
        private double lastDist = Double.NaN;
        private boolean moved;

        public PushPullTool(Editor ed) { super(ed); }

        @Override public String id() { return "pushpull"; }

        @Override public String title() { return "Push/Pull"; }

        @Override public String hint() {
            return face == null ? "Pick a face to push or pull. Double-tap a face to repeat the last distance."
                    : "Move to set the distance, then click (or type it).";
        }

        @Override public String vcbLabel() { return "Distance"; }

        @Override public boolean busy() { return face != null; }

        @Override
        public void reset() {
            face = null;
            start = null;
            moved = false;
            super.reset();
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            if (face == null) {
                Picker.Hit h = faceInContext(x, y);
                if (h != null) outline(h.face, Mat4.IDENTITY);
                ed.changed();
                return;
            }
            Snap s = ed.snap(x, y, null, null);
            Ray r = ed.camera.ray(x, y);
            double k;
            if (s.type == Snap.Type.ENDPOINT || s.type == Snap.Type.MIDPOINT || s.type == Snap.Type.ON_EDGE) {
                k = s.point.sub(start).dot(normalW);
                showSnap(s);
            } else {
                k = r.closestOnLine(start, normalW);
                if (Double.isNaN(k)) k = 0;
            }
            dist = k;
            moved = true;
            // preview
            Mat4 w = ed.ctxWorld();
            Vec3 off = normalW.mul(dist);
            outline(face, Mat4.translation(off));
            for (List<Vertex> l : face.loops()) for (Vertex v : l) {
                Vec3 p = w.transformPoint(v.p);
                ed.preview.line(p, p.add(off), Preview.COL_ACCENT);
            }
            ed.preview.dashed(start, start.add(off), Preview.COL_Z);
            status(ed.fmt(localDist(dist)));
            ed.changed();
        }

        private double localDist(double worldDist) {
            // convert a world distance along the normal to the context's local scale
            Vec3 ln = ed.ctxWorld().inverse().transformDir(normalW.mul(worldDist));
            return Math.signum(worldDist) * ln.length();
        }

        private void outline(Face f, Mat4 extra) {
            Mat4 w = extra.mul(ed.ctxWorld());
            List<Vec3> loop = new ArrayList<>();
            for (Vertex v : f.outer) loop.add(w.transformPoint(v.p));
            ed.preview.loop(loop, Preview.COL_ACCENT);
            ed.preview.poly(loop);
        }

        @Override
        public void pointerDown(double x, double y) {
            if (face == null) hover(x, y);
            else hover(x, y);
        }

        @Override
        public void click(double x, double y) {
            if (face == null) {
                Picker.Hit h = faceInContext(x, y);
                if (h == null) return;
                face = h.face;
                start = h.point;
                normalW = h.world.transformNormal(face.normal());
                dist = 0;
                moved = false;
                status(ed.fmt(0));
                return;
            }
            hover(x, y);
            if (Math.abs(dist) < 1e-6) return;
            commit(localDist(dist));
        }

        private void commit(double d) {
            ed.beginOp();
            Face f = face;
            Ops.pushPull(ed.ctxDef().mesh, f, d);
            lastDist = d;
            reset();
            ed.changed();
            status(ed.fmt(d));
        }

        @Override
        public void doubleClick(double x, double y) {
            if (Double.isNaN(lastDist)) return;
            reset();
            Picker.Hit h = faceInContext(x, y);
            if (h == null) return;
            face = h.face;
            commit(lastDist);
        }

        @Override
        public boolean value(String text) {
            double d = ed.parseLength(text);
            if (Double.isNaN(d)) return false;
            if (face == null) {
                // retype after a push/pull: not supported, just remember
                return false;
            }
            if (moved && dist < 0) d = -Math.abs(d);
            commit(d);
            return true;
        }
    }

    // =====================================================================================

    /** Shared plumbing for transform tools that act on the selection. */
    abstract static class XformTool extends Tool {
        protected List<Object> sel = new ArrayList<>();
        protected Object hovered;

        XformTool(Editor ed) { super(ed); }

        protected boolean ensureSelection(double x, double y) {
            if (!ed.selection.isEmpty()) {
                sel = new ArrayList<>(ed.selection);
                return true;
            }
            Picker.Hit h = ed.pick(x, y, false);
            Object o = ed.selectable(h);
            if (o == null) return false;
            ed.selection.add(o);
            if (o instanceof Face) ed.selectConnected(o, false);
            sel = new ArrayList<>(ed.selection);
            return true;
        }

        protected void hoverHighlight(double x, double y) {
            if (!ed.selection.isEmpty()) return;
            Picker.Hit h = ed.pick(x, y, false);
            Object o = ed.selectable(h);
            if (o != null) {
                List<Object> one = new ArrayList<>();
                one.add(o);
                for (Vec3[] s : selectionSegments(one)) ed.preview.line(s[0], s[1], Preview.COL_ACCENT);
            }
        }

        protected void drawMoved(Mat4 worldXf) {
            for (Vec3[] s : selectionSegments(sel)) ed.preview.line(worldXf.transformPoint(s[0]), worldXf.transformPoint(s[1]), Preview.COL_ACCENT);
        }

        /** World transform -> context-local transform. */
        protected Mat4 toLocalXf(Mat4 worldXf) {
            Mat4 w = ed.ctxWorld();
            return w.inverse().mul(worldXf).mul(w);
        }

        protected boolean copying() { return ed.modifierCtrl || ed.copyMode; }
    }

    // =====================================================================================

    public static final class MoveTool extends XformTool {
        private Vec3 base, target;
        private Vec3 lastVec;
        private List<Object> lastCopies;

        public MoveTool(Editor ed) { super(ed); }

        @Override public String id() { return "move"; }

        @Override public String title() { return "Move"; }

        @Override public String hint() {
            return base == null ? "Pick the point to move from (selects what's under it if nothing is selected). Ctrl / Copy = copy."
                    : "Pick the destination or type a distance. After a copy, type x5 for 5 copies or /5 to divide.";
        }

        @Override public String vcbLabel() { return "Distance"; }

        @Override public boolean busy() { return base != null; }

        @Override
        public void reset() {
            base = null;
            target = null;
            super.reset();
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            Snap s = ed.snap(x, y, base, null);
            showSnap(s);
            if (base == null) {
                hoverHighlight(x, y);
            } else {
                target = s.point;
                Vec3 d = target.sub(base);
                drawMoved(Mat4.translation(d));
                ed.preview.dashed(base, target, s.type == Snap.Type.ON_AXIS ? Preview.axisColor(s.axis) : Preview.COL_GUIDE);
                status(ed.fmt(d.length()));
            }
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            if (base == null) {
                Snap s = ed.snap(x, y, null, null);
                if (!ensureSelection(x, y)) return;
                base = s.point;
                lastCopies = null;
                ed.changed();
                return;
            }
            hover(x, y);
            if (target == null || target.dist(base) < 1e-9) return;
            commit(target.sub(base));
        }

        private void commit(Vec3 d) {
            ed.beginOp();
            Mat4 lx = toLocalXf(Mat4.translation(d));
            if (copying()) {
                lastCopies = Ops.duplicate(ed.scene, ed.ctxDef(), sel, lx);
                lastVec = d;
                ed.selection.clear();
                ed.selection.addAll(lastCopies);
            } else {
                Ops.transformSelection(ed.ctxDef(), sel, lx);
                lastCopies = null;
            }
            base = null;
            target = null;
            ed.preview.clear();
            ed.changed();
            status(ed.fmt(d.length()));
        }

        @Override
        public boolean value(String text) {
            String t = text.trim().toLowerCase(Locale.US);
            if ((t.startsWith("x") || t.startsWith("*") || t.endsWith("x") || t.startsWith("/")) && lastCopies != null && lastVec != null) {
                boolean divide = t.startsWith("/");
                String num = t.replace("x", "").replace("*", "").replace("/", "").trim();
                int n;
                try { n = Integer.parseInt(num); } catch (NumberFormatException e) { return false; }
                if (n < 2 || n > 500) return false;
                ed.beginOp();
                List<Object> copies = lastCopies;
                if (divide) {
                    Vec3 stepV = lastVec.mul(1.0 / n);
                    Ops.transformSelection(ed.ctxDef(), copies, toLocalXf(Mat4.translation(stepV.sub(lastVec))));
                    for (int k = 1; k < n - 1; k++) Ops.duplicate(ed.scene, ed.ctxDef(), copies, toLocalXf(Mat4.translation(stepV.mul(k))));
                } else {
                    for (int k = 1; k < n; k++) Ops.duplicate(ed.scene, ed.ctxDef(), copies, toLocalXf(Mat4.translation(lastVec.mul(k))));
                }
                lastCopies = null;
                ed.changed();
                status(t);
                return true;
            }
            double len = ed.parseLength(text);
            if (Double.isNaN(len) || base == null || target == null) return false;
            Vec3 d = target.sub(base);
            if (d.length() < 1e-9) return false;
            commit(d.normalize().mul(len));
            return true;
        }

    }

    // =====================================================================================

    public static final class RotateTool extends XformTool {
        private Vec3 center, ref, axis;
        private double angle;
        private Plane plane;

        public RotateTool(Editor ed) { super(ed); }

        @Override public String id() { return "rotate"; }

        @Override public String title() { return "Rotate"; }

        @Override public String hint() {
            if (center == null) return "Pick the rotation center (on a face to rotate around its normal). Arrow keys lock the axis.";
            if (ref == null) return "Pick the start of the angle.";
            return "Pick the end angle (snaps every 15°) or type degrees.";
        }

        @Override public String vcbLabel() { return "Angle"; }

        @Override public boolean busy() { return center != null; }

        @Override
        public void reset() {
            center = ref = axis = null;
            plane = null;
            angle = 0;
            super.reset();
        }

        @Override
        public boolean key(String k) {
            if (center == null) return super.key(k);
            return k.equals("Escape") && super.key(k);
        }

        private Vec3 inPlane(double x, double y) {
            Snap s = ed.snap(x, y, null, null);
            if (s.type == Snap.Type.ENDPOINT || s.type == Snap.Type.MIDPOINT || s.type == Snap.Type.ON_EDGE) return plane.project(s.point);
            Ray r = ed.camera.ray(x, y);
            double t = plane.intersect(r);
            return Double.isNaN(t) ? plane.project(s.point) : r.at(t);
        }

        private void protractor() {
            double rad = ed.camera.pixelSizeAt(center) * 60 * ed.density;
            Vec3 u = plane.u, v = plane.v;
            List<Vec3> c = new ArrayList<>();
            for (int i = 0; i < 36; i++) {
                double t = 2 * Math.PI * i / 36;
                c.add(center.add(u.mul(rad * Math.cos(t))).add(v.mul(rad * Math.sin(t))));
            }
            ed.preview.loop(c, Preview.axisColor(axis) == Preview.COL_LINE ? Preview.COL_ACCENT : Preview.axisColor(axis));
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            if (center == null) {
                Snap s = ed.snap(x, y, null, null);
                showSnap(s);
                axis = ed.axisLock != null ? ed.axisLock : (s.facePlane != null ? s.facePlane.normal : Vec3.Z);
                center = s.point;
                plane = new Plane(center, axis);
                protractor();
                center = null;
                hoverHighlight(x, y);
                ed.changed();
                return;
            }
            protractor();
            Vec3 p = inPlane(x, y);
            if (ref == null) {
                ed.preview.dashed(center, p, Preview.COL_GUIDE);
            } else {
                Vec3 a = ref.sub(center).normalize(), b = p.sub(center).normalize();
                double ang = Math.atan2(axis.dot(a.cross(b)), a.dot(b));
                double deg = Math.toDegrees(ang);
                double snapDeg = Math.round(deg / 15.0) * 15.0;
                if (Math.abs(deg - snapDeg) < 3) deg = snapDeg;
                angle = Math.toRadians(deg);
                ed.preview.dashed(center, ref, Preview.COL_GUIDE);
                ed.preview.dashed(center, center.add(Mat4.rotation(axis, angle).transformDir(ref.sub(center))), Preview.COL_ACCENT);
                drawMoved(Mat4.rotationAbout(center, axis, angle));
                status(String.format(Locale.US, "%.1f°", deg));
            }
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            if (center == null) {
                if (!ensureSelection(x, y)) return;
                Snap s = ed.snap(x, y, null, null);
                axis = ed.axisLock != null ? ed.axisLock : (s.facePlane != null ? s.facePlane.normal : Vec3.Z);
                center = s.point;
                plane = new Plane(center, axis);
                return;
            }
            if (ref == null) {
                Vec3 p = inPlane(x, y);
                if (p.dist(center) < 1e-6) return;
                ref = p;
                return;
            }
            hover(x, y);
            commit(angle);
        }

        private void commit(double ang) {
            if (Math.abs(ang) < 1e-9) return;
            ed.beginOp();
            Mat4 lx = toLocalXf(Mat4.rotationAbout(center, axis, ang));
            if (copying()) {
                List<Object> copies = Ops.duplicate(ed.scene, ed.ctxDef(), sel, lx);
                ed.selection.clear();
                ed.selection.addAll(copies);
            } else Ops.transformSelection(ed.ctxDef(), sel, lx);
            reset();
            ed.changed();
            status(String.format(Locale.US, "%.1f°", Math.toDegrees(ang)));
        }

        @Override
        public boolean value(String text) {
            if (center == null) return false;
            try {
                double deg = Double.parseDouble(text.trim().replace("°", ""));
                commit(Math.toRadians(deg));
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }
    }

    // =====================================================================================

    public static final class ScaleTool extends XformTool {
        private Vec3 anchor, ref;
        private Mat4 current;
        private double factor = 1;

        public ScaleTool(Editor ed) { super(ed); }

        @Override public String id() { return "scale"; }

        @Override public String title() { return "Scale"; }

        @Override public String hint() {
            if (anchor == null) return "Pick the fixed point (selects what's under it if nothing is selected).";
            if (ref == null) return "Pick the reference point. Along one axis = stretch that axis only.";
            return "Move to scale, or type a factor (e.g. 1.5) or a length.";
        }

        @Override public String vcbLabel() { return "Scale"; }

        @Override public boolean busy() { return anchor != null; }

        @Override
        public void reset() {
            anchor = ref = null;
            current = null;
            factor = 1;
            super.reset();
        }

        private Mat4 xform(double f) {
            Vec3 d = ref.sub(anchor);
            Vec3 ad = d.normalize();
            // axis aligned reference -> single axis stretch
            if (Math.abs(ad.x) > 0.999) return Mat4.scaleAbout(anchor, f, 1, 1);
            if (Math.abs(ad.y) > 0.999) return Mat4.scaleAbout(anchor, 1, f, 1);
            if (Math.abs(ad.z) > 0.999) return Mat4.scaleAbout(anchor, 1, 1, f);
            return Mat4.scaleAbout(anchor, f, f, f);
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            Snap s = ed.snap(x, y, anchor, null);
            showSnap(s);
            if (anchor == null) {
                hoverHighlight(x, y);
            } else if (ref == null) {
                ed.preview.dashed(anchor, s.point, Preview.COL_GUIDE);
            } else {
                Vec3 d = ref.sub(anchor);
                double len = d.length();
                double k = Double.isNaN(ed.camera.ray(x, y).closestOnLine(anchor, d.normalize())) ? len
                        : ed.camera.ray(x, y).closestOnLine(anchor, d.normalize());
                if (s.type == Snap.Type.ENDPOINT || s.type == Snap.Type.MIDPOINT) k = s.point.sub(anchor).dot(d.normalize());
                factor = len < 1e-9 ? 1 : k / len;
                if (Math.abs(factor) < 0.01) factor = 0.01 * Math.signum(factor == 0 ? 1 : factor);
                current = xform(factor);
                drawMoved(current);
                ed.preview.dashed(anchor, anchor.add(d.normalize().mul(k)), Preview.COL_ACCENT);
                status(String.format(Locale.US, "%.3f", factor));
            }
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            Snap s = ed.snap(x, y, anchor, null);
            if (anchor == null) {
                if (!ensureSelection(x, y)) return;
                anchor = s.point;
                return;
            }
            if (ref == null) {
                if (s.point.dist(anchor) < 1e-6) return;
                ref = s.point;
                return;
            }
            hover(x, y);
            commit(factor);
        }

        private void commit(double f) {
            if (Math.abs(f - 1) < 1e-9) return;
            ed.beginOp();
            Ops.transformSelection(ed.ctxDef(), sel, toLocalXf(xform(f)));
            reset();
            ed.changed();
        }

        @Override
        public boolean value(String text) {
            if (ref == null) return false;
            String t = text.trim();
            double f;
            boolean hasUnit = t.matches(".*[a-zA-Z'\"].*");
            if (hasUnit) {
                double len = ed.parseLength(t);
                if (Double.isNaN(len)) return false;
                f = len / ref.dist(anchor);
            } else {
                try { f = Double.parseDouble(t); } catch (NumberFormatException e) { return false; }
            }
            if (f == 0) return false;
            commit(f);
            return true;
        }
    }

    // =====================================================================================

    public static final class OffsetTool extends Tool {
        private Face face;
        private Vec3 start;
        private double dist;

        public OffsetTool(Editor ed) { super(ed); }

        @Override public String id() { return "offset"; }

        @Override public String title() { return "Offset"; }

        @Override public String hint() {
            return face == null ? "Pick a face to offset its outline." : "Move inward/outward and click, or type a distance (negative = outward).";
        }

        @Override public String vcbLabel() { return "Distance"; }

        @Override public boolean busy() { return face != null; }

        @Override
        public void reset() {
            face = null;
            start = null;
            super.reset();
        }

        private List<Vec3> offsetLoop(double d) {
            Plane pl = face.plane();
            List<Vertex> loop = face.outer;
            int n = loop.size();
            List<Vec3> pts = new ArrayList<>();
            Mat4 w = ed.ctxWorld();
            for (int i = 0; i < n; i++) {
                Vec3 prev = loop.get((i - 1 + n) % n).p, cur = loop.get(i).p, next = loop.get((i + 1) % n).p;
                Vec3 d0 = cur.sub(prev).normalize(), d1 = next.sub(cur).normalize();
                Vec3 in0 = pl.normal.cross(d0), in1 = pl.normal.cross(d1);
                Vec3 bis = in0.add(in1).normalize();
                double c = bis.dot(in0);
                if (Math.abs(c) < 1e-3) c = 1e-3;
                pts.add(w.transformPoint(cur.add(bis.mul(d / c))));
            }
            return pts;
        }

        @Override
        public void hover(double x, double y) {
            ed.preview.clear();
            if (face == null) {
                Picker.Hit h = faceInContext(x, y);
                if (h != null) {
                    List<Vec3> l = new ArrayList<>();
                    for (Vertex v : h.face.outer) l.add(h.world.transformPoint(v.p));
                    ed.preview.loop(l, Preview.COL_ACCENT);
                }
                ed.changed();
                return;
            }
            Plane wp = worldPlane(face.plane());
            Ray r = ed.camera.ray(x, y);
            double t = wp.intersect(r);
            if (Double.isNaN(t)) return;
            Vec3 p = r.at(t);
            Vec3 c = ed.toWorld(face.centroid());
            double d0 = start.dist(c), d1 = p.dist(c);
            dist = d0 - d1; // positive = inward
            ed.preview.loop(offsetLoop(dist), Preview.COL_ACCENT);
            status(ed.fmt(dist));
            ed.changed();
        }

        @Override
        public void click(double x, double y) {
            if (face == null) {
                Picker.Hit h = faceInContext(x, y);
                if (h == null) return;
                face = h.face;
                start = h.point;
                return;
            }
            hover(x, y);
            commit(dist);
        }

        private void commit(double d) {
            if (Math.abs(d) < 1e-6) return;
            ed.beginOp();
            Ops.offsetFace(ed.ctxDef().mesh, face, d);
            reset();
            ed.changed();
        }

        @Override
        public boolean value(String text) {
            if (face == null) return false;
            double d = ed.parseLength(text);
            if (Double.isNaN(d)) return false;
            commit(d);
            return true;
        }
    }
}
