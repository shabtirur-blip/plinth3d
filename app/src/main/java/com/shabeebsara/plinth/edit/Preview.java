package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Temporary feedback geometry drawn by the active tool (world coordinates). */
public final class Preview {
    public static final int COL_LINE = 0xff202020;
    public static final int COL_X = 0xffe5484d;
    public static final int COL_Y = 0xff30a46c;
    public static final int COL_Z = 0xff3e63dd;
    public static final int COL_ACCENT = 0xff8b5cf6;
    public static final int COL_FACE = 0x668b5cf6;
    public static final int COL_GUIDE = 0xff9ca3af;

    public static final class Seg {
        public final Vec3 a, b;
        public final int color;
        public final boolean dashed;

        Seg(Vec3 a, Vec3 b, int color, boolean dashed) {
            this.a = a;
            this.b = b;
            this.color = color;
            this.dashed = dashed;
        }
    }

    public static final class Label {
        public final Vec3 at;
        public final String text;

        Label(Vec3 at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    public final List<Seg> segs = new ArrayList<>();
    public final List<List<Vec3>> polys = new ArrayList<>();
    public final List<Label> labels = new ArrayList<>();
    /** Current inference marker. */
    public Snap snap;
    public int version;

    public synchronized void clear() {
        segs.clear();
        polys.clear();
        labels.clear();
        snap = null;
        version++;
    }

    public synchronized void line(Vec3 a, Vec3 b, int color) {
        segs.add(new Seg(a, b, color, false));
        version++;
    }

    public synchronized void dashed(Vec3 a, Vec3 b, int color) {
        segs.add(new Seg(a, b, color, true));
        version++;
    }

    public synchronized void poly(List<Vec3> loop) {
        polys.add(new ArrayList<>(loop));
        version++;
    }

    public synchronized void label(Vec3 at, String text) {
        labels.add(new Label(at, text));
        version++;
    }

    public synchronized void loop(List<Vec3> pts, int color) {
        for (int i = 0; i < pts.size(); i++) line(pts.get(i), pts.get((i + 1) % pts.size()), color);
    }

    public static int axisColor(Vec3 dir) {
        Vec3 d = dir.normalize();
        if (Math.abs(d.x) > 0.9999) return COL_X;
        if (Math.abs(d.y) > 0.9999) return COL_Y;
        if (Math.abs(d.z) > 0.9999) return COL_Z;
        return COL_LINE;
    }
}
