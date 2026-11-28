package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Vertex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Modeling operations on meshes and definitions. */
public final class Ops {
    private Ops() {}

    // ---------------- push / pull ----------------

    /** True if pulling this face would simply stretch the solid around it. */
    public static boolean canStretch(Mesh mesh, Face face) {
        Vec3 n = face.normal();
        for (List<Vertex> loop : face.loops()) {
            for (Vertex v : loop) {
                List<Face> fs = mesh.facesOfVertex(v);
                fs.remove(face);
                if (fs.isEmpty()) return false;
                for (Face o : fs) if (Math.abs(o.normal().dot(n)) > 1e-6) return false;
            }
        }
        return true;
    }

    /**
     * Push/pull a face by distance along its normal.
     * Returns the face at the new position.
     */
    public static Face pushPull(Mesh mesh, Face face, double d) {
        if (Math.abs(d) < 1e-9 || !mesh.faces.contains(face)) return face;
        Vec3 n = face.normal();
        Vec3 off = n.mul(d);
        if (canStretch(mesh, face)) {
            Set<Vertex> vs = new HashSet<>();
            for (List<Vertex> l : face.loops()) vs.addAll(l);
            mesh.transformVertices(vs, Mat4.translation(off));
            return face;
        }
        boolean solidNeighbor = false, flatNeighbor = false;
        for (List<Vertex> loop : face.loops()) {
            int k = loop.size();
            for (int i = 0; i < k; i++) {
                Edge e = loop.get(i).edgeTo(loop.get((i + 1) % k));
                if (e == null) continue;
                for (Face o : e.faces) {
                    // faces lying in the same plane (e.g. a floor around a wall footprint) don't make it a solid
                    if (o == face) continue;
                    if (Math.abs(o.normal().dot(n)) < 0.9999) solidNeighbor = true;
                    else flatNeighbor = true;
                }
            }
        }
        // a face inside a flat surface keeps its base when pulled out (floor stays filled),
        // but pushing it into the surface makes a pocket/opening
        boolean standalone = !solidNeighbor && (!flatNeighbor || d > 0);
        List<List<Vertex>> loops = face.loops();
        Map<Vertex, Vertex> moved = new HashMap<>();
        for (List<Vertex> l : loops) for (Vertex v : l) moved.put(v, mesh.vertex(v.p.add(off)));

        boolean reverseSides = standalone && d < 0;
        for (List<Vertex> l : loops) {
            int k = l.size();
            for (int i = 0; i < k; i++) {
                Vertex a = l.get(i), b = l.get((i + 1) % k);
                List<Vertex> q = new ArrayList<>(4);
                if (!reverseSides) {
                    q.add(a); q.add(b); q.add(moved.get(b)); q.add(moved.get(a));
                } else {
                    q.add(a); q.add(moved.get(a)); q.add(moved.get(b)); q.add(b);
                }
                Face s = mesh.addFace(q, null);
                if (s != null) s.material = face.material;
            }
        }
        List<Vertex> outer = new ArrayList<>();
        for (Vertex v : face.outer) outer.add(moved.get(v));
        List<List<Vertex>> holes = new ArrayList<>();
        for (List<Vertex> h : face.holes) {
            List<Vertex> nh = new ArrayList<>();
            for (Vertex v : h) nh.add(moved.get(v));
            holes.add(nh);
        }
        Face top = mesh.addFace(outer, holes);
        if (top != null) {
            top.material = face.material;
            top.backMaterial = face.backMaterial;
            if (standalone && d < 0) mesh.reverseFace(top);
        }
        if (standalone) {
            if (d > 0) mesh.reverseFace(face);
        } else {
            mesh.removeFace(face);
            // cut-through: new face lands on an opposite face of the solid -> make an opening
            if (top != null && d < 0) {
                Plane pl = top.plane();
                Face opposite = null;
                for (Face o : mesh.faces) {
                    if (o == top) continue;
                    if (o.normal().dot(top.normal()) < -0.999 && FaceBuilder.faceInPlane(o, pl) && o.containsPoint(top.centroid())) {
                        opposite = o;
                        break;
                    }
                }
                if (opposite != null) {
                    List<Edge> loopEdges = new ArrayList<>();
                    for (List<Vertex> l : top.loops()) {
                        int k = l.size();
                        for (int i = 0; i < k; i++) loopEdges.add(l.get(i).edgeTo(l.get((i + 1) % k)));
                    }
                    List<double[]> inside = new ArrayList<>();
                    Vec3 c = top.centroid();
                    mesh.removeFace(top);
                    FaceBuilder.imprint(mesh, pl, loopEdges, opposite.normal());
                    // remove the piece inside the opening
                    for (Face o : new ArrayList<>(mesh.faces)) {
                        if (FaceBuilder.faceInPlane(o, pl) && o.containsPoint(c)) {
                            boolean usesLoop = false;
                            for (Edge le : loopEdges) if (le != null && le.faces.contains(o)) usesLoop = true;
                            if (usesLoop) mesh.removeFace(o);
                        }
                    }
                    return null;
                }
            }
        }
        return top;
    }

