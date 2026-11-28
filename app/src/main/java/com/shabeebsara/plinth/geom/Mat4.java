package com.shabeebsara.plinth.geom;

/** Immutable 4x4 affine/projective matrix, column-major like OpenGL. */
public final class Mat4 {
    /** m[col*4+row] */
    public final double[] m;

    public static final Mat4 IDENTITY = new Mat4(new double[]{
            1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});

    public Mat4(double[] m) {
        if (m.length != 16) throw new IllegalArgumentException("need 16");
        this.m = m;
    }

    public double get(int row, int col) { return m[col * 4 + row]; }

    public static Mat4 translation(Vec3 t) {
        return new Mat4(new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, t.x, t.y, t.z, 1});
    }

    public static Mat4 scale(double sx, double sy, double sz) {
        return new Mat4(new double[]{sx, 0, 0, 0, 0, sy, 0, 0, 0, 0, sz, 0, 0, 0, 0, 1});
    }

    /** Scale about a point. */
    public static Mat4 scaleAbout(Vec3 c, double sx, double sy, double sz) {
        return translation(c).mul(scale(sx, sy, sz)).mul(translation(c.neg()));
    }

    /** Rotation about an arbitrary axis through origin (radians). */
    public static Mat4 rotation(Vec3 axis, double angle) {
        Vec3 a = axis.normalize();
        double c = Math.cos(angle), s = Math.sin(angle), t = 1 - c;
        double x = a.x, y = a.y, z = a.z;
        return new Mat4(new double[]{
                t * x * x + c, t * x * y + s * z, t * x * z - s * y, 0,
                t * x * y - s * z, t * y * y + c, t * y * z + s * x, 0,
                t * x * z + s * y, t * y * z - s * x, t * z * z + c, 0,
                0, 0, 0, 1});
    }

    public static Mat4 rotationAbout(Vec3 center, Vec3 axis, double angle) {
        return translation(center).mul(rotation(axis, angle)).mul(translation(center.neg()));
    }

    public Mat4 mul(Mat4 o) {
        double[] r = new double[16];
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                double s = 0;
                for (int k = 0; k < 4; k++) s += m[k * 4 + row] * o.m[col * 4 + k];
                r[col * 4 + row] = s;
            }
        }
        return new Mat4(r);
    }

    public Vec3 transformPoint(Vec3 p) {
        double x = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12];
        double y = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13];
        double z = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14];
        double w = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15];
        if (Math.abs(w - 1) > 1e-12 && Math.abs(w) > 1e-15) return new Vec3(x / w, y / w, z / w);
        return new Vec3(x, y, z);
    }

    /** Returns {x,y,z,w} without perspective divide. */
    public double[] transform4(double px, double py, double pz, double pw) {
        return new double[]{
                m[0] * px + m[4] * py + m[8] * pz + m[12] * pw,
                m[1] * px + m[5] * py + m[9] * pz + m[13] * pw,
                m[2] * px + m[6] * py + m[10] * pz + m[14] * pw,
                m[3] * px + m[7] * py + m[11] * pz + m[15] * pw};
    }

    public Vec3 transformDir(Vec3 d) {
        return new Vec3(
                m[0] * d.x + m[4] * d.y + m[8] * d.z,
                m[1] * d.x + m[5] * d.y + m[9] * d.z,
                m[2] * d.x + m[6] * d.y + m[10] * d.z);
    }

    /** Transform a normal (uses inverse-transpose). */
    public Vec3 transformNormal(Vec3 n) {
        Mat4 inv = inverse();
        // inverse transpose * n  == (n^T * inv)^T
        double x = inv.m[0] * n.x + inv.m[1] * n.y + inv.m[2] * n.z;
        double y = inv.m[4] * n.x + inv.m[5] * n.y + inv.m[6] * n.z;
        double z = inv.m[8] * n.x + inv.m[9] * n.y + inv.m[10] * n.z;
        return new Vec3(x, y, z).normalize();
    }

    public Vec3 getTranslation() { return new Vec3(m[12], m[13], m[14]); }

    public double determinant3() {
        return m[0] * (m[5] * m[10] - m[9] * m[6])
                - m[4] * (m[1] * m[10] - m[9] * m[2])
                + m[8] * (m[1] * m[6] - m[5] * m[2]);
    }

    public Mat4 inverse() {
        double[] a = m;
        double[] inv = new double[16];
        inv[0] = a[5] * a[10] * a[15] - a[5] * a[11] * a[14] - a[9] * a[6] * a[15] + a[9] * a[7] * a[14] + a[13] * a[6] * a[11] - a[13] * a[7] * a[10];
        inv[4] = -a[4] * a[10] * a[15] + a[4] * a[11] * a[14] + a[8] * a[6] * a[15] - a[8] * a[7] * a[14] - a[12] * a[6] * a[11] + a[12] * a[7] * a[10];
        inv[8] = a[4] * a[9] * a[15] - a[4] * a[11] * a[13] - a[8] * a[5] * a[15] + a[8] * a[7] * a[13] + a[12] * a[5] * a[11] - a[12] * a[7] * a[9];
        inv[12] = -a[4] * a[9] * a[14] + a[4] * a[10] * a[13] + a[8] * a[5] * a[14] - a[8] * a[6] * a[13] - a[12] * a[5] * a[10] + a[12] * a[6] * a[9];
        inv[1] = -a[1] * a[10] * a[15] + a[1] * a[11] * a[14] + a[9] * a[2] * a[15] - a[9] * a[3] * a[14] - a[13] * a[2] * a[11] + a[13] * a[3] * a[10];
        inv[5] = a[0] * a[10] * a[15] - a[0] * a[11] * a[14] - a[8] * a[2] * a[15] + a[8] * a[3] * a[14] + a[12] * a[2] * a[11] - a[12] * a[3] * a[10];
        inv[9] = -a[0] * a[9] * a[15] + a[0] * a[11] * a[13] + a[8] * a[1] * a[15] - a[8] * a[3] * a[13] - a[12] * a[1] * a[11] + a[12] * a[3] * a[9];
        inv[13] = a[0] * a[9] * a[14] - a[0] * a[10] * a[13] - a[8] * a[1] * a[14] + a[8] * a[2] * a[13] + a[12] * a[1] * a[10] - a[12] * a[2] * a[9];
        inv[2] = a[1] * a[6] * a[15] - a[1] * a[7] * a[14] - a[5] * a[2] * a[15] + a[5] * a[3] * a[14] + a[13] * a[2] * a[7] - a[13] * a[3] * a[6];
        inv[6] = -a[0] * a[6] * a[15] + a[0] * a[7] * a[14] + a[4] * a[2] * a[15] - a[4] * a[3] * a[14] - a[12] * a[2] * a[7] + a[12] * a[3] * a[6];
        inv[10] = a[0] * a[5] * a[15] - a[0] * a[7] * a[13] - a[4] * a[1] * a[15] + a[4] * a[3] * a[13] + a[12] * a[1] * a[7] - a[12] * a[3] * a[5];
        inv[14] = -a[0] * a[5] * a[14] + a[0] * a[6] * a[13] + a[4] * a[1] * a[14] - a[4] * a[2] * a[13] - a[12] * a[1] * a[6] + a[12] * a[2] * a[5];
        inv[3] = -a[1] * a[6] * a[11] + a[1] * a[7] * a[10] + a[5] * a[2] * a[11] - a[5] * a[3] * a[10] - a[9] * a[2] * a[7] + a[9] * a[3] * a[6];
        inv[7] = a[0] * a[6] * a[11] - a[0] * a[7] * a[10] - a[4] * a[2] * a[11] + a[4] * a[3] * a[10] + a[8] * a[2] * a[7] - a[8] * a[3] * a[6];
        inv[11] = -a[0] * a[5] * a[11] + a[0] * a[7] * a[9] + a[4] * a[1] * a[11] - a[4] * a[3] * a[9] - a[8] * a[1] * a[7] + a[8] * a[3] * a[5];
        inv[15] = a[0] * a[5] * a[10] - a[0] * a[6] * a[9] - a[4] * a[1] * a[10] + a[4] * a[2] * a[9] + a[8] * a[1] * a[6] - a[8] * a[2] * a[5];
        double det = a[0] * inv[0] + a[1] * inv[4] + a[2] * inv[8] + a[3] * inv[12];
        if (Math.abs(det) < 1e-30) return IDENTITY;
        double id = 1.0 / det;
        for (int i = 0; i < 16; i++) inv[i] *= id;
        return new Mat4(inv);
    }

    public static Mat4 perspective(double fovyDeg, double aspect, double near, double far) {
        double f = 1.0 / Math.tan(Math.toRadians(fovyDeg) / 2);
        double[] r = new double[16];
        r[0] = f / aspect;
        r[5] = f;
        r[10] = (far + near) / (near - far);
        r[11] = -1;
        r[14] = 2 * far * near / (near - far);
        return new Mat4(r);
    }

    public static Mat4 ortho(double l, double r, double b, double t, double n, double f) {
        double[] o = new double[16];
        o[0] = 2 / (r - l);
        o[5] = 2 / (t - b);
        o[10] = -2 / (f - n);
        o[12] = -(r + l) / (r - l);
        o[13] = -(t + b) / (t - b);
        o[14] = -(f + n) / (f - n);
        o[15] = 1;
        return new Mat4(o);
    }

    public static Mat4 lookAt(Vec3 eye, Vec3 target, Vec3 up) {
        Vec3 f = target.sub(eye).normalize();
        Vec3 s = f.cross(up).normalize();
        if (s.lengthSq() < 1e-12) s = f.anyPerpendicular();
        Vec3 u = s.cross(f);
        double[] r = new double[]{
                s.x, u.x, -f.x, 0,
                s.y, u.y, -f.y, 0,
                s.z, u.z, -f.z, 0,
                -s.dot(eye), -u.dot(eye), f.dot(eye), 1};
        return new Mat4(r);
    }

    public float[] toFloat() {
        float[] f = new float[16];
        for (int i = 0; i < 16; i++) f[i] = (float) m[i];
        return f;
    }

    public boolean isIdentity() {
        for (int i = 0; i < 16; i++) if (Math.abs(m[i] - IDENTITY.m[i]) > 1e-12) return false;
        return true;
    }
}
