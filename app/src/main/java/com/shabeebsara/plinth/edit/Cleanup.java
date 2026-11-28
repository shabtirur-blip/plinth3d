package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Mesh;
import com.shabeebsara.plinth.model.Vertex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Post-import cleanup: merges coplanar triangles back into polygons and softens curved surfaces. */
public final class Cleanup {
    private Cleanup() {}

    public static final double SMOOTH_ANGLE_DEG = 25;

    public static void tidyImported(Mesh mesh, int mergeLimit) {
        if (mesh.faces.size() <= mergeLimit) mergeCoplanar(mesh);
        softenEdges(mesh, SMOOTH_ANGLE_DEG);
    }

    /** Edges between faces meeting at a small angle become soft (hidden), like smooth curved surfaces. */
    public static void softenEdges(Mesh mesh, double maxAngleDeg) {
        double cosLim = Math.cos(Math.toRadians(maxAngleDeg));
        for (Edge e : mesh.edges) {
            if (e.faces.size() == 2) {
                double c = e.faces.get(0).normal().dot(e.faces.get(1).normal());
                if (c > cosLim) e.soft = true;
            }
        }
        mesh.touch();
    }

    public static void mergeCoplanar(Mesh mesh) {
        // union-find over faces joined by an edge with 2 coplanar same-material faces
        List<Face> faces = new ArrayList<>(mesh.faces);
        Map<Face, Integer> idx = new HashMap<>();
        for (int i = 0; i < faces.size(); i++) idx.put(faces.get(i), i);
        int[] parent = new int[faces.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        boolean any = false;
        for (Edge e : mesh.edges) {
            if (e.faces.size() != 2) continue;
            Face a = e.faces.get(0), b = e.faces.get(1);
            if (a.material != b.material || a.backMaterial != b.backMaterial) continue;
            if (a.normal().dot(b.normal()) < 1 - 1e-7) continue;
            if (Math.abs(a.plane().distance(b.centroid())) > 1e-5) continue;
            union(parent, idx.get(a), idx.get(b));
            any = true;
        }
        if (!any) return;
        Map<Integer, List<Face>> patches = new HashMap<>();
        for (int i = 0; i < faces.size(); i++) {
            int r = find(parent, i);
            List<Face> l = patches.get(r);
            if (l == null) patches.put(r, l = new ArrayList<>());
            l.add(faces.get(i));
        }
        for (List<Face> patch : patches.values()) {
            if (patch.size() < 2) continue;
            Set<Face> ps = new HashSet<>(patch);
            Set<Edge> boundary = new HashSet<>();
            Set<Edge> interior = new HashSet<>();
            for (Face f : patch) for (List<Vertex> l : f.loops()) {
                int k = l.size();
                for (int i = 0; i < k; i++) {
                    Edge e = l.get(i).edgeTo(l.get((i + 1) % k));
                    if (e == null) continue;
                    int inPatch = 0;
                    for (Face o : e.faces) if (ps.contains(o)) inPatch++;
                    if (inPatch >= 2 && e.faces.size() == 2) interior.add(e);
                    else boundary.add(e);
                }
            }
            Face f0 = patch.get(0);
            Vec3 n = f0.normal();
            Plane pl = new Plane(f0.outer.get(0).p, n);
            List<FaceBuilder.Cycle> cycles = FaceBuilder.findCycles(pl, new ArrayList<>(boundary));
            // sanity: total area must match
            double patchArea = 0;
            for (Face f : patch) patchArea += f.area();
            double cycArea = 0;
            for (FaceBuilder.Cycle c : cycles) {
                double a = c.area;
                for (FaceBuilder.Cycle h : c.holes) a += h.area;
                cycArea += a;
            }
            if (cycles.isEmpty() || Math.abs(cycArea - patchArea) > 1e-6 * Math.max(1, patchArea)) continue;
            com.shabeebsara.plinth.model.Material m = f0.material, bm = f0.backMaterial;
            for (Face f : patch) mesh.removeFace(f);
            for (Edge e : interior) if (e.faces.isEmpty()) mesh.removeEdge(e);
            for (FaceBuilder.Cycle c : cycles) {
                List<List<Vertex>> holes = new ArrayList<>();
                for (FaceBuilder.Cycle h : c.holes) holes.add(new ArrayList<>(h.loop));
                Face nf = mesh.addFace(new ArrayList<>(c.loop), holes);
                if (nf != null) {
                    nf.material = m;
                    nf.backMaterial = bm;
                }
            }
        }
        // collinear vertices with degree 2 inside loops are fine; leave them
        mesh.touch();
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) {
            p[i] = p[p[i]];
            i = p[i];
        }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[ra] = rb;
    }
}
