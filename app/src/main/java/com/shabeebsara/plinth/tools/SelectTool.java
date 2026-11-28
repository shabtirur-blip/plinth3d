package com.shabeebsara.plinth.tools;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Ops;
import com.shabeebsara.plinth.edit.Picker;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Vertex;

import java.util.List;

/**
 * Select: tap to pick, Ctrl/Shift (or "Multi" toggle) to add, double-tap a group to edit it,
 * double-tap a face to select it with its edges, triple-tap for everything connected.
 * Mouse drag = box select (left-to-right window, right-to-left crossing). Touch drag = orbit.
 */
public final class SelectTool extends Tool {
    public boolean multi;
    private double downX, downY;
    private boolean dragging, pressed;
    private double boxX, boxY;
    private long lastClickTime;
    private int clickCount;
    private double lastClickX, lastClickY;
    private Vec3 orbitPivot;

    public SelectTool(Editor ed) { super(ed); }

    @Override public String id() { return "select"; }

    @Override public String title() { return "Select"; }

    @Override public String hint() {
        return ed.lastInputMouse
                ? "Click to select. Ctrl/Shift adds. Drag for box select. Double-click a group to edit it."
                : "Tap to select, double-tap a group to edit inside. Drag to orbit, two fingers to pan/zoom.";
    }

    /** Box rectangle in screen space while dragging, or null. */
    public double[] box() {
        return dragging && ed.lastInputMouse ? new double[]{downX, downY, boxX, boxY} : null;
    }

    @Override
    public void cancelPress() {
        pressed = false;
        dragging = false;
    }

    @Override
    public void pointerDown(double x, double y) {
        downX = x;
        downY = y;
        dragging = false;
        pressed = true;
        orbitPivot = null;
    }

    @Override
    public void pointerMove(double x, double y, boolean pressed) {
        if (!pressed || !this.pressed) {
            hover(x, y);
            return;
        }
        if (!dragging && Math.hypot(x - downX, y - downY) > 8 * ed.density) {
            dragging = true;
            if (!ed.lastInputMouse) {
                Picker.Hit h = ed.pick(downX, downY, true);
                orbitPivot = h.kind == Picker.Kind.FACE ? h.point : null;
            }
        }
        if (dragging) {
            if (ed.lastInputMouse) {
                boxX = x;
                boxY = y;
                ed.changed();
            } else {
                ed.camera.orbitAround(orbitPivot, x - boxX, y - boxY);
                ed.changed();
            }
        }
        boxX = x;
        boxY = y;
    }

    @Override
    public void pointerUp(double x, double y) {
        pressed = false;
        if (dragging) {
            dragging = false;
            if (ed.lastInputMouse) boxSelect(downX, downY, x, y);
            ed.changed();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastClickTime < 350 && Math.hypot(x - lastClickX, y - lastClickY) < 20 * ed.density) clickCount++;
        else clickCount = 1;
        lastClickTime = now;
        lastClickX = x;
        lastClickY = y;
        if (clickCount == 1) click(x, y);
        else if (clickCount == 2) doubleClick(x, y);
        else tripleClick(x, y);
    }

    @Override
    public void hover(double x, double y) {
        Picker.Hit h = ed.pick(x, y, false);
        Object o = ed.selectable(h);
        ed.preview.clear();
        if (o instanceof Edge) {
            Edge e = (Edge) o;
            Mat4 w = ed.ctxWorld();
            ed.preview.line(w.transformPoint(e.a.p), w.transformPoint(e.b.p), 0xff8b5cf6);
        }
        ed.changed();
    }

    @Override
    public void click(double x, double y) {
        Picker.Hit h = ed.pick(x, y, false);
        Object o = ed.selectable(h);
        boolean add = multi || ed.modifierCtrl || ed.modifierShift;
        if (o == null) {
            if (h.kind == Picker.Kind.NONE || !ed.inContext(h)) {
                if (!ed.contextPath.isEmpty() && h.kind != Picker.Kind.NONE && !ed.inContext(h)) {
                    ed.exitContext();
                    return;
                }
                if (!add) {
                    if (ed.selection.isEmpty() && !ed.contextPath.isEmpty() && h.kind == Picker.Kind.NONE) {
                        ed.exitContext();
                        return;
                    }
                    ed.selection.clear();
                }
            }
        } else if (add) {
            if (!ed.selection.remove(o)) ed.selection.add(o);
        } else {
            ed.selection.clear();
            ed.selection.add(o);
        }
        ed.changed();
        status(describeSelection());
    }

