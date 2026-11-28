package com.shabeebsara.plinth.io;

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

import java.util.List;

/** Walks the scene in world coordinates (for flat formats: OBJ, STL, DXF). */
public final class Flatten {
    public interface Visitor {
        /** Called once per face, polygon outer loop + holes in world space. */
        void face(String objectName, Tag tag, Material mat, Face f, Mat4 world, Vec3[] tri);

        void edge(String objectName, Tag tag, Vec3 a, Vec3 b);

        void beginObject(String name, Tag tag);
    }

    private Flatten() {}

    public static void walk(Scene s, Visitor v) {
        v.beginObject("Model", s.defaultTag());
        walk(s.root, Mat4.IDENTITY, "Model", s.defaultTag(), null, v, 0);
    }

    private static void walk(ComponentDef d, Mat4 m, String name, Tag tag, Material inherited, Visitor v, int depth) {
        if (depth > 32) return;
        boolean mirror = m.determinant3() < 0;
        for (Face f : d.mesh.faces) {
            Material mat = f.material != null ? f.material : inherited;
            int[] t = f.triangles();
            List<Vertex> tv = f.triVerts();
            Vec3[] tri = new Vec3[t.length];
            for (int i = 0; i + 2 < t.length; i += 3) {
                Vec3 a = m.transformPoint(tv.get(t[i]).p), b = m.transformPoint(tv.get(t[i + 1]).p), c = m.transformPoint(tv.get(t[i + 2]).p);
                tri[i] = a;
                tri[i + 1] = mirror ? c : b;
                tri[i + 2] = mirror ? b : c;
            }
            v.face(name, tag, mat, f, m, tri);
        }
        for (Edge e : d.mesh.edges) {
            if (e.soft) continue;
            v.edge(name, tag, m.transformPoint(e.a.p), m.transformPoint(e.b.p));
        }
        int k = 0;
        for (Instance i : d.children) {
            if (i.tag != null && !i.tag.visible) continue;
            String nm = (i.name != null && !i.name.isEmpty() ? i.name : i.def.name);
            String full = name.equals("Model") ? nm : name + "/" + nm;
            full = full + "_" + (k++);
            Tag t = i.tag != null && i.tag != null && !"Untagged".equals(i.tag.name) ? i.tag : tag;
            v.beginObject(full, t);
            walk(i.def, m.mul(i.transform), full, t, i.material != null ? i.material : inherited, v, depth + 1);
        }
    }
}
