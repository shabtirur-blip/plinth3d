package com.shabeebsara.plinth.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Preview;
import com.shabeebsara.plinth.edit.Snap;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.model.Dimension;
import com.shabeebsara.plinth.tools.SelectTool;

/** 2D overlay: inference markers, measurement labels, dimension text, selection box. */
public final class HudView extends View {
    private final Editor ed;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public HudView(Context c, Editor ed) {
        super(c);
        this.ed = ed;
        d = getResources().getDisplayMetrics().density;
        text.setTextSize(12 * d);
        text.setColor(0xffffffff);
        bubble.setColor(0xe6201c2e);
        marker.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.5f * d);
        setWillNotDraw(false);
    }

    private void label(Canvas c, float x, float y, String s, int accent) {
        float w = text.measureText(s) + 12 * d, h = 20 * d;
        RectF r = new RectF(x, y, x + w, y + h);
        bubble.setColor(0xe6201c2e);
        c.drawRoundRect(r, 6 * d, 6 * d, bubble);
        if (accent != 0) {
            marker.setColor(accent);
            c.drawRect(x, y + 4 * d, x + 3 * d, y + h - 4 * d, marker);
        }
        c.drawText(s, x + 7 * d, y + h - 6 * d, text);
    }

    @Override
    protected void onDraw(Canvas c) {
        synchronized (ed) {
            // dimension texts
            for (Dimension dm : ed.scene.dims) {
                Vec3 mid = dm.a.lerp(dm.b, 0.5).add(dm.offset);
                double[] p = ed.camera.project(mid);
                if (p[3] > 0) continue;
                String s = ed.fmt(dm.length());
                float w = text.measureText(s) + 10 * d;
                bubble.setColor(0xf0ffffff);
                c.drawRoundRect(new RectF((float) p[0] - w / 2, (float) p[1] - 10 * d, (float) p[0] + w / 2, (float) p[1] + 8 * d), 4 * d, 4 * d, bubble);
                text.setColor(0xff1f1d2b);
                c.drawText(s, (float) p[0] - w / 2 + 5 * d, (float) p[1] + 4 * d, text);
                text.setColor(0xffffffff);
            }
            Preview pv = ed.preview;
            synchronized (pv) {
                for (Preview.Label l : pv.labels) {
                    double[] p = ed.camera.project(l.at);
                    if (p[3] > 0) continue;
                    label(c, (float) p[0] + 14 * d, (float) p[1] - 30 * d, l.text, 0xffa78bfa);
                }
                Snap s = pv.snap;
                if (s != null && s.point != null && s.type != Snap.Type.NONE) {
                    double[] p = ed.camera.project(s.point);
                    if (p[3] == 0) {
                        int col;
                        switch (s.type) {
                            case ENDPOINT: col = 0xff10b981; break;
                            case MIDPOINT: col = 0xff06b6d4; break;
                            case ON_EDGE: col = 0xffef4444; break;
                            case ON_FACE: col = 0xff6366f1; break;
                            case ON_AXIS: col = Preview.axisColor(s.axis); break;
                            case ORIGIN: col = 0xfff59e0b; break;
                            default: col = 0xff9ca3af;
                        }
                        float x = (float) p[0], y = (float) p[1];
                        marker.setColor(col);
                        stroke.setColor(0xffffffff);
                        float r = 5.5f * d;
                        if (s.type == Snap.Type.MIDPOINT) {
                            android.graphics.Path t = new android.graphics.Path();
                            t.moveTo(x, y - r * 1.2f);
                            t.lineTo(x + r * 1.1f, y + r * 0.8f);
                            t.lineTo(x - r * 1.1f, y + r * 0.8f);
                            t.close();
                            c.drawPath(t, marker);
                            c.drawPath(t, stroke);
                        } else if (s.type == Snap.Type.ON_FACE) {
                            c.save();
                            c.rotate(45, x, y);
                            c.drawRect(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, marker);
                            c.drawRect(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, stroke);
                            c.restore();
                        } else if (s.type == Snap.Type.ON_EDGE) {
                            c.drawRect(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, marker);
                            c.drawRect(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, stroke);
                        } else {
                            c.drawCircle(x, y, r, marker);
                            c.drawCircle(x, y, r, stroke);
                        }
                        String lab = s.label();
                        if (!lab.isEmpty()) label(c, x + 12 * d, y + 8 * d, lab, col);
                    }
                }
            }
            if (ed.tool instanceof SelectTool) {
                double[] b = ((SelectTool) ed.tool).box();
                if (b != null) {
                    boolean crossing = b[2] < b[0];
                    marker.setColor(crossing ? 0x2210b981 : 0x228b5cf6);
                    RectF r = new RectF((float) Math.min(b[0], b[2]), (float) Math.min(b[1], b[3]), (float) Math.max(b[0], b[2]), (float) Math.max(b[1], b[3]));
                    c.drawRect(r, marker);
                    stroke.setColor(crossing ? 0xff10b981 : 0xff8b5cf6);
                    if (crossing) stroke.setPathEffect(new android.graphics.DashPathEffect(new float[]{6 * d, 4 * d}, 0));
                    c.drawRect(r, stroke);
                    stroke.setPathEffect(null);
                }
            }
            // context banner + axis lock
            float y = 10 * d;
            if (!ed.contextPath.isEmpty()) {
                String n = ed.contextPath.get(ed.contextPath.size() - 1).def.name;
                label(c, getWidth() / 2f - text.measureText("Editing: " + n) / 2, y, "Editing: " + n + "   (Esc / tap outside to close)", 0xffa78bfa);
                y += 26 * d;
            }
            if (ed.axisLock != null) {
                label(c, getWidth() / 2f - 40 * d, y, "Axis locked: " + (ed.axisLock == Vec3.X ? "X" : ed.axisLock == Vec3.Y ? "Y" : "Z"), Preview.axisColor(ed.axisLock));
            }
        }
    }
}