    @Override
    public void doubleClick(double x, double y) {
        Picker.Hit h = ed.pick(x, y, false);
        Object o = ed.selectable(h);
        if (o instanceof Instance) {
            ed.enterContext((Instance) o);
            status("Editing " + ((Instance) o).def.name + " (tap outside or Esc to exit)");
            return;
        }
        if (o != null) {
            if (!(multi || ed.modifierCtrl || ed.modifierShift)) ed.selection.clear();
            ed.selectConnected(o, false);
        }
        status(describeSelection());
    }

    private void tripleClick(double x, double y) {
        Picker.Hit h = ed.pick(x, y, false);
        Object o = ed.selectable(h);
        if (o != null && !(o instanceof Instance)) {
            ed.selection.clear();
            ed.selectConnected(o, true);
        }
        status(describeSelection());
    }

    private void boxSelect(double x0, double y0, double x1, double y1) {
        boolean crossing = x1 < x0;
        double minx = Math.min(x0, x1), maxx = Math.max(x0, x1), miny = Math.min(y0, y1), maxy = Math.max(y0, y1);
        if (!(ed.modifierCtrl || ed.modifierShift || multi)) ed.selection.clear();
        ComponentDef d = ed.ctxDef();
        Mat4 w = ed.ctxWorld();
        for (Edge e : d.mesh.edges) {
            boolean ia = inside(w.transformPoint(e.a.p), minx, miny, maxx, maxy);
            boolean ib = inside(w.transformPoint(e.b.p), minx, miny, maxx, maxy);
            if (crossing ? (ia || ib) : (ia && ib)) ed.selection.add(e);
        }
        for (Face f : d.mesh.faces) {
            boolean all = true, any = false;
            for (Vertex v : f.outer) {
                boolean in = inside(w.transformPoint(v.p), minx, miny, maxx, maxy);
                all &= in;
                any |= in;
            }
            if (crossing ? any : all) ed.selection.add(f);
        }
        for (Instance i : d.children) {
            if (i.tag != null && !i.tag.visible) continue;
            double[] b = Ops.defBounds(i.def, 0);
            if (b == null) continue;
            boolean all = true, any = false;
            Mat4 m = w.mul(i.transform);
            for (int c = 0; c < 8; c++) {
                Vec3 p = m.transformPoint(new Vec3((c & 1) == 0 ? b[0] : b[3], (c & 2) == 0 ? b[1] : b[4], (c & 4) == 0 ? b[2] : b[5]));
                boolean in = inside(p, minx, miny, maxx, maxy);
                all &= in;
                any |= in;
            }
            if (crossing ? any : all) ed.selection.add(i);
        }
        status(describeSelection());
    }

    private boolean inside(Vec3 p, double minx, double miny, double maxx, double maxy) {
        double[] s = ed.camera.project(p);
        return s[3] == 0 && s[0] >= minx && s[0] <= maxx && s[1] >= miny && s[1] <= maxy;
    }

    public String describeSelection() {
        int f = 0, e = 0, g = 0;
        double area = 0, len = 0;
        String name = null;
        for (Object o : ed.selection) {
            if (o instanceof Face) { f++; area += ((Face) o).area(); }
            else if (o instanceof Edge) { e++; len += ((Edge) o).length(); }
            else if (o instanceof Instance) { g++; name = ((Instance) o).def.name; }
        }
        if (f + e + g == 0) return "";
        StringBuilder b = new StringBuilder();
        if (g == 1 && f + e == 0) b.append(name);
        else if (g > 0) b.append(g).append(" objects ");
        if (f > 0) b.append(f).append(" faces (").append(String.format(java.util.Locale.US, "%.2f m²", area)).append(") ");
        if (e > 0) b.append(e).append(" edges (").append(ed.fmt(len)).append(")");
        return b.toString().trim();
    }

    @Override
    public boolean key(String k) {
        if (k.equals("Escape")) {
            if (!ed.selection.isEmpty()) {
                ed.selection.clear();
                ed.changed();
            } else ed.exitContext();
            return true;
        }
        return false;
    }

    @SuppressWarnings("unused")
    private static boolean has(List<?> l, Object o) { return l.contains(o); }
}
