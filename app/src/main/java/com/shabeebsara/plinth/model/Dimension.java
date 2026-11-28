package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Vec3;

/** Linear dimension annotation between two world points, drawn offset from the measured line. */
public final class Dimension {
    public Vec3 a, b, offset;

    public Dimension(Vec3 a, Vec3 b, Vec3 offset) {
        this.a = a;
        this.b = b;
        this.offset = offset;
    }

    public double length() { return a.dist(b); }
}
