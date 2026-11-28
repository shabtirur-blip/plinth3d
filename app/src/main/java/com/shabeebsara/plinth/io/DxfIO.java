package com.shabeebsara.plinth.io;

import com.shabeebsara.plinth.edit.FaceBuilder;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Tag;
import com.shabeebsara.plinth.model.Vertex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AutoCAD DXF (ASCII) import and export. Import reads lines, polylines (with bulges), circles,
 * arcs, ellipses, splines (approximate), 3D faces and block inserts. Each layer becomes a tagged group.
 */
public final class DxfIO {
    private DxfIO() {}

    public static final class Options {
        /** Scale from file units to meters; NaN = use $INSUNITS or millimeters. */
        public double unitScale = Double.NaN;
        public boolean makeFaces = true;
        public int arcSegments = 24;
    }

    /** Reads $INSUNITS and returns meters per unit, or NaN if absent. */
    public static double detectUnits(List<String[]> pairs) {
        for (int i = 0; i < pairs.size() - 1; i++) {
            if (pairs.get(i)[0].equals("9") && pairs.get(i)[1].equalsIgnoreCase("$INSUNITS")) {
                try {
                    int u = Integer.parseInt(pairs.get(i + 1)[1].trim());
                    switch (u) {
                        case 1: return 0.0254;
                        case 2: return 0.3048;
                        case 4: return 0.001;
                        case 5: return 0.01;
                        case 6: return 1.0;
                        case 14: return 0.1;
                        default: return Double.NaN;
                    }
                } catch (NumberFormatException e) {
                    return Double.NaN;
                }
            }
        }
        return Double.NaN;
    }

