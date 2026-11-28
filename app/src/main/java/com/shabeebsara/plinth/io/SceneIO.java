package com.shabeebsara.plinth.io;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Dimension;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Tag;
import com.shabeebsara.plinth.model.Units;
import com.shabeebsara.plinth.model.Vertex;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Native .plinth format (gzipped binary). Also used for undo snapshots. */
public final class SceneIO {
    private static final int MAGIC = 0x504C4E54; // "PLNT"
    private static final int VERSION = 1;

    private SceneIO() {}

    public static void save(Scene s, OutputStream os) throws IOException {
        GZIPOutputStream gz = new GZIPOutputStream(os);
        DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(gz));
        write(s, out);
        out.flush();
        gz.finish();
    }

    public static Scene load(InputStream is) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new GZIPInputStream(is)));
        return read(in);
    }

    public static byte[] snapshot(Scene s) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(64 * 1024);
            DataOutputStream out = new DataOutputStream(bo);
            write(s, out);
            out.flush();
            return bo.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static Scene restore(byte[] data) {
        try {
            return read(new DataInputStream(new ByteArrayInputStream(data)));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void write(Scene s, DataOutputStream out) throws IOException {
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeInt(s.units.ordinal());
        Map<Material, Integer> mi = new IdentityHashMap<>();
        out.writeInt(s.materials.size());
        for (int i = 0; i < s.materials.size(); i++) {
            Material m = s.materials.get(i);
            mi.put(m, i);
            out.writeUTF(m.name);
            out.writeInt(m.color);
            out.writeFloat(m.opacity);
        }
        Map<Tag, Integer> ti = new IdentityHashMap<>();
        out.writeInt(s.tags.size());
        for (int i = 0; i < s.tags.size(); i++) {
            Tag t = s.tags.get(i);
            ti.put(t, i);
            out.writeUTF(t.name);
            out.writeBoolean(t.visible);
        }
        Map<ComponentDef, Integer> di = new IdentityHashMap<>();
        List<ComponentDef> defs = new ArrayList<>(s.defs);
        out.writeInt(defs.size());
        for (int i = 0; i < defs.size(); i++) {
            di.put(defs.get(i), i);
            out.writeUTF(defs.get(i).name);
            out.writeBoolean(defs.get(i).isGroup);
        }
        writeDef(s.root, out, mi, ti, di);
        for (ComponentDef d : defs) writeDef(d, out, mi, ti, di);
        out.writeInt(s.dims.size());
        for (Dimension dm : s.dims) {
            for (Vec3 v : new Vec3[]{dm.a, dm.b, dm.offset}) {
                out.writeDouble(v.x);
                out.writeDouble(v.y);
                out.writeDouble(v.z);
            }
        }
    }

    private static void writeDef(ComponentDef d, DataOutputStream out, Map<Material, Integer> mi,
                                 Map<Tag, Integer> ti, Map<ComponentDef, Integer> di) throws IOException {
        Mesh m = d.mesh;
        Map<Vertex, Integer> vi = new IdentityHashMap<>();
        out.writeInt(m.vertices.size());
        for (int i = 0; i < m.vertices.size(); i++) {
            Vertex v = m.vertices.get(i);
            vi.put(v, i);
            out.writeDouble(v.p.x);
            out.writeDouble(v.p.y);
            out.writeDouble(v.p.z);
        }
        out.writeInt(m.edges.size());
        for (Edge e : m.edges) {
            out.writeInt(vi.get(e.a));
            out.writeInt(vi.get(e.b));
            out.writeBoolean(e.soft);
        }
        out.writeInt(m.faces.size());
        for (Face f : m.faces) {
            writeLoop(f.outer, vi, out);
            out.writeInt(f.holes.size());
            for (List<Vertex> h : f.holes) writeLoop(h, vi, out);
            out.writeInt(f.material == null || !mi.containsKey(f.material) ? -1 : mi.get(f.material));
            out.writeInt(f.backMaterial == null || !mi.containsKey(f.backMaterial) ? -1 : mi.get(f.backMaterial));
        }
        out.writeInt(d.children.size());
        for (Instance i : d.children) {
            Integer idx = di.get(i.def);
            out.writeInt(idx == null ? -1 : idx);
            for (int k = 0; k < 16; k++) out.writeDouble(i.transform.m[k]);
            out.writeInt(i.tag == null || !ti.containsKey(i.tag) ? 0 : ti.get(i.tag));
            out.writeUTF(i.name == null ? "" : i.name);
            out.writeInt(i.material == null || !mi.containsKey(i.material) ? -1 : mi.get(i.material));
        }
    }

    private static void writeLoop(List<Vertex> l, Map<Vertex, Integer> vi, DataOutputStream out) throws IOException {
        out.writeInt(l.size());
        for (Vertex v : l) out.writeInt(vi.get(v));
    }

    private static Scene read(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Not a Plinth file");
        int ver = in.readInt();
        if (ver > VERSION) throw new IOException("File made by a newer Plinth version");
        Scene s = new Scene();
        s.tags.clear();
        int u = in.readInt();
        s.units = Units.values()[Math.max(0, Math.min(Units.values().length - 1, u))];
        int nm = in.readInt();
        List<Material> mats = new ArrayList<>();
        for (int i = 0; i < nm; i++) {
            Material m = new Material(in.readUTF(), in.readInt());
            m.opacity = in.readFloat();
            mats.add(m);
            s.materials.add(m);
        }
        int nt = in.readInt();
        for (int i = 0; i < nt; i++) {
            Tag t = new Tag(in.readUTF());
            t.visible = in.readBoolean();
            s.tags.add(t);
        }
        if (s.tags.isEmpty()) s.tags.add(new Tag("Untagged"));
        int nd = in.readInt();
        List<ComponentDef> defs = new ArrayList<>();
        for (int i = 0; i < nd; i++) {
            ComponentDef d = new ComponentDef(in.readUTF(), in.readBoolean());
            defs.add(d);
            s.defs.add(d);
        }
        readDef(s.root, in, mats, s.tags, defs);
        for (ComponentDef d : defs) readDef(d, in, mats, s.tags, defs);
        int ndim = in.readInt();
        for (int i = 0; i < ndim; i++) {
            Vec3[] v = new Vec3[3];
            for (int k = 0; k < 3; k++) v[k] = new Vec3(in.readDouble(), in.readDouble(), in.readDouble());
            s.dims.add(new Dimension(v[0], v[1], v[2]));
        }
        return s;
    }

    private static void readDef(ComponentDef d, DataInputStream in, List<Material> mats, List<Tag> tags,
                                List<ComponentDef> defs) throws IOException {
        Mesh m = d.mesh;
        int nv = in.readInt();
        Vertex[] vs = new Vertex[nv];
        for (int i = 0; i < nv; i++) vs[i] = m.vertex(new Vec3(in.readDouble(), in.readDouble(), in.readDouble()));
        int ne = in.readInt();
        for (int i = 0; i < ne; i++) {
            Edge e = m.edge(vs[in.readInt()], vs[in.readInt()]);
            boolean soft = in.readBoolean();
            if (e != null) e.soft = soft;
        }
        int nf = in.readInt();
        for (int i = 0; i < nf; i++) {
            List<Vertex> outer = readLoop(in, vs);
            int nh = in.readInt();
            List<List<Vertex>> holes = new ArrayList<>();
            for (int k = 0; k < nh; k++) holes.add(readLoop(in, vs));
            int mf = in.readInt(), mb = in.readInt();
            Face f = m.addFace(outer, holes);
            if (f != null) {
                f.material = mf >= 0 && mf < mats.size() ? mats.get(mf) : null;
                f.backMaterial = mb >= 0 && mb < mats.size() ? mats.get(mb) : null;
            }
        }
        int nc = in.readInt();
        for (int i = 0; i < nc; i++) {
            int di = in.readInt();
            double[] t = new double[16];
            for (int k = 0; k < 16; k++) t[k] = in.readDouble();
            int tg = in.readInt();
            String name = in.readUTF();
            int mi = in.readInt();
            if (di < 0 || di >= defs.size()) continue;
            Instance inst = new Instance(defs.get(di), new Mat4(t));
            inst.tag = tg >= 0 && tg < tags.size() ? tags.get(tg) : tags.get(0);
            inst.name = name;
            inst.material = mi >= 0 && mi < mats.size() ? mats.get(mi) : null;
            d.children.add(inst);
        }
    }

    private static List<Vertex> readLoop(DataInputStream in, Vertex[] vs) throws IOException {
        int n = in.readInt();
        List<Vertex> l = new ArrayList<>(n);
        for (int i = 0; i < n; i++) l.add(vs[in.readInt()]);
        return l;
    }

    /** Helper for importers: map from name to material, creating as needed. */
    public static Map<String, Material> materialMap(Scene s) {
        Map<String, Material> m = new HashMap<>();
        for (Material x : s.materials) m.put(x.name, x);
        return m;
    }
}
