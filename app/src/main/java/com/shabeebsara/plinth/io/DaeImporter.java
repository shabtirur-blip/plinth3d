package com.shabeebsara.plinth.io;

import com.shabeebsara.plinth.edit.Cleanup;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Vertex;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/** COLLADA (.dae) reader. Handles SketchUp exports: components, groups, materials, edges. */
public final class DaeImporter {
    private final Scene scene;
    private final Map<String, Element> ids = new HashMap<>();
    private final Map<String, Material> effectMat = new HashMap<>();
    private final Map<String, Material> materialById = new HashMap<>();
    private final Map<String, ComponentDef> libDefs = new HashMap<>();
    private final Set<String> building = new HashSet<>();
    private final List<ComponentDef> created = new ArrayList<>();
    private int faceBudget = 400000;

    private DaeImporter(Scene scene) { this.scene = scene; }

    /** Imports into a new group placed in {@code target}. Returns the new instance or null. */
    public static Instance importInto(Scene scene, ComponentDef target, InputStream is, String name) throws IOException {
        DaeImporter d = new DaeImporter(scene);
        return d.run(target, is, name);
    }

    private Instance run(ComponentDef target, InputStream is, String name) throws IOException {
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(false);
            f.setExpandEntityReferences(false);
            try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignored) {}
            DocumentBuilder b = f.newDocumentBuilder();
            doc = b.parse(is);
        } catch (Exception e) {
            throw new IOException("Not a valid COLLADA file: " + e.getMessage());
        }
        Element root = doc.getDocumentElement();
        indexIds(root);

        double meter = 1;
        boolean yUp = false;
        Element asset = child(root, "asset");
        if (asset != null) {
            Element unit = child(asset, "unit");
            if (unit != null && unit.hasAttribute("meter")) {
                try { meter = Double.parseDouble(unit.getAttribute("meter")); } catch (NumberFormatException ignored) {}
            }
            Element up = child(asset, "up_axis");
            if (up != null) {
                String ua = up.getTextContent().trim();
                yUp = ua.equals("Y_UP");
            }
        }
        readMaterials(root);

        Element vsLib = child(root, "library_visual_scenes");
        Element vscene = null;
        Element sceneEl = child(root, "scene");
        if (sceneEl != null) {
            Element ivs = child(sceneEl, "instance_visual_scene");
            if (ivs != null) vscene = ids.get(ivs.getAttribute("url").replace("#", ""));
        }
        if (vscene == null && vsLib != null) vscene = child(vsLib, "visual_scene");
        if (vscene == null) throw new IOException("COLLADA file has no scene");

        ComponentDef imp = new ComponentDef(scene.uniqueDefName(name != null ? name : "Imported"), true);
        scene.defs.add(imp);
        created.add(imp);
        for (Element n : children(vscene, "node")) addNodeTo(imp, n);

        Mat4 fix = Mat4.scale(meter, meter, meter);
        if (yUp) fix = Mat4.rotation(Vec3.X, Math.PI / 2).mul(fix);
        if (!fix.isIdentity()) bake(imp, fix, new HashSet<ComponentDef>());
        for (ComponentDef d : created) Cleanup.tidyImported(d.mesh, 20000);
        if (imp.isEmpty()) {
            scene.defs.remove(imp);
            throw new IOException("No geometry found in file");
        }
        Instance inst = new Instance(imp, Mat4.IDENTITY);
        inst.tag = scene.defaultTag();
        inst.name = imp.name;
        target.children.add(inst);
        scene.touch();
        return inst;
    }

    private void bake(ComponentDef d, Mat4 m, Set<ComponentDef> done) {
        if (!done.add(d)) return;
        d.mesh.transformAll(m);
        Mat4 inv = m.inverse();
        for (Instance i : d.children) {
            i.transform = m.mul(i.transform).mul(inv);
            bake(i.def, m, done);
        }
    }

    private void indexIds(Element e) {
        if (e.hasAttribute("id")) ids.put(e.getAttribute("id"), e);
        NodeList nl = e.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element) indexIds((Element) n);
        }
    }

    private static Element child(Element e, String tag) {
        NodeList nl = e.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element && ((Element) n).getTagName().equals(tag)) return (Element) n;
        }
        return null;
    }

    private static List<Element> children(Element e, String tag) {
        List<Element> l = new ArrayList<>();
        NodeList nl = e.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element && (tag == null || ((Element) n).getTagName().equals(tag))) l.add((Element) n);
        }
        return l;
    }

    private static Element find(Element e, String tag) {
        NodeList nl = e.getElementsByTagName(tag);
        return nl.getLength() > 0 ? (Element) nl.item(0) : null;
    }

    private static double[] floats(String s) {
        String[] parts = s.trim().split("\\s+");
        if (parts.length == 1 && parts[0].isEmpty()) return new double[0];
        double[] r = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { r[i] = Double.parseDouble(parts[i]); } catch (NumberFormatException e) { r[i] = 0; }
        }
        return r;
    }

    private static int[] ints(String s) {
        String[] parts = s.trim().split("\\s+");
        if (parts.length == 1 && parts[0].isEmpty()) return new int[0];
        int[] r = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { r[i] = Integer.parseInt(parts[i]); } catch (NumberFormatException e) { r[i] = 0; }
        }
        return r;
    }

    private void readMaterials(Element root) {
        Element le = child(root, "library_effects");
        if (le != null) for (Element eff : children(le, "effect")) {
            double[] col = {0.8, 0.8, 0.8};
            double alpha = 1;
            String texName = null;
            Element diffuse = find(eff, "diffuse");
            if (diffuse != null) {
                Element c = child(diffuse, "color");
                if (c != null) {
                    double[] v = floats(c.getTextContent());
                    if (v.length >= 3) col = new double[]{v[0], v[1], v[2]};
                } else if (child(diffuse, "texture") != null) {
                    col = new double[]{0.72, 0.68, 0.62};
                    texName = child(diffuse, "texture").getAttribute("texture");
                }
            }
            Element tr = find(eff, "transparency");
            Element trc = find(eff, "transparent");
            if (tr != null && trc != null) {
                Element fl = child(tr, "float");
                Element tc = child(trc, "color");
                if (fl != null && tc != null) {
                    double[] tv = floats(tc.getTextContent());
                    double t = Double.parseDouble(fl.getTextContent().trim());
                    String opaque = trc.getAttribute("opaque");
                    if (tv.length >= 4) {
                        alpha = "RGB_ZERO".equals(opaque) ? 1 - t * (tv[0] + tv[1] + tv[2]) / 3 : tv[3] * t;
                    }
                }
            }
            String nm = eff.getAttribute("name");
            if (nm == null || nm.isEmpty()) nm = eff.getAttribute("id");
            Material m = new Material(nm, Material.rgb(col[0], col[1], col[2]));
            m.opacity = (float) Math.max(0.05, Math.min(1, alpha));
            effectMat.put(eff.getAttribute("id"), m);
        }
        Element lm = child(root, "library_materials");
        if (lm != null) for (Element mat : children(lm, "material")) {
            Element ie = child(mat, "instance_effect");
            if (ie == null) continue;
            Material base = effectMat.get(ie.getAttribute("url").replace("#", ""));
            if (base == null) continue;
            String nm = mat.hasAttribute("name") ? mat.getAttribute("name") : mat.getAttribute("id");
            Material existing = null;
            for (Material x : scene.materials) if (x.name.equals(nm)) existing = x;
            if (existing == null) {
                existing = new Material(nm, base.color);
                existing.opacity = base.opacity;
                scene.materials.add(existing);
            }
            materialById.put(mat.getAttribute("id"), existing);
        }
    }

    private Mat4 nodeTransform(Element node) {
        Mat4 m = Mat4.IDENTITY;
        for (Element c : children(node, null)) {
            String t = c.getTagName();
            if (t.equals("matrix")) {
                double[] v = floats(c.getTextContent());
                if (v.length == 16) {
                    double[] cm = new double[16];
                    for (int r = 0; r < 4; r++) for (int col = 0; col < 4; col++) cm[col * 4 + r] = v[r * 4 + col];
                    m = m.mul(new Mat4(cm));
                }
            } else if (t.equals("translate")) {
                double[] v = floats(c.getTextContent());
                if (v.length >= 3) m = m.mul(Mat4.translation(new Vec3(v[0], v[1], v[2])));
            } else if (t.equals("rotate")) {
                double[] v = floats(c.getTextContent());
                if (v.length >= 4) m = m.mul(Mat4.rotation(new Vec3(v[0], v[1], v[2]), Math.toRadians(v[3])));
            } else if (t.equals("scale")) {
                double[] v = floats(c.getTextContent());
                if (v.length >= 3) m = m.mul(Mat4.scale(v[0], v[1], v[2]));
            }
        }
        return m;
    }

    /** Adds the content of a node as a child of parent (possibly collapsing trivial wrappers). */
    private void addNodeTo(ComponentDef parent, Element node) {
        Mat4 t = nodeTransform(node);
        List<Element> geos = children(node, "instance_geometry");
        List<Element> inodes = children(node, "instance_node");
        List<Element> kids = children(node, "node");
        String name = node.hasAttribute("name") ? node.getAttribute("name") : "";
        if (geos.isEmpty() && kids.isEmpty() && inodes.size() == 1) {
            ComponentDef d = libraryDef(inodes.get(0).getAttribute("url").replace("#", ""));
            if (d != null) {
                Instance i = new Instance(d, t);
                i.tag = scene.defaultTag();
                i.name = name;
                parent.children.add(i);
            }
            return;
        }
        if (geos.isEmpty() && inodes.isEmpty() && kids.isEmpty()) return;
        ComponentDef d = new ComponentDef(scene.uniqueDefName(name.isEmpty() ? "Group" : name), true);
        scene.defs.add(d);
        created.add(d);
        fillDef(d, node);
        if (d.isEmpty()) {
            scene.defs.remove(d);
            return;
        }
        Instance i = new Instance(d, t);
        i.tag = scene.defaultTag();
        i.name = name;
        parent.children.add(i);
    }

    private void fillDef(ComponentDef d, Element node) {
        for (Element ig : children(node, "instance_geometry")) {
            Map<String, Material> bind = new HashMap<>();
            for (Element im : listAll(ig, "instance_material")) {
                Material m = materialById.get(im.getAttribute("target").replace("#", ""));
                if (m != null) bind.put(im.getAttribute("symbol"), m);
            }
            Element geo = ids.get(ig.getAttribute("url").replace("#", ""));
            if (geo != null) addGeometry(d.mesh, geo, bind);
        }
        for (Element in : children(node, "instance_node")) {
            ComponentDef cd = libraryDef(in.getAttribute("url").replace("#", ""));
            if (cd != null) {
                Instance i = new Instance(cd, Mat4.IDENTITY);
                i.tag = scene.defaultTag();
                d.children.add(i);
            }
        }
        for (Element k : children(node, "node")) addNodeTo(d, k);
    }

    private static List<Element> listAll(Element e, String tag) {
        List<Element> l = new ArrayList<>();
        NodeList nl = e.getElementsByTagName(tag);
        for (int i = 0; i < nl.getLength(); i++) l.add((Element) nl.item(i));
        return l;
    }

    private ComponentDef libraryDef(String id) {
        ComponentDef d = libDefs.get(id);
        if (d != null) return d;
        Element n = ids.get(id);
        if (n == null || building.contains(id)) return null;
        building.add(id);
        String name = n.hasAttribute("name") ? n.getAttribute("name") : id;
        d = new ComponentDef(scene.uniqueDefName(name), false);
        scene.defs.add(d);
        created.add(d);
        libDefs.put(id, d);
        // a library node may carry its own transform: bake it into the definition
        fillDef(d, n);
        Mat4 t = nodeTransform(n);
        if (!t.isIdentity()) {
            d.mesh.transformAll(t);
            for (Instance i : d.children) i.transform = t.mul(i.transform);
        }
        building.remove(id);
        return d;
    }

    private static final class Source {
        double[] data;
        int stride = 3;
    }

    private Source source(String id) {
        Element s = ids.get(id);
        if (s == null) return null;
        Source src = new Source();
        Element fa = child(s, "float_array");
        if (fa == null) return null;
        src.data = floats(fa.getTextContent());
        Element acc = find(s, "accessor");
        if (acc != null && acc.hasAttribute("stride")) {
            try { src.stride = Integer.parseInt(acc.getAttribute("stride")); } catch (NumberFormatException ignored) {}
        }
        return src;
    }

    private void addGeometry(Mesh mesh, Element geo, Map<String, Material> bind) {
        Element meshEl = child(geo, "mesh");
        if (meshEl == null) return;
        Element verts = child(meshEl, "vertices");
        Source pos = null;
        String vertsId = null;
        if (verts != null) {
            vertsId = verts.getAttribute("id");
            for (Element in : children(verts, "input"))
                if (in.getAttribute("semantic").equals("POSITION")) pos = source(in.getAttribute("source").replace("#", ""));
        }
        if (pos == null) return;
        Vertex[] vcache = new Vertex[pos.data.length / Math.max(1, pos.stride)];

        for (Element prim : children(meshEl, null)) {
            String tag = prim.getTagName();
            boolean isTri = tag.equals("triangles"), isPoly = tag.equals("polylist"), isPolys = tag.equals("polygons");
            boolean isLines = tag.equals("lines"), isStrip = tag.equals("linestrips");
            if (!(isTri || isPoly || isPolys || isLines || isStrip)) continue;
            int stride = 0, voff = 0;
            for (Element in : children(prim, "input")) {
                int off = 0;
                try { off = Integer.parseInt(in.getAttribute("offset")); } catch (NumberFormatException ignored) {}
                stride = Math.max(stride, off + 1);
                if (in.getAttribute("semantic").equals("VERTEX")) voff = off;
            }
            if (stride == 0) stride = 1;
            Material mat = bind.get(prim.getAttribute("material"));
            if (mat == null && prim.hasAttribute("material")) mat = materialById.get(prim.getAttribute("material"));
            if (isTri) {
                Element p = child(prim, "p");
                if (p == null) continue;
                int[] idx = ints(p.getTextContent());
                int n = idx.length / stride;
                for (int i = 0; i + 2 < n; i += 3) {
                    addPoly(mesh, pos, vcache, mat, new int[]{idx[i * stride + voff], idx[(i + 1) * stride + voff], idx[(i + 2) * stride + voff]});
                }
            } else if (isPoly) {
                Element vc = child(prim, "vcount"), p = child(prim, "p");
                if (vc == null || p == null) continue;
                int[] counts = ints(vc.getTextContent());
                int[] idx = ints(p.getTextContent());
                int c = 0;
                for (int k : counts) {
                    int[] poly = new int[k];
                    for (int j = 0; j < k && (c + j) * stride + voff < idx.length; j++) poly[j] = idx[(c + j) * stride + voff];
                    c += k;
                    addPoly(mesh, pos, vcache, mat, poly);
                }
            } else if (isPolys) {
                for (Element p : children(prim, "p")) {
                    int[] idx = ints(p.getTextContent());
                    int k = idx.length / stride;
                    int[] poly = new int[k];
                    for (int j = 0; j < k; j++) poly[j] = idx[j * stride + voff];
                    addPoly(mesh, pos, vcache, mat, poly);
                }
            } else {
                for (Element p : children(prim, "p")) {
                    int[] idx = ints(p.getTextContent());
                    int k = idx.length / stride;
                    if (isLines) {
                        for (int j = 0; j + 1 < k; j += 2)
                            mesh.edge(v(mesh, pos, vcache, idx[j * stride + voff]), v(mesh, pos, vcache, idx[(j + 1) * stride + voff]));
                    } else {
                        for (int j = 0; j + 1 < k; j++)
                            mesh.edge(v(mesh, pos, vcache, idx[j * stride + voff]), v(mesh, pos, vcache, idx[(j + 1) * stride + voff]));
                    }
                }
            }
        }
    }

    private Vertex v(Mesh mesh, Source pos, Vertex[] cache, int i) {
        if (i < 0 || i >= cache.length) i = 0;
        if (cache[i] == null) {
            int b = i * pos.stride;
            cache[i] = mesh.vertex(new Vec3(pos.data[b], pos.data[b + 1], pos.data[b + 2]));
        }
        return cache[i];
    }

    private void addPoly(Mesh mesh, Source pos, Vertex[] cache, Material mat, int[] poly) {
        if (faceBudget-- <= 0) return;
        List<Vertex> l = new ArrayList<>(poly.length);
        for (int i : poly) l.add(v(mesh, pos, cache, i));
        Face existing = mesh.findFace(l);
        if (existing != null) {
            // same polygon twice = front and back; keep the first, take its back material
            if (mat != null && existing.backMaterial == null && existing.normal().dot(normalOf(l)) < 0) existing.backMaterial = mat;
            return;
        }
        Face f = mesh.addFace(l, null);
        if (f != null) f.material = mat;
        // faces created without explicit edges in COLLADA: their edges become soft later if coplanar
    }

    private static Vec3 normalOf(List<Vertex> l) {
        double nx = 0, ny = 0, nz = 0;
        int n = l.size();
        for (int i = 0; i < n; i++) {
            Vec3 a = l.get(i).p, b = l.get((i + 1) % n).p;
            nx += (a.y - b.y) * (a.z + b.z);
            ny += (a.z - b.z) * (a.x + b.x);
            nz += (a.x - b.x) * (a.y + b.y);
        }
        return new Vec3(nx, ny, nz);
    }

    @SuppressWarnings("unused")
    private static boolean unusedEdge(Edge e) { return e.faces.isEmpty(); }
}
