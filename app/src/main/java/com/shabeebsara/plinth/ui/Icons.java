package com.shabeebsara.plinth.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Hand-drawn line icons for the toolbar (drawn on a 24x24 grid). */
public final class Icons extends Drawable {
    private final String id;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color = 0xffe8e6f0;
    private int accent = 0xffa78bfa;

    public Icons(String id) {
        this.id = id;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    public void setColors(int color, int accent) {
        this.color = color;
        this.accent = accent;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        float w = getBounds().width(), h = getBounds().height();
        float s = Math.min(w, h) / 24f;
        c.save();
        c.translate(getBounds().left + (w - 24 * s) / 2, getBounds().top + (h - 24 * s) / 2);
        c.scale(s, s);
        p.setStrokeWidth(1.7f);
        p.setColor(color);
        fill.setColor(accent);
        Path path = new Path();
        switch (id) {
            case "select":
                path.moveTo(6, 3);
                path.lineTo(6, 19);
                path.lineTo(10, 15);
                path.lineTo(13, 21);
                path.lineTo(15.5f, 20);
                path.lineTo(12.5f, 14);
                path.lineTo(18, 14);
                path.close();
                c.drawPath(path, p);
                break;
            case "line":
                c.drawLine(5, 19, 19, 5, p);
                c.drawCircle(5, 19, 2, fill);
                c.drawCircle(19, 5, 2, fill);
                break;
            case "rect":
                c.drawRect(4, 6, 20, 18, p);
                c.drawCircle(4, 6, 1.8f, fill);
                c.drawCircle(20, 18, 1.8f, fill);
                break;
            case "circle":
                c.drawCircle(12, 12, 8, p);
                c.drawCircle(12, 12, 1.8f, fill);
                break;
            case "arc":
                c.drawArc(new RectF(4, 6, 20, 22), 180, 180, false, p);
                c.drawCircle(4, 14, 1.8f, fill);
                c.drawCircle(20, 14, 1.8f, fill);
                break;
            case "pushpull":
                c.drawRect(4, 13, 16, 20, p);
                path.moveTo(4, 13);
                path.lineTo(8, 9);
                path.lineTo(20, 9);
                path.lineTo(16, 13);
                c.drawPath(path, p);
                c.drawLine(20, 9, 20, 16, p);
                c.drawLine(16, 20, 20, 16, p);
                p.setColor(accent);
                c.drawLine(12, 11, 12, 2.5f, p);
                c.drawLine(9, 5.5f, 12, 2.5f, p);
                c.drawLine(15, 5.5f, 12, 2.5f, p);
                break;
            case "move":
                c.drawLine(12, 3, 12, 21, p);
                c.drawLine(3, 12, 21, 12, p);
                arrowHead(c, 12, 3, 0, -1);
                arrowHead(c, 12, 21, 0, 1);
                arrowHead(c, 3, 12, -1, 0);
                arrowHead(c, 21, 12, 1, 0);
                break;
            case "rotate":
                c.drawArc(new RectF(4, 4, 20, 20), 40, 280, false, p);
                arrowHead(c, 18.2f, 7.2f, 0.6f, -0.8f);
                c.drawCircle(12, 12, 1.8f, fill);
                break;
            case "scale":
                c.drawRect(4, 10, 14, 20, p);
                p.setColor(accent);
                c.drawLine(10, 14, 20, 4, p);
                c.drawLine(14, 4, 20, 4, p);
                c.drawLine(20, 4, 20, 10, p);
                break;
            case "offset":
                c.drawRect(3, 4, 21, 20, p);
                p.setColor(accent);
                c.drawRect(7, 8, 17, 16, p);
                break;
            case "tape":
                c.drawRoundRect(new RectF(3, 7, 13, 17), 3, 3, p);
                c.drawCircle(8, 12, 2, p);
                p.setColor(accent);
                c.drawLine(13, 15, 21, 15, p);
                c.drawLine(17, 13.5f, 17, 15, p);
                c.drawLine(21, 13, 21, 17, p);
                break;
            case "dimension":
                c.drawLine(4, 14, 20, 14, p);
                c.drawLine(4, 8, 4, 18, p);
                c.drawLine(20, 8, 20, 18, p);
                p.setColor(accent);
                c.drawLine(9, 11, 15, 11, p);
                break;
            case "eraser":
                path.moveTo(9, 20);
                path.lineTo(3.5f, 14.5f);
                path.lineTo(13, 5);
                path.lineTo(20.5f, 12.5f);
                path.lineTo(13, 20);
                path.close();
                c.drawPath(path, p);
                p.setColor(accent);
                c.drawLine(8, 10, 15.5f, 17.5f, p);
                c.drawLine(9, 20, 21, 20, p);
                break;
            case "paint":
                path.moveTo(5, 10);
                path.lineTo(12, 3);
                path.lineTo(19, 10);
                path.lineTo(12, 17);
                path.close();
                c.drawPath(path, p);
                c.drawCircle(19.5f, 17.5f, 2.3f, fill);
                c.drawLine(19.5f, 12, 19.5f, 15, p);
                break;
            case "orbit":
                c.drawOval(new RectF(2.5f, 8, 21.5f, 16), p);
                c.drawCircle(12, 12, 3.2f, fill);
                arrowHead(c, 20, 10, 0.5f, 1);
                break;
            case "pan":
                c.drawCircle(12, 12, 3, p);
                c.drawLine(12, 3, 12, 7, p);
                c.drawLine(12, 17, 12, 21, p);
                c.drawLine(3, 12, 7, 12, p);
                c.drawLine(17, 12, 21, 12, p);
                arrowHead(c, 12, 3, 0, -1);
                arrowHead(c, 12, 21, 0, 1);
                arrowHead(c, 3, 12, -1, 0);
                arrowHead(c, 21, 12, 1, 0);
                break;
            case "extents":
                c.drawCircle(10.5f, 10.5f, 6.5f, p);
                c.drawLine(15.5f, 15.5f, 21, 21, p);
                p.setColor(accent);
                c.drawRect(8, 8, 13, 13, p);
                break;
            case "undo":
                path.moveTo(8, 6);
                path.lineTo(4, 10);
                path.lineTo(8, 14);
                c.drawPath(path, p);
                path = new Path();
                path.moveTo(4, 10);
                path.lineTo(14, 10);
                path.quadTo(20, 10, 20, 15);
                path.quadTo(20, 20, 14, 20);
                path.lineTo(10, 20);
                c.drawPath(path, p);
                break;
            case "redo":
                c.save();
                c.scale(-1, 1, 12, 12);
                path.moveTo(8, 6);
                path.lineTo(4, 10);
                path.lineTo(8, 14);
                c.drawPath(path, p);
                path = new Path();
                path.moveTo(4, 10);
                path.lineTo(14, 10);
                path.quadTo(20, 10, 20, 15);
                path.quadTo(20, 20, 14, 20);
                path.lineTo(10, 20);
                c.drawPath(path, p);
                c.restore();
                break;
            case "multi":
                c.drawRect(3, 7, 13, 17, p);
                p.setColor(accent);
                c.drawRect(9, 3, 19, 13, p);
                c.drawLine(17, 16, 17, 22, p);
                c.drawLine(14, 19, 20, 19, p);
                break;
            case "copy":
                c.drawRect(4, 8, 14, 18, p);
                p.setColor(accent);
                c.drawRect(9, 4, 19, 14, p);
                break;
            case "menu":
                c.drawLine(4, 7, 20, 7, p);
                c.drawLine(4, 12, 20, 12, p);
                c.drawLine(4, 17, 20, 17, p);
                break;
            default:
                c.drawCircle(12, 12, 6, p);
        }
        c.restore();
    }

    private void arrowHead(Canvas c, float x, float y, float dx, float dy) {
        float l = (float) Math.hypot(dx, dy);
        dx /= l;
        dy /= l;
        float px = -dy, py = dx;
        c.drawLine(x, y, x - dx * 3.2f + px * 2.6f, y - dy * 3.2f + py * 2.6f, p);
        c.drawLine(x, y, x - dx * 3.2f - px * 2.6f, y - dy * 3.2f - py * 2.6f, p);
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }

    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