    public static List<String[]> readPairs(InputStream is) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(is, "ISO-8859-1"));
        List<String[]> out = new ArrayList<>();
        String code;
        while ((code = r.readLine()) != null) {
            String val = r.readLine();
            if (val == null) break;
            out.add(new String[]{code.trim(), val.trim()});
        }
        if (out.size() < 2) throw new IOException("Not a DXF file (binary DXF/DWG are not supported, save as ASCII DXF)");
        return out;
    }

    // --------------------------------------------------------------------------------------

    private static final class Ent {
        String type;
        String layer = "0";
        List<String[]> data = new ArrayList<>();
        List<Ent> vertices; // POLYLINE

        String s(String code) {
            for (String[] p : data) if (p[0].equals(code)) return p[1];
            return null;
        }

        double d(String code, double def) {
            String v = s(code);
            if (v == null) return def;
            try { return Double.parseDouble(v); } catch (NumberFormatException e) { return def; }
        }

        int i(String code, int def) {
            String v = s(code);
            if (v == null) return def;
            try { return (int) Double.parseDouble(v); } catch (NumberFormatException e) { return def; }
        }

        List<Double> all(String code) {
            List<Double> l = new ArrayList<>();
            for (String[] p : data) if (p[0].equals(code)) {
                try { l.add(Double.parseDouble(p[1])); } catch (NumberFormatException e) { l.add(0.0); }
            }
            return l;
        }
    }

    private static final class Block {
        String name;
        Vec3 base = Vec3.ZERO;
        List<Ent> ents = new ArrayList<>();
        ComponentDef def;
    }

    private static List<Ent> parseEntities(List<String[]> p, int start, int end) {
        List<Ent> ents = new ArrayList<>();
        Ent cur = null;
        Ent poly = null;
        for (int i = start; i < end; i++) {
            String[] pr = p.get(i);
            if (pr[0].equals("0")) {
                String t = pr[1];
                if (t.equals("VERTEX") && poly != null) {
                    cur = new Ent();
                    cur.type = t;
                    poly.vertices.add(cur);
                    continue;
                }
                if (t.equals("SEQEND")) {
                    poly = null;
                    cur = null;
                    continue;
                }
                cur = new Ent();
                cur.type = t;
                ents.add(cur);
                if (t.equals("POLYLINE")) {
                    poly = cur;
                    poly.vertices = new ArrayList<>();
                } else poly = null;
                continue;
            }
            if (cur == null) continue;
            if (pr[0].equals("8")) cur.layer = pr[1];
            cur.data.add(pr);
        }
        return ents;
    }

    public static Instance importDxf(Scene s, ComponentDef target, List<String[]> p, String name, Options opt) throws IOException {
        double scale = Double.isNaN(opt.unitScale) ? detectUnits(p) : opt.unitScale;
        if (Double.isNaN(scale)) scale = 0.001;

        // locate sections
        Map<String, int[]> sections = new HashMap<>();
        for (int i = 0; i < p.size(); i++) {
            if (p.get(i)[0].equals("0") && p.get(i)[1].equals("SECTION") && i + 1 < p.size() && p.get(i + 1)[0].equals("2")) {
                String sn = p.get(i + 1)[1];
                int j = i + 2;
                while (j < p.size() && !(p.get(j)[0].equals("0") && p.get(j)[1].equals("ENDSEC"))) j++;
                sections.put(sn, new int[]{i + 2, j});
                i = j;
            }
        }
        // layers (visibility)
        Map<String, Boolean> layerOn = new HashMap<>();
        int[] tables = sections.get("TABLES");
        if (tables != null) {
            List<Ent> tl = parseEntities(p, tables[0], tables[1]);
            for (Ent e : tl) if (e.type.equals("LAYER")) {
                String ln = e.s("2");
                if (ln != null) layerOn.put(ln, e.i("62", 7) >= 0 && (e.i("70", 0) & 1) == 0);
            }
        }
        // blocks
        Map<String, Block> blocks = new HashMap<>();
        int[] bs = sections.get("BLOCKS");
        if (bs != null) {
            List<Ent> all = parseEntities(p, bs[0], bs[1]);
            Block cur = null;
            for (Ent e : all) {
                if (e.type.equals("BLOCK")) {
                    cur = new Block();
                    cur.name = e.s("2");
                    cur.base = new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0));
                    if (cur.name != null) blocks.put(cur.name, cur);
                } else if (e.type.equals("ENDBLK")) {
                    cur = null;
                } else if (cur != null) {
                    cur.ents.add(e);
                }
            }
        }
        int[] es = sections.get("ENTITIES");
        if (es == null) throw new IOException("DXF has no ENTITIES section");
        List<Ent> ents = parseEntities(p, es[0], es[1]);

        ComponentDef root = new ComponentDef(s.uniqueDefName(name), true);
        s.defs.add(root);
        Map<String, ComponentDef> layerDefs = new LinkedHashMap<>();
        Ctx ctx = new Ctx(s, blocks, scale, opt);
        for (Ent e : ents) {
            ComponentDef ld = layerDefs.get(e.layer);
            if (ld == null) {
                ld = new ComponentDef(s.uniqueDefName("Layer " + e.layer), true);
                s.defs.add(ld);
                layerDefs.put(e.layer, ld);
            }
            ctx.addEntity(ld, e, 0);
        }
        for (Map.Entry<String, ComponentDef> en : layerDefs.entrySet()) {
            ComponentDef ld = en.getValue();
            if (ld.isEmpty()) {
                s.defs.remove(ld);
                continue;
            }
            if (opt.makeFaces) FaceBuilder.makeAllFaces(ld.mesh, new ArrayList<>(ld.mesh.edges));
            Instance li = new Instance(ld, Mat4.IDENTITY);
            Tag tag = s.tag(en.getKey());
            Boolean on = layerOn.get(en.getKey());
            if (on != null && !on) tag.visible = false;
            li.tag = tag;
            li.name = en.getKey();
            root.children.add(li);
        }
        if (root.isEmpty()) {
            s.defs.remove(root);
            throw new IOException("No drawable entities found (text, dimensions and hatches are skipped)");
        }
        Instance inst = new Instance(root, Mat4.IDENTITY);
        inst.tag = s.defaultTag();
        inst.name = name;
        target.children.add(inst);
        s.touch();
        return inst;
    }

    private static final class Ctx {
        final Scene s;
        final Map<String, Block> blocks;
        final double scale;
        final Options opt;

        Ctx(Scene s, Map<String, Block> blocks, double scale, Options opt) {
            this.s = s;
            this.blocks = blocks;
            this.scale = scale;
            this.opt = opt;
        }

        Vec3 sc(Vec3 v) { return v.mul(scale); }

        /** OCS -> WCS using the arbitrary axis algorithm. */
        Mat4 ocs(Ent e) {
            double nx = e.d("210", 0), ny = e.d("220", 0), nz = e.d("230", 1);
            Vec3 n = new Vec3(nx, ny, nz).normalize();
            if (Math.abs(n.x) < 1e-9 && Math.abs(n.y) < 1e-9 && n.z > 0) return Mat4.IDENTITY;
            Vec3 ax = (Math.abs(n.x) < 1.0 / 64 && Math.abs(n.y) < 1.0 / 64) ? Vec3.Y.cross(n).normalize() : Vec3.Z.cross(n).normalize();
            Vec3 ay = n.cross(ax).normalize();
            return new Mat4(new double[]{ax.x, ax.y, ax.z, 0, ay.x, ay.y, ay.z, 0, n.x, n.y, n.z, 0, 0, 0, 0, 1});
        }

        void line(ComponentDef d, Mat4 m, Vec3 a, Vec3 b) {
            Vec3 pa = sc(m.transformPoint(a)), pb = sc(m.transformPoint(b));
            if (pa.dist(pb) > 1e-6) d.mesh.edge(pa, pb);
        }

        void polyline(ComponentDef d, Mat4 m, List<Vec3> pts, List<Double> bulges, boolean closed) {
            int n = pts.size();
            if (n < 2) return;
            int segs = closed ? n : n - 1;
            for (int i = 0; i < segs; i++) {
                Vec3 a = pts.get(i), b = pts.get((i + 1) % n);
                double bulge = bulges != null && i < bulges.size() ? bulges.get(i) : 0;
                if (Math.abs(bulge) < 1e-9) {
                    line(d, m, a, b);
                } else {
                    // arc from bulge
                    double ang = 4 * Math.atan(bulge);
                    double chord = Math.hypot(b.x - a.x, b.y - a.y);
                    if (chord < 1e-12) continue;
                    double r = chord / (2 * Math.sin(Math.abs(ang) / 2));
                    double mx = (a.x + b.x) / 2, my = (a.y + b.y) / 2;
                    double h = Math.sqrt(Math.max(0, r * r - chord * chord / 4));
                    double dx = (b.x - a.x) / chord, dy = (b.y - a.y) / chord;
                    double sign = (bulge > 0) == (Math.abs(ang) < Math.PI) ? 1 : -1;
                    double cx = mx - dy * h * sign, cy = my + dx * h * sign;
                    double a0 = Math.atan2(a.y - cy, a.x - cx);
                    int k = Math.max(2, (int) Math.ceil(Math.abs(ang) / (2 * Math.PI) * opt.arcSegments));
                    Vec3 prev = a;
                    for (int j = 1; j <= k; j++) {
                        double t = a0 + ang * j / k;
                        Vec3 q = j == k ? b : new Vec3(cx + r * Math.cos(t), cy + r * Math.sin(t), a.z);
                        line(d, m, prev, q);
                        prev = q;
                    }
                }
            }
        }

        void arc(ComponentDef d, Mat4 m, Vec3 c, double r, double a0, double a1, boolean full) {
            if (full) {
                a0 = 0;
                a1 = 2 * Math.PI;
            } else {
                while (a1 <= a0) a1 += 2 * Math.PI;
            }
            int k = Math.max(3, (int) Math.ceil((a1 - a0) / (2 * Math.PI) * opt.arcSegments));
            Vec3 prev = null, first = null;
            for (int j = 0; j <= k; j++) {
                if (full && j == k) {
                    line(d, m, prev, first);
                    break;
                }
                double t = a0 + (a1 - a0) * j / k;
                Vec3 q = new Vec3(c.x + r * Math.cos(t), c.y + r * Math.sin(t), c.z);
                if (prev != null) line(d, m, prev, q);
                else first = q;
                prev = q;
            }
        }

        void addEntity(ComponentDef d, Ent e, int depth) {
            if (depth > 16) return;
            String t = e.type;
            Mat4 ocs = ocs(e);
            switch (t) {
                case "LINE":
                    line(d, Mat4.IDENTITY, new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0)), new Vec3(e.d("11", 0), e.d("21", 0), e.d("31", 0)));
                    break;
                case "LWPOLYLINE": {
                    List<Vec3> pts = new ArrayList<>();
                    List<Double> bulges = new ArrayList<>();
                    double elev = e.d("38", 0);
                    double x = 0;
                    boolean haveX = false;
                    for (String[] pr : e.data) {
                        if (pr[0].equals("10")) {
                            x = parse(pr[1]);
                            haveX = true;
                        } else if (pr[0].equals("20") && haveX) {
                            pts.add(new Vec3(x, parse(pr[1]), elev));
                            bulges.add(0.0);
                            haveX = false;
                        } else if (pr[0].equals("42") && !bulges.isEmpty()) {
                            bulges.set(bulges.size() - 1, parse(pr[1]));
                        }
                    }
                    polyline(d, ocs, pts, bulges, (e.i("70", 0) & 1) != 0);
                    break;
                }
                case "POLYLINE": {
                    int flags = e.i("70", 0);
                    if ((flags & 64) != 0) { // polyface mesh
                        List<Vec3> vs = new ArrayList<>();
                        for (Ent v : e.vertices) {
                            int vf = v.i("70", 0);
                            if ((vf & 64) != 0 && (vf & 128) != 0) vs.add(sc(new Vec3(v.d("10", 0), v.d("20", 0), v.d("30", 0))));
                        }
                        for (Ent v : e.vertices) {
                            int vf = v.i("70", 0);
                            if ((vf & 128) != 0 && (vf & 64) == 0) {
                                List<Vertex> l = new ArrayList<>();
                                for (String c : new String[]{"71", "72", "73", "74"}) {
                                    int idx = Math.abs(v.i(c, 0));
                                    if (idx > 0 && idx <= vs.size()) l.add(d.mesh.vertex(vs.get(idx - 1)));
                                }
                                if (l.size() >= 3) d.mesh.addFace(l, null);
                            }
                        }
                        break;
                    }
                    List<Vec3> pts = new ArrayList<>();
                    List<Double> bulges = new ArrayList<>();
                    for (Ent v : e.vertices) {
                        pts.add(new Vec3(v.d("10", 0), v.d("20", 0), v.d("30", e.d("30", 0))));
                        bulges.add(v.d("42", 0));
                    }
                    boolean is3d = (flags & 8) != 0;
                    polyline(d, is3d ? Mat4.IDENTITY : ocs, pts, bulges, (flags & 1) != 0);
                    break;
                }
                case "CIRCLE":
                    arc(d, ocs, new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0)), e.d("40", 0), 0, 0, true);
                    break;
                case "ARC":
                    arc(d, ocs, new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0)), e.d("40", 0),
                            Math.toRadians(e.d("50", 0)), Math.toRadians(e.d("51", 360)), false);
                    break;
                case "ELLIPSE": {
                    Vec3 c = new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0));
                    Vec3 maj = new Vec3(e.d("11", 1), e.d("21", 0), e.d("31", 0));
                    double ratio = e.d("40", 1);
                    double p0 = e.d("41", 0), p1 = e.d("42", 2 * Math.PI);
                    Vec3 n = new Vec3(e.d("210", 0), e.d("220", 0), e.d("230", 1)).normalize();
                    Vec3 min = n.cross(maj).mul(ratio);
                    while (p1 <= p0) p1 += 2 * Math.PI;
                    boolean full = Math.abs(p1 - p0 - 2 * Math.PI) < 1e-6;
                    int k = Math.max(4, (int) Math.ceil((p1 - p0) / (2 * Math.PI) * opt.arcSegments));
                    Vec3 prev = null, first = null;
                    for (int j = 0; j <= k; j++) {
                        if (full && j == k) {
                            line(d, Mat4.IDENTITY, prev, first);
                            break;
                        }
                        double tt = p0 + (p1 - p0) * j / k;
                        Vec3 q = c.add(maj.mul(Math.cos(tt))).add(min.mul(Math.sin(tt)));
                        if (prev != null) line(d, Mat4.IDENTITY, prev, q);
                        else first = q;
                        prev = q;
                    }
                    break;
                }
                case "SPLINE": {
                    List<Double> fx = e.all("11"), fy = e.all("21"), fz = e.all("31");
                    List<Double> cx = e.all("10"), cy = e.all("20"), cz = e.all("30");
                    List<Double> xs = fx.size() >= 2 ? fx : cx, ys = fx.size() >= 2 ? fy : cy, zs = fx.size() >= 2 ? fz : cz;
                    List<Vec3> pts = new ArrayList<>();
                    for (int i = 0; i < xs.size() && i < ys.size(); i++)
                        pts.add(new Vec3(xs.get(i), ys.get(i), i < zs.size() ? zs.get(i) : 0));
                    polyline(d, Mat4.IDENTITY, pts, null, (e.i("70", 0) & 1) != 0);
                    break;
                }
                case "3DFACE":
                case "SOLID": {
                    Vec3 a = sc(new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0)));
                    Vec3 b = sc(new Vec3(e.d("11", 0), e.d("21", 0), e.d("31", 0)));
                    Vec3 c = sc(new Vec3(e.d("12", 0), e.d("22", 0), e.d("32", 0)));
                    Vec3 dd = sc(new Vec3(e.d("13", e.d("12", 0)), e.d("23", e.d("22", 0)), e.d("33", e.d("32", 0))));
                    if (t.equals("SOLID")) { // SOLID vertex order is zig-zag
                        Vec3 tmp = c;
                        c = dd;
                        dd = tmp;
                        Mat4 o = ocs;
                        a = o.transformPoint(a); b = o.transformPoint(b); c = o.transformPoint(c); dd = o.transformPoint(dd);
                    }
                    List<Vertex> l = new ArrayList<>();
                    for (Vec3 v : new Vec3[]{a, b, c, dd}) {
                        Vertex vx = d.mesh.vertex(v);
                        if (!l.contains(vx)) l.add(vx);
                    }
                    if (l.size() >= 3) d.mesh.addFace(l, null);
                    break;
                }
                case "INSERT": {
                    Block b = blocks.get(e.s("2"));
                    if (b == null) break;
                    ComponentDef bd = blockDef(b, depth);
                    if (bd == null || bd.isEmpty()) break;
                    Vec3 ins = new Vec3(e.d("10", 0), e.d("20", 0), e.d("30", 0));
                    double sx = e.d("41", 1), sy = e.d("42", 1), sz = e.d("43", 1);
                    double rot = Math.toRadians(e.d("50", 0));
                    // transform in meters: OCS * T(ins*scale) * R * S
                    Mat4 tm = ocs.mul(Mat4.translation(ins.mul(scale))).mul(Mat4.rotation(Vec3.Z, rot)).mul(Mat4.scale(sx, sy, sz));
                    Instance i = new Instance(bd, tm);
                    i.tag = s.defaultTag();
                    i.name = b.name;
                    d.children.add(i);
                    break;
                }
                default:
                    break; // TEXT, MTEXT, DIMENSION, HATCH ... ignored
            }
        }

        ComponentDef blockDef(Block b, int depth) {
            if (b.def != null) return b.def;
            ComponentDef def = new ComponentDef(s.uniqueDefName(b.name), false);
            b.def = def;
            s.defs.add(def);
            for (Ent e : b.ents) addEntity(def, e, depth + 1);
            if (!b.base.near(Vec3.ZERO, 1e-12)) {
                Mat4 shift = Mat4.translation(b.base.mul(-scale));
                def.mesh.transformAll(shift);
                for (Instance i : def.children) i.transform = shift.mul(i.transform);
            }
            if (opt.makeFaces) FaceBuilder.makeAllFaces(def.mesh, new ArrayList<>(def.mesh.edges));
            return def;
        }
    }

    private static double parse(String s) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return 0; }
    }

    // ------------------------------ export ------------------------------

    /** Writes an R12-style ASCII DXF in millimeters (3DFACE + LINE), layers from tags. */
    public static void export(Scene s, OutputStream os) throws IOException {
        final PrintWriter w = new PrintWriter(new java.io.OutputStreamWriter(os, "ISO-8859-1"));
        final double k = 1000.0; // meters -> mm
        w.print("0\nSECTION\n2\nHEADER\n9\n$ACADVER\n1\nAC1009\n9\n$INSUNITS\n70\n4\n0\nENDSEC\n");
        w.print("0\nSECTION\n2\nTABLES\n0\nTABLE\n2\nLAYER\n70\n" + s.tags.size() + "\n");
        for (Tag t : s.tags) {
            w.print("0\nLAYER\n2\n" + layerName(t) + "\n70\n0\n62\n" + (t.visible ? 7 : -7) + "\n6\nCONTINUOUS\n");
        }
        w.print("0\nENDTAB\n0\nENDSEC\n");
        w.print("0\nSECTION\n2\nENTITIES\n");
        Flatten.walk(s, new Flatten.Visitor() {
            @Override
            public void face(String objectName, Tag tag, Material mat, Face f, Mat4 world, Vec3[] tri) {
                String ln = layerName(tag);
                for (int i = 0; i + 2 < tri.length; i += 3) {
                    w.print("0\n3DFACE\n8\n" + ln + "\n");
                    Vec3[] q = {tri[i], tri[i + 1], tri[i + 2], tri[i + 2]};
                    for (int j = 0; j < 4; j++) {
                        w.print((10 + j) + "\n" + n(q[j].x * k) + "\n" + (20 + j) + "\n" + n(q[j].y * k) + "\n" + (30 + j) + "\n" + n(q[j].z * k) + "\n");
                    }
                    w.print("70\n15\n"); // all edges invisible; edges are written as LINEs
                }
            }

            @Override
            public void edge(String objectName, Tag tag, Vec3 a, Vec3 b) {
                w.print("0\nLINE\n8\n" + layerName(tag) + "\n10\n" + n(a.x * k) + "\n20\n" + n(a.y * k) + "\n30\n" + n(a.z * k)
                        + "\n11\n" + n(b.x * k) + "\n21\n" + n(b.y * k) + "\n31\n" + n(b.z * k) + "\n");
            }

            @Override
            public void beginObject(String name, Tag tag) {}
        });
        w.print("0\nENDSEC\n0\nEOF\n");
        w.flush();
    }

    private static String layerName(Tag t) {
        if (t == null || t.name.equals("Untagged")) return "0";
        return t.name.replaceAll("[^A-Za-z0-9_\\-$]", "_");
    }

    private static String n(double v) { return String.format(Locale.US, "%.4f", v); }

    @SuppressWarnings("unused")
    private static void unused(Edge e) {}
}
