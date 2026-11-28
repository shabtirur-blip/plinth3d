package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class Edge {
    public Vertex a, b;
    /** Soft/smooth edges are hidden in the viewport (used for curved surfaces from imports). */
    public boolean soft;
    public final List<Face> faces = new ArrayList<>(2);

    Edge(Vertex a, Vertex b) {
        this.a = a;
        this.b = b;
    }

    public Vertex other(Vertex v) { return v == a ? b : (v == b ? a : null); }

    public Vec3 mid() { return a.p.lerp(b.p, 0.5); }

    public double length() { return a.p.dist(b.p); }

    public boolean has(Vertex v) { return v == a || v == b; }
}
