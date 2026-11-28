package com.shabeebsara.plinth.render;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Ray;
import com.shabeebsara.plinth.geom.Vec3;

/** Orbit camera around a target point, Z up. Pure Java so tools can use it on any thread. */
public final class Camera {
    public Vec3 target = new Vec3(2, 2, 0.5);
    public double distance = 14;
    /** Rotation around Z, radians. */
    public double yaw = Math.toRadians(-55);
    /** Elevation angle, radians. */
    public double pitch = Math.toRadians(30);
    public double fovy = 45;
    public boolean ortho = false;
    public int width = 1, height = 1;

    public synchronized Camera copy() {
        Camera c = new Camera();
        c.target = target;
        c.distance = distance;
        c.yaw = yaw;
        c.pitch = pitch;
        c.fovy = fovy;
        c.ortho = ortho;
        c.width = width;
        c.height = height;
        return c;
    }

    public Vec3 eye() {
        double cp = Math.cos(pitch);
        Vec3 dir = new Vec3(cp * Math.cos(yaw), cp * Math.sin(yaw), Math.sin(pitch));
        return target.add(dir.mul(distance));
    }

    public Vec3 forward() { return target.sub(eye()).normalize(); }

    public Vec3 up() {
        // world Z projected; at the poles use yaw direction
        Vec3 f = forward();
        Vec3 right = f.cross(Vec3.Z);
        if (right.lengthSq() < 1e-10) right = new Vec3(-Math.sin(yaw), Math.cos(yaw), 0);
        return right.normalize().cross(f).normalize();
    }

    public Vec3 right() { return forward().cross(up()).normalize(); }

    public Mat4 view() { return Mat4.lookAt(eye(), target, up()); }

    public double near() { return Math.max(0.01, distance * 0.002); }

    public double far() { return Math.max(1000, distance * 200); }

    public Mat4 projection() {
        double aspect = (double) width / Math.max(1, height);
        if (ortho) {
            double h = distance * Math.tan(Math.toRadians(fovy) / 2);
            double w = h * aspect;
            return Mat4.ortho(-w, w, -h, h, -far(), far());
        }
        return Mat4.perspective(fovy, aspect, near(), far());
    }

    public Mat4 viewProj() { return projection().mul(view()); }

    /** World-space ray through a screen pixel (origin top-left). */
    public Ray ray(double sx, double sy) {
        double nx = 2 * sx / width - 1, ny = 1 - 2 * sy / height;
        Mat4 inv = viewProj().inverse();
        Vec3 a = inv.transformPoint(new Vec3(nx, ny, -1));
        Vec3 b = inv.transformPoint(new Vec3(nx, ny, 1));
        if (ortho) {
            // start well behind the view
            Vec3 d = b.sub(a).normalize();
            return new Ray(a, d);
        }
        return new Ray(eye(), b.sub(eye()));
    }

    /** Screen projection {x, y, depth(0..1), behind(0/1)}. */
    public double[] project(Vec3 p) {
        double[] c = viewProj().transform4(p.x, p.y, p.z, 1);
        boolean behind = c[3] <= 1e-9;
        double w = behind ? 1e-9 : c[3];
        double x = (c[0] / w + 1) / 2 * width;
        double y = (1 - c[1] / w) / 2 * height;
        return new double[]{x, y, (c[2] / w + 1) / 2, behind ? 1 : 0};
    }

    public void orbit(double dxPx, double dyPx) {
        yaw -= dxPx * 0.008;
        pitch += dyPx * 0.008;
        double lim = Math.toRadians(89.5);
        pitch = Math.max(-lim, Math.min(lim, pitch));
    }

    /** Orbit around a pivot point (keeps the pivot fixed on screen). */
    public void orbitAround(Vec3 pivot, double dxPx, double dyPx) {
        if (pivot == null) {
            orbit(dxPx, dyPx);
            return;
        }
        Vec3 eye0 = eye();
        double yaw0 = yaw, pitch0 = pitch;
        orbit(dxPx, dyPx);
        double dyaw = yaw - yaw0, dpitch = pitch - pitch0;
        // rotate eye and target around pivot by the same rotation
        Vec3 rightAxis = new Vec3(-Math.sin(yaw0), Math.cos(yaw0), 0);
        Mat4 r = Mat4.rotation(Vec3.Z, dyaw).mul(Mat4.rotation(rightAxis, -dpitch));
        Vec3 newEye = pivot.add(r.transformDir(eye0.sub(pivot)));
        Vec3 dir = new Vec3(Math.cos(pitch) * Math.cos(yaw), Math.cos(pitch) * Math.sin(yaw), Math.sin(pitch));
        target = newEye.sub(dir.mul(distance));
    }

    public void pan(double dxPx, double dyPx) {
        double h = 2 * distance * Math.tan(Math.toRadians(fovy) / 2);
        double perPx = h / Math.max(1, height);
        target = target.add(right().mul(-dxPx * perPx)).add(up().mul(dyPx * perPx));
    }

    /** Zoom by factor (<1 = closer) keeping the world point under (sx, sy) fixed when possible. */
    public void zoom(double factor, double sx, double sy, Vec3 anchor) {
        factor = Math.max(0.2, Math.min(5, factor));
        if (anchor == null) {
            distance *= factor;
            return;
        }
        Vec3 e = eye();
        Vec3 newEye = anchor.add(e.sub(anchor).mul(factor));
        Vec3 delta = newEye.sub(e);
        target = target.add(delta);
        distance *= factor;
        if (ortho) {
            // ortho: move target toward anchor in the view plane
            Vec3 toA = anchor.sub(target);
            Vec3 f = forward();
            Vec3 inPlane = toA.sub(f.mul(toA.dot(f)));
            target = target.add(inPlane.mul(1 - factor));
        }
        distance = Math.max(0.05, Math.min(1e5, distance));
    }

    public void zoomExtents(double[] b) {
        if (b == null) {
            target = new Vec3(2, 2, 0.5);
            distance = 14;
            return;
        }
        Vec3 c = new Vec3((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2);
        double r = Math.max(0.5, new Vec3(b[3] - b[0], b[4] - b[1], b[5] - b[2]).length() / 2);
        target = c;
        double aspect = (double) width / Math.max(1, height);
        double fov = Math.toRadians(fovy) / 2;
        double fovMin = Math.min(fov, Math.atan(Math.tan(fov) * aspect));
        distance = r / Math.sin(fovMin) * 1.1;
    }

    public void setView(String v) {
        double lim = Math.toRadians(89.9);
        switch (v) {
            case "top": yaw = Math.toRadians(-90); pitch = lim; break;
            case "bottom": yaw = Math.toRadians(-90); pitch = -lim; break;
            case "front": yaw = Math.toRadians(-90); pitch = 0; break;
            case "back": yaw = Math.toRadians(90); pitch = 0; break;
            case "right": yaw = 0; pitch = 0; break;
            case "left": yaw = Math.toRadians(180); pitch = 0; break;
            default: yaw = Math.toRadians(-55); pitch = Math.toRadians(30); break;
        }
    }

    /** World size of one screen pixel at a point (for pick tolerances). */
    public double pixelSizeAt(Vec3 p) {
        double h = ortho ? 2 * distance * Math.tan(Math.toRadians(fovy) / 2)
                : 2 * Math.max(near(), p.sub(eye()).dot(forward())) * Math.tan(Math.toRadians(fovy) / 2);
        return h / Math.max(1, height);
    }
}
