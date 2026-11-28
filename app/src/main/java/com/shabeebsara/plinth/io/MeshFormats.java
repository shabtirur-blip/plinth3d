package com.shabeebsara.plinth.io;

import com.shabeebsara.plinth.edit.Cleanup;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Tag;
import com.shabeebsara.plinth.model.Vertex;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** OBJ and STL import/export. */
public final class MeshFormats {
    private MeshFormats() {}

    // ------------------------- OBJ export -------------------------

    /** Writes a zip containing model.obj and model.mtl. */
    public static void exportObjZip(Scene s, OutputStream os, String baseName) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(os);
        ByteArrayOutputStream obj = new ByteArrayOutputStream(), mtl = new ByteArrayOutputStream();
        exportObj(s, obj, mtl, baseName + ".mtl");
        zip.putNextEntry(new ZipEntry(baseName + ".obj"));
        obj.writeTo(zip);
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry(baseName + ".mtl"));
        mtl.writeTo(zip);
        zip.closeEntry();
        zip.finish();
    }

    private static String fmt(double v) { return String.format(Locale.US, "%.6f", v); }

    public static void exportObj(Scene s, OutputStream objOut, OutputStream mtlOut, String mtlName) throws IOException {
        final PrintWriter o = new PrintWriter(new java.io.OutputStreamWriter(objOut, "UTF-8"));
        PrintWriter m = new PrintWriter(new java.io.OutputStreamWriter(mtlOut, "UTF-8"));
        m.println("# Plinth by Shabeeb Sara");
        m.println("newmtl default");
        m.println("Kd 0.880000 0.880000 0.860000");
        m.println("d 1.0");
        final Map<Material, String> names = new IdentityHashMap<>();
        int i = 0;
        for (Material mat : s.materials) {
            String n = "m" + (i++) + "_" + mat.name.replaceAll("[^A-Za-z0-9_\\-]", "_");
            names.put(mat, n);
            m.println("newmtl " + n);
            m.println("Kd " + fmt(mat.r()) + " " + fmt(mat.g()) + " " + fmt(mat.b()));
            m.println("d " + fmt(mat.opacity));
        }
        m.flush();
        o.println("# Plinth by Shabeeb Sara - units: meters, Z up");
        o.println("mtllib " + mtlName);
        final int[] vcount = {0};
        final String[] cur = {""};
        Flatten.walk(s, new Flatten.Visitor() {
            @Override
            public void face(String objectName, Tag tag, Material mat, Face f, Mat4 world, Vec3[] tri) {
                String mn = mat != null && names.containsKey(mat) ? names.get(mat) : "default";
                if (!mn.equals(cur[0])) {
                    o.println("usemtl " + mn);
                    cur[0] = mn;
                }
                if (f.holes.isEmpty()) {
                    // write the polygon as an n-gon
                    StringBuilder b = new StringBuilder("f");
                    boolean mirror = world.determinant3() < 0;
                    List<Vertex> l = f.outer;
                    int n = l.size();
                    for (int k = 0; k < n; k++) {
                        Vertex v = l.get(mirror ? n - 1 - k : k);
                        Vec3 p = world.transformPoint(v.p);
                        o.println("v " + fmt(p.x) + " " + fmt(p.y) + " " + fmt(p.z));
                        vcount[0]++;
                        b.append(' ').append(vcount[0]);
                    }
                    o.println(b);
                } else {
                    for (int k = 0; k + 2 < tri.length; k += 3) {
                        for (int j = 0; j < 3; j++) o.println("v " + fmt(tri[k + j].x) + " " + fmt(tri[k + j].y) + " " + fmt(tri[k + j].z));
                        o.println("f " + (vcount[0] + 1) + " " + (vcount[0] + 2) + " " + (vcount[0] + 3));
                        vcount[0] += 3;
                    }
                }
            }

            @Override
            public void edge(String objectName, Tag tag, Vec3 a, Vec3 b) {}

            @Override
            public void beginObject(String name, Tag tag) {
                o.println("o " + name.replace(' ', '_'));
                cur[0] = "";
            }
        });
        o.flush();
    }

    // ------------------------- OBJ import -------------------------

    public static Instance importObj(Scene s, ComponentDef target, InputStream is, String name, double unitScale) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        List<Vec3> vs = new ArrayList<>();
        ComponentDef root = new ComponentDef(s.uniqueDefName(name), true);
        s.defs.add(root);
        ComponentDef cur = null;
        Map<String, Material> mats = new HashMap<>();
        Material curMat = null;
        Map<Vec3, Vertex> unused = null;
        List<ComponentDef> all = new ArrayList<>();
        String line;
        int faces = 0;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] t = line.split("\\s+");
            switch (t[0]) {
                case "v":
                    if (t.length >= 4) vs.add(new Vec3(d(t[1]) * unitScale, d(t[2]) * unitScale, d(t[3]) * unitScale));
                    break;
                case "o":
                case "g": {
                    String gn = t.length > 1 ? line.substring(t[0].length()).trim() : "Group";
                    cur = new ComponentDef(s.uniqueDefName(gn), true);
                    s.defs.add(cur);
                    all.add(cur);
                    Instance gi = new Instance(cur, Mat4.IDENTITY);
                    gi.tag = s.defaultTag();
                    gi.name = gn;
                    root.children.add(gi);
                    break;
                }
                case "usemtl": {
                    String mn = t.length > 1 ? t[1] : "default";
                    curMat = mats.get(mn);
                    if (curMat == null) {
                        int h = mn.hashCode();
                        curMat = s.material(mn, Material.rgb(0.55 + ((h & 0xff) / 255.0) * 0.4, 0.55 + (((h >> 8) & 0xff) / 255.0) * 0.4, 0.55 + (((h >> 16) & 0xff) / 255.0) * 0.4));
                        mats.put(mn, curMat);
                    }
                    break;
                }
                case "f": {
                    if (cur == null) {
                        cur = root;
                        if (!all.contains(root)) all.add(root);
                    }
                    List<Vertex> l = new ArrayList<>();
                    for (int k = 1; k < t.length; k++) {
                        String idx = t[k];
                        int sl = idx.indexOf('/');
                        if (sl >= 0) idx = idx.substring(0, sl);
                        int vi;
                        try { vi = Integer.parseInt(idx); } catch (NumberFormatException e) { continue; }
                        vi = vi < 0 ? vs.size() + vi : vi - 1;
                        if (vi < 0 || vi >= vs.size()) continue;
                        l.add(cur.mesh.vertex(vs.get(vi)));
                    }
                    if (l.size() >= 3) {
                        Face f = cur.mesh.addFace(l, null);
                        if (f != null) {
                            f.material = curMat;
                            faces++;
                        }
                    }
                    break;
                }
                case "l": {
                    if (cur == null) { cur = root; if (!all.contains(root)) all.add(root); }
                    for (int k = 1; k + 1 < t.length; k++) {
                        try {
                            int a = Integer.parseInt(t[k].split("/")[0]), b = Integer.parseInt(t[k + 1].split("/")[0]);
                            a = a < 0 ? vs.size() + a : a - 1;
                            b = b < 0 ? vs.size() + b : b - 1;
                            if (a >= 0 && b >= 0 && a < vs.size() && b < vs.size()) cur.mesh.edge(vs.get(a), vs.get(b));
                        } catch (NumberFormatException ignored) {}
                    }
                    break;
                }
                default:
                    break;
            }
        }
        // drop empty sub groups
        for (int k = root.children.size() - 1; k >= 0; k--) {
            Instance ci = root.children.get(k);
            if (ci.def.isEmpty()) {
                root.children.remove(k);
                s.defs.remove(ci.def);
            }
        }
        if (root.children.size() == 1 && root.mesh.faces.isEmpty()) {
            // single group: flatten one level
            ComponentDef only = root.children.get(0).def;
            root.children.clear();
            Ops_copy(only, root);
            s.defs.remove(only);
            all.remove(only);
            all.add(root);
        }
        for (ComponentDef d : all) Cleanup.tidyImported(d.mesh, 20000);
        if (root.isEmpty()) {
            s.defs.remove(root);
            throw new IOException("No geometry found in OBJ file");
        }
        Instance inst = new Instance(root, Mat4.IDENTITY);
        inst.tag = s.defaultTag();
        inst.name = name;
        target.children.add(inst);
        s.touch();
        return inst;
    }

    private static void Ops_copy(ComponentDef src, ComponentDef dst) {
        com.shabeebsara.plinth.edit.Ops.copyGeometryInto(src, dst.mesh, Mat4.IDENTITY);
        dst.children.addAll(src.children);
    }

    private static double d(String s) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return 0; }
    }

    // ------------------------- STL -------------------------

    public static void exportStl(Scene s, OutputStream os) throws IOException {
        final List<Vec3> tris = new ArrayList<>();
        Flatten.walk(s, new Flatten.Visitor() {
            @Override
            public void face(String objectName, Tag tag, Material mat, Face f, Mat4 world, Vec3[] tri) {
                for (Vec3 v : tri) tris.add(v);
            }

            @Override
            public void edge(String objectName, Tag tag, Vec3 a, Vec3 b) {}

            @Override
            public void beginObject(String name, Tag tag) {}
        });
        int n = tris.size() / 3;
        ByteBuffer bb = ByteBuffer.allocate(84 + n * 50).order(ByteOrder.LITTLE_ENDIAN);
        byte[] header = new byte[80];
        byte[] h = "Plinth by Shabeeb Sara - units: meters".getBytes("US-ASCII");
        System.arraycopy(h, 0, header, 0, Math.min(80, h.length));
        bb.put(header);
        bb.putInt(n);
        for (int i = 0; i < n; i++) {
            Vec3 a = tris.get(i * 3), b = tris.get(i * 3 + 1), c = tris.get(i * 3 + 2);
            Vec3 nn = b.sub(a).cross(c.sub(a)).normalize();
            bb.putFloat((float) nn.x).putFloat((float) nn.y).putFloat((float) nn.z);
            for (Vec3 v : new Vec3[]{a, b, c}) bb.putFloat((float) v.x).putFloat((float) v.y).putFloat((float) v.z);
            bb.putShort((short) 0);
        }
        os.write(bb.array());
        os.flush();
    }

    public static Instance importStl(Scene s, ComponentDef target, InputStream is, String name, double unitScale) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int r;
        while ((r = is.read(buf)) > 0) bo.write(buf, 0, r);
        byte[] data = bo.toByteArray();
        ComponentDef def = new ComponentDef(s.uniqueDefName(name), true);
        s.defs.add(def);
        Mesh m = def.mesh;
        boolean binary = false;
        if (data.length >= 84) {
            int n = ByteBuffer.wrap(data, 80, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (n >= 0 && 84L + 50L * n == data.length) binary = true;
        }
        if (binary) {
            ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            bb.position(80);
            int n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.getFloat(); bb.getFloat(); bb.getFloat();
                List<Vertex> l = new ArrayList<>(3);
                for (int k = 0; k < 3; k++)
                    l.add(m.vertex(new Vec3(bb.getFloat() * unitScale, bb.getFloat() * unitScale, bb.getFloat() * unitScale)));
                bb.getShort();
                m.addFace(l, null);
            }
        } else {
            BufferedReader br = new BufferedReader(new InputStreamReader(new java.io.ByteArrayInputStream(data), "US-ASCII"));
            String line;
            List<Vertex> l = new ArrayList<>();
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("vertex")) {
                    String[] t = line.split("\\s+");
                    if (t.length >= 4) l.add(m.vertex(new Vec3(d(t[1]) * unitScale, d(t[2]) * unitScale, d(t[3]) * unitScale)));
                } else if (line.startsWith("endloop")) {
                    if (l.size() >= 3) m.addFace(new ArrayList<>(l), null);
                    l.clear();
                }
            }
        }
        Cleanup.tidyImported(m, 20000);
        if (def.isEmpty()) {
            s.defs.remove(def);
            throw new IOException("No triangles found in STL file");
        }
        Instance inst = new Instance(def, Mat4.IDENTITY);
        inst.tag = s.defaultTag();
        inst.name = name;
        target.children.add(inst);
        s.touch();
        return inst;
    }
}
