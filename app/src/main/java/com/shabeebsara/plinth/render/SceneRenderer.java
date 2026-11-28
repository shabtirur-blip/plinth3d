package com.shabeebsara.plinth.render;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.util.Log;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Ops;
import com.shabeebsara.plinth.edit.Preview;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Dimension;
import com.shabeebsara.plinth.model.Edge;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Vertex;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** OpenGL ES 2.0 renderer. One vertex buffer per definition; instances are drawn with a matrix. */
public final class SceneRenderer implements GLSurfaceView.Renderer {
    private static final String TAG = "PlinthGL";
    private final Editor ed;

    // colors
    private static final float[] BG = {0.955f, 0.957f, 0.965f};
    private static final float[] DEFAULT_FRONT = {0.93f, 0.92f, 0.90f, 1f};
    private static final float[] DEFAULT_BACK = {0.71f, 0.66f, 0.84f, 1f};
    private static final float[] EDGE = {0.11f, 0.11f, 0.14f, 1f};
    private static final float[] SEL = {0.35f, 0.25f, 0.95f, 1f};

    private int faceProg, lineProg;
    private int fPos, fNrm, fFront, fBack, fMVP, fNrmMat, fLight, fDefF, fDefB, fTint, fAlpha;
    private int lPos, lMVP, lColor;

    private static final class DefGpu {
        int vbo, nOpaque, nTrans; // vertices
        int evbo, nEdge;
        int key = Integer.MIN_VALUE;
    }

    private final Map<ComponentDef, DefGpu> cache = new IdentityHashMap<>();
    private final List<Integer> garbage = new ArrayList<>();
    private int dynVbo;
    private float lineWidthMax = 1;

