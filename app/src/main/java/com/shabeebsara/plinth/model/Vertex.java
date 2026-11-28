package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class Vertex {
    public final int id;
    public Vec3 p;
    public final List<Edge> edges = new ArrayList<>(4);

    Vertex(int id, Vec3 p) {
        this.id = id;
        this.p = p;
    }

    public Edge edgeTo(Vertex o) {
        for (Edge e : edges) if (e.other(this) == o) return e;
        return null;
    }
}
