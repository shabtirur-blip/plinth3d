package com.shabeebsara.plinth.io;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Vertex;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * COLLADA 1.4.1 writer. SketchUp (all editions) opens these via File > Import.
 * Components become library nodes, so they come back as components.
 */
public final class DaeExporter {
    private final Scene scene;
    private final Writer w;
    private final Map<Material, String> matIds = new IdentityHashMap<>();
    private final Map<ComponentDef, String> defIds = new IdentityHashMap<>();
    private final Map<ComponentDef, String> geomIds = new IdentityHashMap<>();
    private static final String DEFAULT_MAT = "plinth_default";

    private DaeExporter(Scene scene, OutputStream os) {
        this.scene = scene;
        this.w = new java.io.BufferedWriter(new OutputStreamWriter(os, java.nio.charset.Charset.forName("UTF-8")));
    }

    public static void export(Scene scene, OutputStream os) throws IOException {
        DaeExporter e = new DaeExporter(scene, os);
        e.run();
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '<') b.append("&lt;");
            else if (c == '>') b.append("&gt;");
            else if (c == '&') b.append("&amp;");
            else if (c == '"') b.append("&quot;");
            else b.append(c);
        }
        return b.toString();
    }

    private static String id(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) b.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
        if (b.length() == 0 || !Character.isLetter(b.charAt(0))) b.insert(0, 'n');
        return b.toString();
    }

    private static String f(double v) {
        if (Math.abs(v) < 1e-12) return "0";
        String s = String.format(Locale.US, "%.6f", v);
        // trim zeros
        if (s.indexOf('.') >= 0) {
            int e = s.length();
            while (e > 0 && s.charAt(e - 1) == '0') e--;
            if (e > 0 && s.charAt(e - 1) == '.') e--;
            s = s.substring(0, e);
        }
        return s;
    }

    private void run() throws IOException {
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        df.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = df.format(new Date());
        w.write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        w.write("<COLLADA xmlns=\"http://www.collada.org/2005/11/COLLADASchema\" version=\"1.4.1\">\n");
        w.write("  <asset>\n    <contributor><authoring_tool>Plinth by Shabeeb Sara</authoring_tool></contributor>\n");
        w.write("    <created>" + now + "</created>\n    <modified>" + now + "</modified>\n");
        w.write("    <unit name=\"meter\" meter=\"1\"/>\n    <up_axis>Z_UP</up_axis>\n  </asset>\n");

        // materials
        int mi = 0;
        for (Material m : scene.materials) matIds.put(m, "mat" + (mi++) + "_" + id(m.name));
        w.write("  <library_effects>\n");
        writeEffect(DEFAULT_MAT, 0.88, 0.88, 0.86, 1);
        for (Material m : scene.materials) writeEffect(matIds.get(m), m.r(), m.g(), m.b(), m.opacity);
        w.write("  </library_effects>\n  <library_materials>\n");
        w.write("    <material id=\"" + DEFAULT_MAT + "-material\" name=\"" + DEFAULT_MAT + "\"><instance_effect url=\"#" + DEFAULT_MAT + "-effect\"/></material>\n");
        for (Material m : scene.materials) {
            String i = matIds.get(m);
            w.write("    <material id=\"" + i + "-material\" name=\"" + esc(m.name) + "\"><instance_effect url=\"#" + i + "-effect\"/></material>\n");
        }
        w.write("  </library_materials>\n");

        // geometries
        List<ComponentDef> all = new ArrayList<>();
        all.add(scene.root);
        all.addAll(scene.defs);
        int di = 0;
        for (ComponentDef d : all) {
            String base = d == scene.root ? "model" : "def" + (di++) + "_" + id(d.name);
            defIds.put(d, base);
        }
        w.write("  <library_geometries>\n");
        for (ComponentDef d : all) {
            if (d.mesh.faces.isEmpty() && d.mesh.edges.isEmpty()) continue;
            String g = defIds.get(d) + "-mesh";
            geomIds.put(d, g);
            writeGeometry(d, g);
        }
        w.write("  </library_geometries>\n");

        // library nodes for definitions
        w.write("  <library_nodes>\n");
        for (ComponentDef d : scene.defs) {
            w.write("    <node id=\"" + defIds.get(d) + "\" name=\"" + esc(d.name) + "\">\n");
            writeNodeContent(d, "      ");
            w.write("    </node>\n");
        }
        w.write("  </library_nodes>\n");

        w.write("  <library_visual_scenes>\n    <visual_scene id=\"scene\" name=\"Plinth\">\n");
        w.write("      <node id=\"model-node\" name=\"Plinth\">\n");
        writeNodeContent(scene.root, "        ");
        w.write("      </node>\n    </visual_scene>\n  </library_visual_scenes>\n");
        w.write("  <scene><instance_visual_scene url=\"#scene\"/></scene>\n</COLLADA>\n");
        w.flush();
    }

    private int instCounter = 0;

    private void writeNodeContent(ComponentDef d, String ind) throws IOException {
        String g = geomIds.get(d);
        if (g != null) {
            w.write(ind + "<instance_geometry url=\"#" + g + "\">\n");
            w.write(ind + "  <bind_material><technique_common>\n");
            w.write(ind + "    <instance_material symbol=\"" + DEFAULT_MAT + "\" target=\"#" + DEFAULT_MAT + "-material\"/>\n");
            for (Material m : usedMaterials(d)) {
                String i = matIds.get(m);
                w.write(ind + "    <instance_material symbol=\"" + i + "\" target=\"#" + i + "-material\"/>\n");
            }
            w.write(ind + "  </technique_common></bind_material>\n");
            w.write(ind + "</instance_geometry>\n");
        }
        for (Instance i : d.children) {
            String nm = i.name != null && !i.name.isEmpty() ? i.name : i.def.name;
            w.write(ind + "<node id=\"inst" + (instCounter++) + "\" name=\"" + esc(nm) + "\">\n");
            w.write(ind + "  <matrix>" + matrix(i.transform) + "</matrix>\n");
            w.write(ind + "  <instance_node url=\"#" + defIds.get(i.def) + "\"/>\n");
            w.write(ind + "</node>\n");
        }
    }

    private static String matrix(Mat4 m) {
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < 4; r++)
            for (int c = 0; c < 4; c++) {
                if (b.length() > 0) b.append(' ');
                b.append(f(m.get(r, c)));
            }
        return b.toString();
    }

    private List<Material> usedMaterials(ComponentDef d) {
        List<Material> l = new ArrayList<>();
        for (Face fc : d.mesh.faces) {
            if (fc.material != null && matIds.containsKey(fc.material) && !l.contains(fc.material)) l.add(fc.material);
            if (fc.backMaterial != null && matIds.containsKey(fc.backMaterial) && !l.contains(fc.backMaterial)) l.add(fc.backMaterial);
        }
        return l;
    }

    private void writeEffect(String idv, double r, double g, double b, double a) throws IOException {
        w.write("    <effect id=\"" + idv + "-effect\"><profile_COMMON><technique sid=\"common\"><lambert>\n");
        w.write("      <diffuse><color>" + f(r) + " " + f(g) + " " + f(b) + " 1</color></diffuse>\n");
        if (a < 0.999) {
            w.write("      <transparent opaque=\"A_ONE\"><color>1 1 1 " + f(a) + "</color></transparent>\n");
            w.write("      <transparency><float>1</float></transparency>\n");
        }
        w.write("    </lambert></technique></profile_COMMON></effect>\n");
    }

    private void writeGeometry(ComponentDef d, String g) throws IOException {
        List<Vertex> vs = d.mesh.vertices;
        Map<Vertex, Integer> vi = new IdentityHashMap<>();
        for (int i = 0; i < vs.size(); i++) vi.put(vs.get(i), i);
        // normals: one per face side
        List<Vec3> normals = new ArrayList<>();
        Map<String, List<int[]>> byMat = new LinkedHashMap<>();
        for (Face fc : d.mesh.faces) {
            Vec3 n = fc.normal();
            int ni = normals.size();
            normals.add(n);
            normals.add(n.neg());
            int[] t = fc.triangles();
            List<Vertex> tv = fc.triVerts();
            String front = fc.material != null && matIds.containsKey(fc.material) ? matIds.get(fc.material) : DEFAULT_MAT;
            List<int[]> lf = byMat.get(front);
            if (lf == null) byMat.put(front, lf = new ArrayList<>());
            for (int i = 0; i + 2 < t.length; i += 3) {
                lf.add(new int[]{vi.get(tv.get(t[i])), ni, vi.get(tv.get(t[i + 1])), ni, vi.get(tv.get(t[i + 2])), ni});
            }
            if (fc.backMaterial != null && matIds.containsKey(fc.backMaterial)) {
                String back = matIds.get(fc.backMaterial);
                List<int[]> lb = byMat.get(back);
                if (lb == null) byMat.put(back, lb = new ArrayList<>());
                for (int i = 0; i + 2 < t.length; i += 3) {
                    lb.add(new int[]{vi.get(tv.get(t[i])), ni + 1, vi.get(tv.get(t[i + 2])), ni + 1, vi.get(tv.get(t[i + 1])), ni + 1});
                }
            }
        }
        w.write("    <geometry id=\"" + g + "\" name=\"" + esc(d.name) + "\"><mesh>\n");
        w.write("      <source id=\"" + g + "-pos\"><float_array id=\"" + g + "-pos-array\" count=\"" + vs.size() * 3 + "\">");
        StringBuilder sb = new StringBuilder();
        for (Vertex v : vs) sb.append(f(v.p.x)).append(' ').append(f(v.p.y)).append(' ').append(f(v.p.z)).append(' ');
        w.write(sb.toString().trim());
        w.write("</float_array><technique_common><accessor source=\"#" + g + "-pos-array\" count=\"" + vs.size() + "\" stride=\"3\">"
                + "<param name=\"X\" type=\"float\"/><param name=\"Y\" type=\"float\"/><param name=\"Z\" type=\"float\"/></accessor></technique_common></source>\n");
        sb.setLength(0);
        for (Vec3 n : normals) sb.append(f(n.x)).append(' ').append(f(n.y)).append(' ').append(f(n.z)).append(' ');
        w.write("      <source id=\"" + g + "-nrm\"><float_array id=\"" + g + "-nrm-array\" count=\"" + normals.size() * 3 + "\">");
        w.write(sb.toString().trim());
        w.write("</float_array><technique_common><accessor source=\"#" + g + "-nrm-array\" count=\"" + normals.size() + "\" stride=\"3\">"
                + "<param name=\"X\" type=\"float\"/><param name=\"Y\" type=\"float\"/><param name=\"Z\" type=\"float\"/></accessor></technique_common></source>\n");
        w.write("      <vertices id=\"" + g + "-vtx\"><input semantic=\"POSITION\" source=\"#" + g + "-pos\"/></vertices>\n");
        for (Map.Entry<String, List<int[]>> en : byMat.entrySet()) {
            List<int[]> tris = en.getValue();
            w.write("      <triangles material=\"" + en.getKey() + "\" count=\"" + tris.size() + "\">"
                    + "<input semantic=\"VERTEX\" source=\"#" + g + "-vtx\" offset=\"0\"/>"
                    + "<input semantic=\"NORMAL\" source=\"#" + g + "-nrm\" offset=\"1\"/><p>");
            sb.setLength(0);
            for (int[] t : tris) for (int k : t) sb.append(k).append(' ');
            w.write(sb.toString().trim());
            w.write("</p></triangles>\n");
        }
        // edges as lines (hard edges only)
        List<Edge> hard = new ArrayList<>();
        for (Edge e : d.mesh.edges) if (!e.soft) hard.add(e);
        if (!hard.isEmpty()) {
            w.write("      <lines count=\"" + hard.size() + "\"><input semantic=\"VERTEX\" source=\"#" + g + "-vtx\" offset=\"0\"/><p>");
            sb.setLength(0);
            for (Edge e : hard) sb.append(vi.get(e.a)).append(' ').append(vi.get(e.b)).append(' ');
            w.write(sb.toString().trim());
            w.write("</p></lines>\n");
        }
        w.write("    </mesh></geometry>\n");
    }
}
