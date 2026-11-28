package com.shabeebsara.plinth.geom;

/** Mutable-free 3D vector (double precision). Model units are meters. */
public final class Vec3 {
    public final double x, y, z;

    public static final Vec3 ZERO = new Vec3(0, 0, 0);
    public static final Vec3 X = new Vec3(1, 0, 0);
    public static final Vec3 Y = new Vec3(0, 1, 0);
    public static final Vec3 Z = new Vec3(0, 0, 1);

    public Vec3(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public Vec3 add(Vec3 o) { return new Vec3(x + o.x, y + o.y, z + o.z); }
    public Vec3 sub(Vec3 o) { return new Vec3(x - o.x, y - o.y, z - o.z); }
    public Vec3 mul(double s) { return new Vec3(x * s, y * s, z * s); }
    public Vec3 neg() { return new Vec3(-x, -y, -z); }
    public double dot(Vec3 o) { return x * o.x + y * o.y + z * o.z; }

    public Vec3 cross(Vec3 o) {
        return new Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
    }

    public double length() { return Math.sqrt(x * x + y * y + z * z); }
    public double lengthSq() { return x * x + y * y + z * z; }

    public Vec3 normalize() {
        double l = length();
        if (l < 1e-15) return new Vec3(0, 0, 0);
        return new Vec3(x / l, y / l, z / l);
    }

    public double dist(Vec3 o) { return sub(o).length(); }

    public Vec3 lerp(Vec3 o, double t) {
        return new Vec3(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t);
    }

    public boolean near(Vec3 o, double eps) { return dist(o) <= eps; }

    /** Any unit vector perpendicular to this one. */
    public Vec3 anyPerpendicular() {
        Vec3 n = normalize();
        Vec3 a = Math.abs(n.z) < 0.9 ? Z : X;
        return a.cross(n).normalize();
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.US, "(%.4f, %.4f, %.4f)", x, y, z);
    }
}
