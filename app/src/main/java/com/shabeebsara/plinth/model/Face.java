package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Triangulator;
import com.shabeebsara.plinth.geom.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Planar polygon face with optional holes. Front side is counter-clockwise around the normal. */
public final class Face {
    public final List<Vertex> outer;
    public final List<List<Vertex>> holes;
    public Material material;
    public Material backMaterial;

    private Vec3 cachedNormal;
    private int[] cachedTris;
    private List<Vertex> cachedTriVerts;

    Face(List<Vertex> outer, List<List<Vertex>> holes) {
        this.outer = outer;
        this.holes = holes != null ? holes : new ArrayList<List<Vertex>>();
    }

    public void invalidate() {
        cachedNormal = null;
        cachedTris = null;
        cachedTriVerts = null;
    }

    public Vec3 normal() {
        if (cachedNormal == null) {
            double nx = 0, ny = 0, nz = 0;
            int n = outer.size();
            for (int i = 0; i < n; i++) {
                Vec3 a = outer.get(i).p, b = outer.get((i + 1) % n).p;
                nx += (a.y - b.y) * (a.z + b.z);
                ny += (a.z - b.z) * (a.x + b.x);
                nz += (a.x - b.x) * (a.y + b.y);
            }
            cachedNormal = new Vec3(nx, ny, nz).normalize();
        }
        return cachedNormal;
    }

    public Plane plane() { return new Plane(outer.get(0).p, normal()); }

    public Vec3 centroid() {
        double x = 0, y = 0, z = 0;
        for (Vertex v : outer) {
            x += v.p.x;
            y += v.p.y;
            z += v.p.z;
        }
        int n = outer.size();
        return new Vec3(x / n, y / n, z / n);
    }

    public double area() {
        Plane pl = plane();
        double a = Math.abs(Triangulator.signedArea(ring2D(pl, outer)));
        for (List<Vertex> h : holes) a -= Math.abs(Triangulator.signedArea(ring2D(pl, h)));
        return a;
    }

    public static double[][] ring2D(Plane pl, List<Vertex> ring) {
        double[][] r = new double[ring.size()][];
        for (int i = 0; i < ring.size(); i++) r[i] = pl.to2D(ring.get(i).p);
        return r;
    }

    /** Vertices in triangulation order (outer then holes). */
    public List<Vertex> triVerts() {
        triangles();
        return cachedTriVerts;
    }

    /** Triangle indices into triVerts(), wound counter-clockwise around normal(). */
    public int[] triangles() {
        if (cachedTris == null) {
            Plane pl = plane();
            List<Vertex> all = new ArrayList<>(outer);
            List<double[][]> hr = new ArrayList<>();
            for (List<Vertex> h : holes) {
                hr.add(ring2D(pl, h));
                all.addAll(h);
            }
            int[] t;
            if (outer.size() == 3 && holes.isEmpty()) t = new int[]{0, 1, 2};
            else if (outer.size() == 4 && holes.isEmpty() && isConvexQuad(pl)) t = new int[]{0, 1, 2, 0, 2, 3};
            else t = Triangulator.triangulate(ring2D(pl, outer), hr);
            cachedTris = t;
            cachedTriVerts = all;
        }
        return cachedTris;
    }

    private boolean isConvexQuad(Plane pl) {
        double[][] r = ring2D(pl, outer);
        double s = 0;
        for (int i = 0; i < 4; i++) {
            double[] a = r[i], b = r[(i + 1) % 4], c = r[(i + 2) % 4];
            double cr = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
            if (cr <= 0) return false;
        }
        return true;
    }

    /** Point strictly inside face region (excluding holes), point assumed on plane. */
    public boolean containsPoint(Vec3 p) {
        Plane pl = plane();
        double[] q = pl.to2D(p);
        if (!Triangulator.pointInRing(q, ring2D(pl, outer))) return false;
        for (List<Vertex> h : holes) if (Triangulator.pointInRing(q, ring2D(pl, h))) return false;
        return true;
    }

    public List<List<Vertex>> loops() {
        List<List<Vertex>> l = new ArrayList<>();
        l.add(outer);
        l.addAll(holes);
        return l;
    }

    public boolean usesVertex(Vertex v) {
        for (List<Vertex> l : loops()) if (l.contains(v)) return true;
        return false;
    }
}
