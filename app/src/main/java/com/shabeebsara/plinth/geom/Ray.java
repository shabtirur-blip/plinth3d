package com.shabeebsara.plinth.geom;

public final class Ray {
    public final Vec3 origin;
    public final Vec3 dir;

    public Ray(Vec3 origin, Vec3 dir) {
        this.origin = origin;
        this.dir = dir.normalize();
    }

    public Vec3 at(double t) { return origin.add(dir.mul(t)); }

    public Ray transform(Mat4 m) {
        Vec3 o = m.transformPoint(origin);
        Vec3 p = m.transformPoint(origin.add(dir));
        return new Ray(o, p.sub(o));
    }

    /** Möller–Trumbore; returns t or NaN. Two-sided. */
    public double intersectTriangle(Vec3 a, Vec3 b, Vec3 c) {
        Vec3 e1 = b.sub(a), e2 = c.sub(a);
        Vec3 p = dir.cross(e2);
        double det = e1.dot(p);
        if (Math.abs(det) < 1e-14) return Double.NaN;
        double inv = 1.0 / det;
        Vec3 s = origin.sub(a);
        double u = s.dot(p) * inv;
        if (u < -1e-9 || u > 1 + 1e-9) return Double.NaN;
        Vec3 q = s.cross(e1);
        double v = dir.dot(q) * inv;
        if (v < -1e-9 || u + v > 1 + 1e-9) return Double.NaN;
        double t = e2.dot(q) * inv;
        return t > 1e-9 ? t : Double.NaN;
    }

    /**
     * Closest points between this ray (infinite line) and line through p with direction d.
     * Returns parameter s on the other line (point = p + d*s), or NaN if parallel.
     */
    public double closestOnLine(Vec3 p, Vec3 d) {
        Vec3 dd = d;
        Vec3 w0 = origin.sub(p);
        double a = dir.dot(dir), b = dir.dot(dd), c = dd.dot(dd);
        double dot1 = dir.dot(w0), e = dd.dot(w0);
        double den = a * c - b * b;
        if (Math.abs(den) < 1e-14) return Double.NaN;
        return (a * e - b * dot1) / den;
    }
}