    // ---------------- erase ----------------

    public static void eraseEdges(Mesh mesh, Collection<Edge> edges) {
        for (Edge e : new ArrayList<>(edges)) {
            if (!mesh.edges.contains(e)) continue;
            List<Face> fs = new ArrayList<>(e.faces);
            Plane healPlane = null;
            List<FaceBuilder.Region> regions = new ArrayList<>();
            if (fs.size() == 2) {
                Plane p0 = fs.get(0).plane();
                if (FaceBuilder.faceInPlane(fs.get(1), p0)) {
                    healPlane = p0;
                    for (Face f : fs) regions.add(new FaceBuilder.Region(f, p0));
                }
            }
            mesh.removeEdge(e);
            if (healPlane != null) FaceBuilder.heal(mesh, healPlane, regions);
        }
        // drop stray vertices
        for (Vertex v : new ArrayList<>(mesh.vertices)) mesh.removeIfOrphan(v);
    }

    public static void eraseFaces(Mesh mesh, Collection<Face> faces) {
        for (Face f : faces) mesh.removeFace(f);
    }

    /** Delete a selection: faces only remove the face; edges remove bounded faces too. */
    public static void deleteSelection(Scene scene, ComponentDef ctx, Collection<Object> sel) {
        List<Edge> es = new ArrayList<>();
        List<Face> fs = new ArrayList<>();
        for (Object o : sel) {
            if (o instanceof Instance) ctx.children.remove(o);
            else if (o instanceof Face) fs.add((Face) o);
            else if (o instanceof Edge) es.add((Edge) o);
        }
        eraseFaces(ctx.mesh, fs);
        // only erase edges that are explicitly selected; with faces selected too, remove their free edges
        for (Edge e : es) if (ctx.mesh.edges.contains(e)) ctx.mesh.removeEdge(e);
        for (Face f : fs) for (List<Vertex> l : f.loops()) {
            int k = l.size();
            for (int i = 0; i < k; i++) {
                Edge e = l.get(i).edgeTo(l.get((i + 1) % k));
                if (e != null && e.faces.isEmpty() && es.contains(e)) ctx.mesh.removeEdge(e);
            }
        }
        ctx.mesh.touch();
        scene.purgeUnusedDefs();
        scene.touch();
    }

    // ---------------- groups & components ----------------

    /** Vertices referenced by a selection of faces and edges. */
    public static Set<Vertex> verticesOf(Collection<Object> sel) {
        Set<Vertex> vs = new LinkedHashSet<>();
        for (Object o : sel) {
            if (o instanceof Face) for (List<Vertex> l : ((Face) o).loops()) vs.addAll(l);
            else if (o instanceof Edge) { vs.add(((Edge) o).a); vs.add(((Edge) o).b); }
        }
        return vs;
    }

    /** Moves selected loose geometry and instances into a new group/component. */
    public static Instance makeGroup(Scene scene, ComponentDef ctx, Collection<Object> sel, boolean component, String name) {
        Set<Face> faces = new LinkedHashSet<>();
        Set<Edge> edges = new LinkedHashSet<>();
        List<Instance> insts = new ArrayList<>();
        for (Object o : sel) {
            if (o instanceof Face) faces.add((Face) o);
            else if (o instanceof Edge) edges.add((Edge) o);
            else if (o instanceof Instance) insts.add((Instance) o);
        }
        for (Face f : faces) for (List<Vertex> l : f.loops()) {
            int k = l.size();
            for (int i = 0; i < k; i++) edges.add(l.get(i).edgeTo(l.get((i + 1) % k)));
        }
        edges.remove(null);
        // origin = min corner of the selection
        double[] b = boundsOf(ctx, sel);
        Vec3 origin = b == null ? Vec3.ZERO : new Vec3(b[0], b[1], b[2]);
        Mat4 toLocal = Mat4.translation(origin.neg());

        ComponentDef def = scene.newDef(name != null ? name : (component ? "Component" : "Group"), !component);
        Map<Vertex, Vertex> map = new HashMap<>();
        for (Edge e : edges) {
            Vertex a = mapV(def.mesh, map, e.a, toLocal), bb = mapV(def.mesh, map, e.b, toLocal);
            Edge ne = def.mesh.edge(a, bb);
            if (ne != null) ne.soft = e.soft;
        }
        for (Face f : faces) {
            List<Vertex> outer = new ArrayList<>();
            for (Vertex v : f.outer) outer.add(mapV(def.mesh, map, v, toLocal));
            List<List<Vertex>> holes = new ArrayList<>();
            for (List<Vertex> h : f.holes) {
                List<Vertex> nh = new ArrayList<>();
                for (Vertex v : h) nh.add(mapV(def.mesh, map, v, toLocal));
                holes.add(nh);
            }
            Face nf = def.mesh.addFace(outer, holes);
            if (nf != null) {
                nf.material = f.material;
                nf.backMaterial = f.backMaterial;
            }
        }
        for (Instance i : insts) {
            ctx.children.remove(i);
            i.transform = toLocal.mul(i.transform);
            def.children.add(i);
        }
        // remove from parent
        for (Face f : faces) ctx.mesh.removeFace(f);
        for (Edge e : edges) if (e.faces.isEmpty()) ctx.mesh.removeEdge(e);
        Instance inst = new Instance(def, Mat4.translation(origin));
        inst.tag = scene.defaultTag();
        ctx.children.add(inst);
        scene.touch();
        return inst;
    }

