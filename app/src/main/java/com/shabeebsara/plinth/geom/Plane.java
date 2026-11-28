package com.shabeebsara.plinth.geom;

/** Plane n·p = d with unit normal, plus a 2D basis (u, v) for projections. */
public final class Plane {
    public final Vec3 normal;
    public final double d;
    public final Vec3 origin;
    public final Vec3 u, v;

    public static final Plane GROUND = new Plane(Vec3.ZERO, Vec3.Z);

    public Plane(Vec3 point, Vec3 normal) {
        this.normal = normal.normalize();
        this.d = this.normal.dot(point);
        this.origin = point;
        Vec3 uu;
        if (Math.abs(this.normal.z) > 0.9) {
            uu = Vec3.X.sub(this.normal.mul(this.normal.x)).normalize();
        } else {
            uu = Vec3.Z.cross(this.normal).normalize();
        }
        this.u = uu;
        this.v = this.normal.cross(uu).normalize();
    }

    public double distance(Vec3 p) { return normal.dot(p) - d; }

    public boolean contains(Vec3 p, double eps) { return Math.abs(distance(p)) <= eps; }

    public Vec3 project(Vec3 p) { return p.sub(normal.mul(distance(p))); }

    public double[] to2D(Vec3 p) {
        Vec3 r = p.sub(origin);
        return new double[]{r.dot(u), r.dot(v)};
    }

    public Vec3 from2D(double a, double b) { return origin.add(u.mul(a)).add(v.mul(b)); }

    /** Same plane (either orientation)? */
    public boolean sameAs(Plane o, double angEps, double distEps) {
        double c = normal.dot(o.normal);
        if (Math.abs(Math.abs(c) - 1) > angEps) return false;
        return Math.abs(distance(o.origin)) <= distEps;
    }

    /** Ray intersection parameter t, or NaN when parallel. */
    public double intersect(Ray r) {
        double den = normal.dot(r.dir);
        if (Math.abs(den) < 1e-12) return Double.NaN;
        return (d - normal.dot(r.origin)) / den;
    }

    /** Best-fit plane through polygon (Newell), or null for degenerate input. */
    public static Plane fromPolygon(java.util.List<Vec3> pts) {
        double nx = 0, ny = 0, nz = 0;
        double cx = 0, cy = 0, cz = 0;
        int n = pts.size();
        for (int i = 0; i < n; i++) {
            Vec3 a = pts.get(i), b = pts.get((i + 1) % n);
            nx += (a.y - b.y) * (a.z + b.z);
            ny += (a.z - b.z) * (a.x + b.x);
            nz += (a.x - b.x) * (a.y + b.y);
            cx += a.x;
            cy += a.y;
            cz += a.z;
        }
        Vec3 nrm = new Vec3(nx, ny, nz);
        if (nrm.length() < 1e-12) return null;
        return new Plane(new Vec3(cx / n, cy / n, cz / n), nrm);
    }
}