    public SceneRenderer(Editor ed) { this.ed = ed; }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        cache.clear();
        faceProg = program(FACE_VS, FACE_FS);
        lineProg = program(LINE_VS, LINE_FS);
        fPos = GLES20.glGetAttribLocation(faceProg, "aPos");
        fNrm = GLES20.glGetAttribLocation(faceProg, "aNrm");
        fFront = GLES20.glGetAttribLocation(faceProg, "aFront");
        fBack = GLES20.glGetAttribLocation(faceProg, "aBack");
        fMVP = GLES20.glGetUniformLocation(faceProg, "uMVP");
        fNrmMat = GLES20.glGetUniformLocation(faceProg, "uNrmMat");
        fLight = GLES20.glGetUniformLocation(faceProg, "uLight");
        fDefF = GLES20.glGetUniformLocation(faceProg, "uDefFront");
        fDefB = GLES20.glGetUniformLocation(faceProg, "uDefBack");
        fTint = GLES20.glGetUniformLocation(faceProg, "uTint");
        fAlpha = GLES20.glGetUniformLocation(faceProg, "uAlpha");
        lPos = GLES20.glGetAttribLocation(lineProg, "aPos");
        lMVP = GLES20.glGetUniformLocation(lineProg, "uMVP");
        lColor = GLES20.glGetUniformLocation(lineProg, "uColor");
        int[] b = new int[1];
        GLES20.glGenBuffers(1, b, 0);
        dynVbo = b[0];
        float[] lw = new float[2];
        GLES20.glGetFloatv(GLES20.GL_ALIASED_LINE_WIDTH_RANGE, lw, 0);
        lineWidthMax = Math.max(1, lw[1]);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
        synchronized (ed) {
            ed.camera.width = width;
            ed.camera.height = height;
        }
    }

    // ------------------------------------------------------------------ frame

    private float[] vp;
    private Vec3 lightDir;

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClearColor(BG[0], BG[1], BG[2], 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        synchronized (ed) {
            try {
                drawAll();
            } catch (RuntimeException e) {
                Log.e(TAG, "draw failed", e);
            }
        }
    }

    private void drawAll() {
        if (!garbage.isEmpty()) {
            int[] ids = new int[garbage.size()];
            for (int i = 0; i < ids.length; i++) ids[i] = garbage.get(i);
            GLES20.glDeleteBuffers(ids.length, ids, 0);
            garbage.clear();
        }
        Camera cam = ed.camera;
        Mat4 vpm = cam.viewProj();
        vp = vpm.toFloat();
        Vec3 f = cam.forward();
        lightDir = f.neg().add(Vec3.Z.mul(0.6)).add(cam.right().mul(0.35)).normalize();

        if (ed.showGrid) drawGrid(cam);

        // pass 1: opaque faces + edges
        List<Object[]> transparent = new ArrayList<>();
        int ctxLen = ed.contextPath.size();
        drawDef(ed.scene.root, Mat4.IDENTITY, 0, ctxLen == 0 ? 0 : 0, null, transparent, 0);

        // pass 2: transparent faces
        if (!transparent.isEmpty()) {
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            for (Object[] t : transparent) {
                DefGpu g = (DefGpu) t[0];
                drawFaces(g, (Mat4) t[1], g.nOpaque, g.nTrans, (Material) t[2], (Boolean) t[3]);
            }
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }

        drawSelection();
        drawDimensions();
        drawPreview();
        cleanupCache();
    }

    private final java.util.Set<ComponentDef> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<ComponentDef, Boolean>());

    private void cleanupCache() {
        // free GPU buffers of definitions that are gone
        if (cache.size() <= ed.scene.defs.size() + 1) return;
        java.util.Set<ComponentDef> live = java.util.Collections.newSetFromMap(new IdentityHashMap<ComponentDef, Boolean>());
        live.add(ed.scene.root);
        live.addAll(ed.scene.defs);
        for (java.util.Iterator<Map.Entry<ComponentDef, DefGpu>> it = cache.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<ComponentDef, DefGpu> en = it.next();
            if (!live.contains(en.getKey())) {
                if (en.getValue().vbo != 0) garbage.add(en.getValue().vbo);
                if (en.getValue().evbo != 0) garbage.add(en.getValue().evbo);
                it.remove();
            }
        }
    }

    /**
     * @param pathDepth how many context-path instances matched on the way down, or -1 if we left the path
     */
    private void drawDef(ComponentDef d, Mat4 world, int pathDepth, int unused, Material inherited,
                         List<Object[]> transparent, int depth) {
        if (depth > 32) return;
        int ctxLen = ed.contextPath.size();
        boolean active = pathDepth == ctxLen;
        DefGpu g = gpu(d);
        boolean faded = !active && ctxLen > 0;
        if (g.nOpaque > 0) drawFaces(g, world, 0, g.nOpaque, inherited, faded);
        if (g.nTrans > 0) transparent.add(new Object[]{g, world, inherited, faded});
        if (g.nEdge > 0) drawLines(g.evbo, g.nEdge, world, faded ? new float[]{0.55f, 0.55f, 0.6f, 1} : EDGE);
        for (int k = 0; k < d.children.size(); k++) {
            Instance i = d.children.get(k);
            if (i.tag != null && !i.tag.visible) continue;
            int nd = -1;
            if (pathDepth >= 0 && pathDepth < ctxLen && ed.contextPath.get(pathDepth) == i) nd = pathDepth + 1;
            else if (pathDepth == ctxLen) nd = ctxLen; // inside the active context: children count as active
            drawDef(i.def, world.mul(i.transform), nd, 0, i.material != null ? i.material : inherited, transparent, depth + 1);
        }
    }

    private void drawFaces(DefGpu g, Mat4 world, int first, int count, Material inherited, boolean faded) {
        GLES20.glUseProgram(faceProg);
        float[] mvp = toF(new Mat4(dbl(vp)).mul(world));
        GLES20.glUniformMatrix4fv(fMVP, 1, false, mvp, 0);
        GLES20.glUniformMatrix3fv(fNrmMat, 1, false, normalMatrix(world), 0);
        GLES20.glUniform3f(fLight, (float) lightDir.x, (float) lightDir.y, (float) lightDir.z);
        if (inherited != null) GLES20.glUniform4f(fDefF, inherited.r(), inherited.g(), inherited.b(), inherited.opacity);
        else GLES20.glUniform4fv(fDefF, 1, DEFAULT_FRONT, 0);
        GLES20.glUniform4fv(fDefB, 1, DEFAULT_BACK, 0);
        if (faded) GLES20.glUniform4f(fTint, 1f, 1f, 1f, 0.55f);
        else GLES20.glUniform4f(fTint, 0, 0, 0, 0);
        GLES20.glUniform1f(fAlpha, ed.xray ? 0.5f : 1f);
        if (ed.xray) {
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
        }
        GLES20.glFrontFace(world.determinant3() < 0 ? GLES20.GL_CW : GLES20.GL_CCW);
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glPolygonOffset(1f, 1f);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, g.vbo);
        int stride = 14 * 4;
        GLES20.glEnableVertexAttribArray(fPos);
        GLES20.glVertexAttribPointer(fPos, 3, GLES20.GL_FLOAT, false, stride, 0);
        GLES20.glEnableVertexAttribArray(fNrm);
        GLES20.glVertexAttribPointer(fNrm, 3, GLES20.GL_FLOAT, false, stride, 12);
        GLES20.glEnableVertexAttribArray(fFront);
        GLES20.glVertexAttribPointer(fFront, 4, GLES20.GL_FLOAT, false, stride, 24);
        GLES20.glEnableVertexAttribArray(fBack);
        GLES20.glVertexAttribPointer(fBack, 4, GLES20.GL_FLOAT, false, stride, 40);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first, count);
        GLES20.glDisableVertexAttribArray(fNrm);
        GLES20.glDisableVertexAttribArray(fFront);
        GLES20.glDisableVertexAttribArray(fBack);
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glFrontFace(GLES20.GL_CCW);
        if (ed.xray) {
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }
    }

    private void drawLines(int vbo, int nVerts, Mat4 world, float[] color) {
        GLES20.glUseProgram(lineProg);
        float[] mvp = toF(new Mat4(dbl(vp)).mul(world));
        GLES20.glUniformMatrix4fv(lMVP, 1, false, mvp, 0);
        GLES20.glUniform4fv(lColor, 1, color, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glEnableVertexAttribArray(lPos);
        GLES20.glVertexAttribPointer(lPos, 3, GLES20.GL_FLOAT, false, 12, 0);
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, nVerts);
    }

    /** Upload world-space line segments to the dynamic buffer and draw them. */
    private void drawDynLines(float[] data, int nVerts, float[] color, float width, boolean onTop) {
        if (nVerts == 0) return;
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dynVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, nVerts * 12, fb(data, nVerts * 3), GLES20.GL_STREAM_DRAW);
        if (onTop) GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glLineWidth(Math.min(width, lineWidthMax));
        drawLines(dynVbo, nVerts, Mat4.IDENTITY, color);
        GLES20.glLineWidth(1);
        if (onTop) GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }

    private void drawDynTris(float[] pos, int nVerts, float[] color) {
        if (nVerts == 0) return;
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glPolygonOffset(-1f, -2f);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dynVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, nVerts * 12, fb(pos, nVerts * 3), GLES20.GL_STREAM_DRAW);
        GLES20.glUseProgram(lineProg);
        GLES20.glUniformMatrix4fv(lMVP, 1, false, vp, 0);
        GLES20.glUniform4fv(lColor, 1, color, 0);
        GLES20.glEnableVertexAttribArray(lPos);
        GLES20.glVertexAttribPointer(lPos, 3, GLES20.GL_FLOAT, false, 12, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, nVerts);
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------------ overlays

    private void drawGrid(Camera cam) {
        double ext = Math.max(10, cam.distance * 2.5);
        double step = Math.pow(10, Math.floor(Math.log10(Math.max(0.1, cam.distance / 4))));
        if (step < 0.1) step = 0.1;
        int n = (int) Math.min(120, Math.ceil(ext / step));
        double cx = Math.round(cam.target.x / step) * step, cy = Math.round(cam.target.y / step) * step;
        FloatList fl = new FloatList();
        for (int i = -n; i <= n; i++) {
            double x = cx + i * step, y = cy + i * step;
            if (Math.abs(x) > 1e-9) fl.seg(x, cy - n * step, 0, x, cy + n * step, 0);
            if (Math.abs(y) > 1e-9) fl.seg(cx - n * step, y, 0, cx + n * step, y, 0);
        }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        drawDynLines(fl.a, fl.n / 3, new float[]{0.55f, 0.57f, 0.65f, 0.22f}, 1, false);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        double big = Math.max(ext, 50);
        FloatList ax = new FloatList();
        ax.seg(0, 0, 0, big, 0, 0);
        drawDynLines(ax.a, 2, new float[]{0.90f, 0.28f, 0.30f, 1}, 2, false);
        ax = new FloatList();
        ax.seg(0, 0, 0, 0, big, 0);
        drawDynLines(ax.a, 2, new float[]{0.19f, 0.64f, 0.42f, 1}, 2, false);
        ax = new FloatList();
        ax.seg(0, 0, 0, 0, 0, big);
        drawDynLines(ax.a, 2, new float[]{0.24f, 0.39f, 0.87f, 1}, 2, false);
        ax = new FloatList();
        ax.seg(0, 0, 0, -big, 0, 0);
        ax.seg(0, 0, 0, 0, -big, 0);
        ax.seg(0, 0, 0, 0, 0, -big);
        drawDynLines(ax.a, 6, new float[]{0.6f, 0.6f, 0.68f, 0.8f}, 1, false);
    }

    private void drawSelection() {
        if (ed.selection.isEmpty()) return;
        Mat4 w = ed.ctxWorld();
        FloatList tris = new FloatList(), lines = new FloatList();
        for (Object o : ed.selection) {
            if (o instanceof Face) {
                Face fc = (Face) o;
                int[] t = fc.triangles();
                List<Vertex> tv = fc.triVerts();
                for (int i = 0; i + 2 < t.length; i += 3)
                    for (int k = 0; k < 3; k++) {
                        Vec3 p = w.transformPoint(tv.get(t[i + k]).p);
                        tris.add(p.x, p.y, p.z);
                    }
            } else if (o instanceof Edge) {
                Edge e = (Edge) o;
                Vec3 a = w.transformPoint(e.a.p), b = w.transformPoint(e.b.p);
                lines.seg(a.x, a.y, a.z, b.x, b.y, b.z);
            } else if (o instanceof Instance) {
                Instance in = (Instance) o;
                double[] b = Ops.defBounds(in.def, 0);
                if (b == null) continue;
                Mat4 m = w.mul(in.transform);
                Vec3[] c = new Vec3[8];
                for (int i = 0; i < 8; i++)
                    c[i] = m.transformPoint(new Vec3((i & 1) == 0 ? b[0] : b[3], (i & 2) == 0 ? b[1] : b[4], (i & 4) == 0 ? b[2] : b[5]));
                int[][] E = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
                for (int[] e : E) lines.seg(c[e[0]].x, c[e[0]].y, c[e[0]].z, c[e[1]].x, c[e[1]].y, c[e[1]].z);
            }
        }
        drawDynTris(tris.a, tris.n / 3, new float[]{SEL[0], SEL[1], SEL[2], 0.28f});
        drawDynLines(lines.a, lines.n / 3, SEL, 3, false);
        // active context box
    }

    private void drawDimensions() {
        if (ed.scene.dims.isEmpty()) return;
        FloatList l = new FloatList();
        for (Dimension d : ed.scene.dims) {
            Vec3 a2 = d.a.add(d.offset), b2 = d.b.add(d.offset);
            l.seg(d.a.x, d.a.y, d.a.z, a2.x, a2.y, a2.z);
            l.seg(d.b.x, d.b.y, d.b.z, b2.x, b2.y, b2.z);
            l.seg(a2.x, a2.y, a2.z, b2.x, b2.y, b2.z);
        }
        drawDynLines(l.a, l.n / 3, new float[]{0.2f, 0.2f, 0.3f, 1}, 1, false);
    }

    private void drawPreview() {
        Preview p = ed.preview;
        synchronized (p) {
            if (!p.polys.isEmpty()) {
                FloatList t = new FloatList();
                for (List<Vec3> poly : p.polys) {
                    if (poly.size() < 3) continue;
                    // fan triangulation (good enough for previews of convex shapes)
                    Vec3 o = poly.get(0);
                    for (int i = 1; i + 1 < poly.size(); i++) {
                        Vec3 b = poly.get(i), c = poly.get(i + 1);
                        t.add(o.x, o.y, o.z);
                        t.add(b.x, b.y, b.z);
                        t.add(c.x, c.y, c.z);
                    }
                }
                drawDynTris(t.a, t.n / 3, new float[]{0.55f, 0.36f, 0.96f, 0.22f});
            }
            // group segments by color
            Map<Integer, FloatList> byColor = new java.util.LinkedHashMap<>();
            for (Preview.Seg s : p.segs) {
                FloatList fl = byColor.get(s.color);
                if (fl == null) byColor.put(s.color, fl = new FloatList());
                if (s.dashed) {
                    double len = s.a.dist(s.b);
                    double dash = ed.camera.pixelSizeAt(s.a.lerp(s.b, 0.5)) * 8 * ed.density;
                    int n = (int) Math.min(400, Math.max(1, len / dash));
                    for (int i = 0; i < n; i += 2) {
                        Vec3 a = s.a.lerp(s.b, (double) i / n), b = s.a.lerp(s.b, Math.min(1, (double) (i + 1) / n));
                        fl.seg(a.x, a.y, a.z, b.x, b.y, b.z);
                    }
                } else fl.seg(s.a.x, s.a.y, s.a.z, s.b.x, s.b.y, s.b.z);
            }
            for (Map.Entry<Integer, FloatList> en : byColor.entrySet()) {
                int c = en.getKey();
                float[] col = {((c >> 16) & 0xff) / 255f, ((c >> 8) & 0xff) / 255f, (c & 0xff) / 255f, ((c >>> 24) & 0xff) / 255f};
                drawDynLines(en.getValue().a, en.getValue().n / 3, col, 2.5f, true);
            }
        }
    }

    // ------------------------------------------------------------------ buffers

    private DefGpu gpu(ComponentDef d) {
        DefGpu g = cache.get(d);
        if (g == null) {
            g = new DefGpu();
            cache.put(d, g);
        }
        int key = d.mesh.version * 7919 + ed.scene.matVersion;
        if (g.key == key) return g;
        g.key = key;
        // faces
        FloatList opaque = new FloatList(), trans = new FloatList();
        for (Face f : d.mesh.faces) {
            Material fm = f.material, bm = f.backMaterial;
            boolean isTrans = (fm != null && fm.opacity < 0.99f) || (bm != null && bm.opacity < 0.99f);
            FloatList dst = isTrans ? trans : opaque;
            Vec3 n = f.normal();
            float[] fc = fm == null ? new float[]{0, 0, 0, 0} : new float[]{fm.r(), fm.g(), fm.b(), Math.max(0.05f, fm.opacity)};
            float[] bc = bm == null ? new float[]{0, 0, 0, 0} : new float[]{bm.r(), bm.g(), bm.b(), Math.max(0.05f, bm.opacity)};
            int[] t = f.triangles();
            List<Vertex> tv = f.triVerts();
            for (int i = 0; i + 2 < t.length; i += 3) {
                for (int k = 0; k < 3; k++) {
                    Vec3 p = tv.get(t[i + k]).p;
                    dst.add(p.x, p.y, p.z);
                    dst.add(n.x, n.y, n.z);
                    dst.add4(fc);
                    dst.add4(bc);
                }
            }
        }
        float[] all = new float[opaque.n + trans.n];
        System.arraycopy(opaque.a, 0, all, 0, opaque.n);
        System.arraycopy(trans.a, 0, all, opaque.n, trans.n);
        g.nOpaque = opaque.n / 14;
        g.nTrans = trans.n / 14;
        if (g.vbo == 0) g.vbo = genBuffer();
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, g.vbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, Math.max(4, all.length * 4), fb(all, all.length), GLES20.GL_STATIC_DRAW);
        // edges
        FloatList el = new FloatList();
        for (Edge e : d.mesh.edges) {
            if (e.soft) continue;
            el.seg(e.a.p.x, e.a.p.y, e.a.p.z, e.b.p.x, e.b.p.y, e.b.p.z);
        }
        g.nEdge = el.n / 3;
        if (g.evbo == 0) g.evbo = genBuffer();
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, g.evbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, Math.max(4, el.n * 4), fb(el.a, el.n), GLES20.GL_STATIC_DRAW);
        return g;
    }

    private static int genBuffer() {
        int[] b = new int[1];
        GLES20.glGenBuffers(1, b, 0);
        return b[0];
    }

    private static FloatBuffer fb(float[] a, int n) {
        FloatBuffer f = ByteBuffer.allocateDirect(Math.max(4, n * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer();
        f.put(a, 0, n);
        f.position(0);
        return f;
    }

    static final class FloatList {
        float[] a = new float[256];
        int n;

        void ensure(int k) {
            if (n + k > a.length) a = java.util.Arrays.copyOf(a, Math.max(a.length * 2, n + k));
        }

        void add(double x, double y, double z) {
            ensure(3);
            a[n++] = (float) x;
            a[n++] = (float) y;
            a[n++] = (float) z;
        }

        void add4(float[] v) {
            ensure(4);
            a[n++] = v[0];
            a[n++] = v[1];
            a[n++] = v[2];
            a[n++] = v[3];
        }

        void seg(double x0, double y0, double z0, double x1, double y1, double z1) {
            add(x0, y0, z0);
            add(x1, y1, z1);
        }
    }

    private static double[] dbl(float[] f) {
        double[] d = new double[16];
        for (int i = 0; i < 16; i++) d[i] = f[i];
        return d;
    }

    private static float[] toF(Mat4 m) { return m.toFloat(); }

    private static float[] normalMatrix(Mat4 m) {
        Mat4 it = m.inverse();
        // transpose of inverse, upper 3x3, column-major
        return new float[]{
                (float) it.m[0], (float) it.m[4], (float) it.m[8],
                (float) it.m[1], (float) it.m[5], (float) it.m[9],
                (float) it.m[2], (float) it.m[6], (float) it.m[10]};
    }

    // ------------------------------------------------------------------ shaders

    private static final String FACE_VS =
            "uniform mat4 uMVP; uniform mat3 uNrmMat; uniform vec3 uLight;\n" +
            "attribute vec3 aPos; attribute vec3 aNrm; attribute vec4 aFront; attribute vec4 aBack;\n" +
            "varying vec4 vFront; varying vec4 vBack; varying float vSF; varying float vSB;\n" +
            "void main(){\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "  vec3 n = normalize(uNrmMat * aNrm);\n" +
            "  float d = dot(n, uLight);\n" +
            "  float sky = 0.5 + 0.5 * n.z;\n" +
            "  vSF = 0.58 + 0.34 * max(d, 0.0) + 0.08 * sky;\n" +
            "  vSB = 0.58 + 0.34 * max(-d, 0.0) + 0.08 * (1.0 - sky);\n" +
            "  vFront = aFront; vBack = aBack;\n" +
            "}\n";

    private static final String FACE_FS =
            "precision mediump float;\n" +
            "uniform vec4 uDefFront; uniform vec4 uDefBack; uniform vec4 uTint; uniform float uAlpha;\n" +
            "varying vec4 vFront; varying vec4 vBack; varying float vSF; varying float vSB;\n" +
            "void main(){\n" +
            "  vec4 c; float s;\n" +
            "  if (gl_FrontFacing) { c = vFront.a > 0.0 ? vFront : uDefFront; s = vSF; }\n" +
            "  else { c = vBack.a > 0.0 ? vBack : (vFront.a > 0.0 ? vec4(vFront.rgb, vFront.a) : uDefBack); s = vSB; }\n" +
            "  vec3 rgb = mix(c.rgb * s, uTint.rgb, uTint.a);\n" +
            "  gl_FragColor = vec4(rgb, c.a * uAlpha);\n" +
            "}\n";

    private static final String LINE_VS =
            "uniform mat4 uMVP; attribute vec3 aPos;\n" +
            "void main(){ gl_Position = uMVP * vec4(aPos, 1.0); }\n";

    private static final String LINE_FS =
            "precision mediump float; uniform vec4 uColor;\n" +
            "void main(){ gl_FragColor = uColor; }\n";

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e(TAG, "shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private static int program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) Log.e(TAG, "link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }
}