    private static Vertex mapV(Mesh m, Map<Vertex, Vertex> map, Vertex v, Mat4 t) {
        Vertex r = map.get(v);
        if (r == null) {
            r = m.vertex(t.transformPoint(v.p));
            map.put(v, r);
        }
        return r;
    }

    /** Explode an instance into its parent context. */
    public static void explode(Scene scene, ComponentDef ctx, Instance inst) {
        if (!ctx.children.remove(inst)) return;
        copyGeometryInto(inst.def, ctx.mesh, inst.transform);
        for (Instance c : inst.def.children) {
            Instance ci = new Instance(c.def, inst.transform.mul(c.transform));
            ci.tag = c.tag;
            ci.name = c.name;
            ci.material = c.material;
            ctx.children.add(ci);
        }
        scene.purgeUnusedDefs();
        scene.touch();
    }

    public static void copyGeometryInto(ComponentDef src, Mesh dst, Mat4 t) {
        Map<Vertex, Vertex> map = new HashMap<>();
        for (Edge e : src.mesh.edges) {
            Edge ne = dst.edge(mapV(dst, map, e.a, t), mapV(dst, map, e.b, t));
            if (ne != null) ne.soft = e.soft;
        }
        boolean mirror = t.determinant3() < 0;
        for (Face f : src.mesh.faces) {
            List<Vertex> outer = new ArrayList<>();
            for (Vertex v : f.outer) outer.add(mapV(dst, map, v, t));
            List<List<Vertex>> holes = new ArrayList<>();
            for (List<Vertex> h : f.holes) {
                List<Vertex> nh = new ArrayList<>();
                for (Vertex v : h) nh.add(mapV(dst, map, v, t));
                holes.add(nh);
            }
            if (mirror) {
                java.util.Collections.reverse(outer);
                for (List<Vertex> h : holes) java.util.Collections.reverse(h);
            }
            Face nf = dst.addFace(outer, holes);
            if (nf != null) {
                nf.material = f.material;
                nf.backMaterial = f.backMaterial;
            }
        }
    }

    /** Deep copy of a definition (used when copying groups, which must stay unique). */
    public static ComponentDef copyDef(Scene scene, ComponentDef src) {
        ComponentDef d = scene.newDef(src.name, src.isGroup);
        copyGeometryInto(src, d.mesh, Mat4.IDENTITY);
        for (Instance c : src.children) {
            ComponentDef cd = c.def.isGroup ? copyDef(scene, c.def) : c.def;
            Instance ci = new Instance(cd, c.transform);
            ci.tag = c.tag;
            ci.name = c.name;
            ci.material = c.material;
            d.children.add(ci);
        }
        return d;
    }

    /** Duplicate a selection, applying transform t to the copy. Returns the new selection. */
    public static List<Object> duplicate(Scene scene, ComponentDef ctx, Collection<Object> sel, Mat4 t) {
        List<Object> out = new ArrayList<>();
        Set<Face> faces = new LinkedHashSet<>();
        Set<Edge> edges = new LinkedHashSet<>();
        for (Object o : sel) {
            if (o instanceof Instance) {
                Instance i = (Instance) o;
                ComponentDef d = i.def.isGroup ? copyDef(scene, i.def) : i.def;
                Instance ni = new Instance(d, t.mul(i.transform));
                ni.tag = i.tag;
                ni.name = i.name;
                ni.material = i.material;
                ctx.children.add(ni);
                out.add(ni);
            } else if (o instanceof Face) faces.add((Face) o);
            else if (o instanceof Edge) edges.add((Edge) o);
        }
        Mesh m = ctx.mesh;
        Map<Vertex, Vertex> map = new HashMap<>();
        for (Face f : faces) {
            List<Vertex> outer = new ArrayList<>();
            for (Vertex v : f.outer) outer.add(mapV(m, map, v, t));
            List<List<Vertex>> holes = new ArrayList<>();
            for (List<Vertex> h : f.holes) {
                List<Vertex> nh = new ArrayList<>();
                for (Vertex v : h) nh.add(mapV(m, map, v, t));
                holes.add(nh);
            }
            Face nf = m.addFace(outer, holes);
            if (nf != null) {
                nf.material = f.material;
                nf.backMaterial = f.backMaterial;
                out.add(nf);
            }
        }
        for (Edge e : edges) {
            Edge ne = m.edge(mapV(m, map, e.a, t), mapV(m, map, e.b, t));
            if (ne != null) out.add(ne);
        }
        scene.touch();
        return out;
    }

    /** Bounding box in ctx coordinates of a selection. */
    public static double[] boundsOf(ComponentDef ctx, Collection<Object> sel) {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        boolean any = false;
        for (Vertex v : verticesOf(sel)) {
            grow(b, v.p);
            any = true;
        }
        for (Object o : sel) {
            if (o instanceof Instance) {
                Instance i = (Instance) o;
                double[] ib = defBounds(i.def, 0);
                if (ib == null) continue;
                for (int c = 0; c < 8; c++) {
                    Vec3 p = new Vec3((c & 1) == 0 ? ib[0] : ib[3], (c & 2) == 0 ? ib[1] : ib[4], (c & 4) == 0 ? ib[2] : ib[5]);
                    grow(b, i.transform.transformPoint(p));
                    any = true;
                }
            }
        }
        return any ? b : null;
    }

    public static double[] defBounds(ComponentDef d, int depth) {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        boolean any = false;
        for (Vertex v : d.mesh.vertices) {
            grow(b, v.p);
            any = true;
        }
        if (depth < 16) for (Instance i : d.children) {
            double[] ib = defBounds(i.def, depth + 1);
            if (ib == null) continue;
            for (int c = 0; c < 8; c++) {
                Vec3 p = new Vec3((c & 1) == 0 ? ib[0] : ib[3], (c & 2) == 0 ? ib[1] : ib[4], (c & 4) == 0 ? ib[2] : ib[5]);
                grow(b, i.transform.transformPoint(p));
                any = true;
            }
        }
        return any ? b : null;
    }

    private static void grow(double[] b, Vec3 p) {
        b[0] = Math.min(b[0], p.x);
        b[1] = Math.min(b[1], p.y);
        b[2] = Math.min(b[2], p.z);
        b[3] = Math.max(b[3], p.x);
        b[4] = Math.max(b[4], p.y);
        b[5] = Math.max(b[5], p.z);
    }

    /** Apply a transform to a selection (loose geometry moves vertices, instances change transform). */
    public static void transformSelection(ComponentDef ctx, Collection<Object> sel, Mat4 t) {
        Set<Vertex> vs = verticesOf(sel);
        if (!vs.isEmpty()) ctx.mesh.transformVertices(vs, t);
        for (Object o : sel) if (o instanceof Instance) {
            Instance i = (Instance) o;
            i.transform = t.mul(i.transform);
        }
    }

    /** Offset a face's outer loop inward (positive) or outward (negative), adding the new loop. */
    public static List<Face> offsetFace(Mesh mesh, Face face, double dist) {
        Plane pl = face.plane();
        List<Vertex> loop = face.outer;
        int n = loop.size();
        List<Vec3> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Vec3 prev = loop.get((i - 1 + n) % n).p, cur = loop.get(i).p, next = loop.get((i + 1) % n).p;
            Vec3 d0 = cur.sub(prev).normalize(), d1 = next.sub(cur).normalize();
            Vec3 in0 = pl.normal.cross(d0), in1 = pl.normal.cross(d1); // left normals = inward for CCW
            Vec3 bis = in0.add(in1).normalize();
            double cosHalf = bis.dot(in0);
            if (Math.abs(cosHalf) < 1e-3) cosHalf = 1e-3;
            pts.add(cur.add(bis.mul(dist / cosHalf)));
        }
        List<Edge> es = new ArrayList<>();
        for (int i = 0; i < n; i++) es.add(mesh.edge(pts.get(i), pts.get((i + 1) % n)));
        return FaceBuilder.imprint(mesh, pl, es, face.normal());
    }
}
