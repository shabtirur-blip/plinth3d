package com.shabeebsara.plinth.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;

import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.Picker;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.render.SceneRenderer;
import com.shabeebsara.plinth.tools.SelectTool;

/**
 * GL viewport with input handling.
 * Touch: one finger = active tool (Select: drag orbits), two fingers = pan + pinch zoom,
 * three fingers = orbit, long-press = context menu.
 * Mouse: left = tool, middle drag = orbit (Shift = pan), wheel = zoom, right click = context menu.
 */
public final class ModelView extends GLSurfaceView {
    public interface ContextMenuHost {
        void showContextMenu(float x, float y);
    }

    private final Editor ed;
    private final HudView hud;
    private ContextMenuHost host;

    private enum Mode { NONE, TOOL, NAV, MOUSE_ORBIT, MOUSE_PAN }

    private Mode mode = Mode.NONE;
    private float lastCx, lastCy, lastSpan;
    private int lastCount;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable longPress;
    private float downX, downY;

    public ModelView(Context c, Editor ed, HudView hud) {
        super(c);
        this.ed = ed;
        this.hud = hud;
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        setRenderer(new SceneRenderer(ed));
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        setFocusable(true);
        setFocusableInTouchMode(false);
    }

    public void setContextMenuHost(ContextMenuHost h) { host = h; }

    public void refresh() {
        requestRender();
        hud.invalidate();
    }

    private void meta(MotionEvent e) {
        int m = e.getMetaState();
        ed.modifierCtrl = (m & (android.view.KeyEvent.META_CTRL_ON | android.view.KeyEvent.META_META_ON)) != 0;
        ed.modifierShift = (m & android.view.KeyEvent.META_SHIFT_ON) != 0;
    }

    private static boolean isMouse(MotionEvent e) {
        return e.isFromSource(InputDevice.SOURCE_MOUSE) || e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent e) {
        if (!isMouse(e) && !e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return super.onGenericMotionEvent(e);
        meta(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_MOVE:
                synchronized (ed) {
                    ed.lastInputMouse = true;
                    if (ed.tool != null) ed.tool.pointerMove(e.getX(), e.getY(), false);
                }
                refresh();
                return true;
            case MotionEvent.ACTION_SCROLL: {
                float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                synchronized (ed) {
                    zoomAt(e.getX(), e.getY(), v > 0 ? 0.85 : 1 / 0.85);
                }
                refresh();
                return true;
            }
            default:
                return super.onGenericMotionEvent(e);
        }
    }

    private void zoomAt(double x, double y, double factor) {
        Picker.Hit h = ed.pick(x, y, true);
        Vec3 anchor = h.kind == Picker.Kind.FACE ? h.point : null;
        if (anchor == null) {
            // anchor on the ground plane if visible
            com.shabeebsara.plinth.geom.Ray r = ed.camera.ray(x, y);
            double t = com.shabeebsara.plinth.geom.Plane.GROUND.intersect(r);
            if (!Double.isNaN(t) && t > 0 && t < ed.camera.distance * 20) anchor = r.at(t);
        }
        ed.camera.zoom(factor, x, y, anchor);
        ed.changed();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        meta(e);
        boolean mouse = isMouse(e);
        int action = e.getActionMasked();
        if (mouse) return mouseEvent(e, action);

        int count = e.getPointerCount();
        float cx = 0, cy = 0;
        for (int i = 0; i < count; i++) {
            cx += e.getX(i);
            cy += e.getY(i);
        }
        cx /= count;
        cy /= count;
        float span = 0;
        if (count >= 2) span = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));

        synchronized (ed) {
            ed.lastInputMouse = false;
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    mode = Mode.TOOL;
                    downX = e.getX();
                    downY = e.getY();
                    if (ed.tool != null) ed.tool.pointerDown(e.getX(), e.getY());
                    scheduleLongPress(e.getX(), e.getY());
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    cancelHold();
                    if (mode == Mode.TOOL && ed.tool != null) ed.tool.cancelPress();
                    mode = Mode.NAV;
                    lastCx = cx;
                    lastCy = cy;
                    lastSpan = span;
                    lastCount = count;
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    // recompute the centroid without the lifted pointer next move
                    lastCount = -1;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (mode == Mode.TOOL) {
                        if (Math.hypot(e.getX() - downX, e.getY() - downY) > 10 * ed.density) cancelHold();
                        if (ed.tool != null) ed.tool.pointerMove(e.getX(), e.getY(), true);
                    } else if (mode == Mode.NAV) {
                        if (lastCount != count) {
                            lastCx = cx;
                            lastCy = cy;
                            lastSpan = span;
                            lastCount = count;
                            break;
                        }
                        if (count >= 3) {
                            ed.camera.orbit(cx - lastCx, cy - lastCy);
                        } else if (count == 2) {
                            ed.camera.pan(cx - lastCx, cy - lastCy);
                            if (lastSpan > 10 && span > 10) {
                                double f = lastSpan / span;
                                if (Math.abs(f - 1) > 0.002) zoomAt(cx, cy, f);
                            }
                        }
                        lastCx = cx;
                        lastCy = cy;
                        lastSpan = span;
                        ed.changed();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    cancelHold();
                    if (mode == Mode.TOOL && ed.tool != null) ed.tool.pointerUp(e.getX(), e.getY());
                    mode = Mode.NONE;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    cancelHold();
                    if (ed.tool != null) ed.tool.cancelPress();
                    mode = Mode.NONE;
                    break;
                default:
                    break;
            }
        }
        refresh();
        return true;
    }

    private void scheduleLongPress(final float x, final float y) {
        cancelHold();
        if (!(ed.tool instanceof SelectTool)) return;
        longPress = new Runnable() {
            @Override
            public void run() {
                longPress = null;
                synchronized (ed) {
                    if (ed.tool != null) ed.tool.cancelPress();
                    // select what's under the finger first
                    Picker.Hit h = ed.pick(x, y, false);
                    Object o = ed.selectable(h);
                    if (o != null && !ed.selection.contains(o)) {
                        ed.selection.clear();
                        ed.selection.add(o);
                        ed.changed();
                    }
                }
                mode = Mode.NONE;
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                if (host != null) host.showContextMenu(x, y);
                refresh();
            }
        };
        handler.postDelayed(longPress, 550);
    }

    private void cancelHold() {
        if (longPress != null) {
            handler.removeCallbacks(longPress);
            longPress = null;
        }
    }

    private boolean mouseEvent(MotionEvent e, int action) {
        int buttons = e.getButtonState();
        float x = e.getX(), y = e.getY();
        synchronized (ed) {
            ed.lastInputMouse = true;
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_BUTTON_PRESS:
                    if (mode != Mode.NONE && action == MotionEvent.ACTION_BUTTON_PRESS) break;
                    if ((buttons & MotionEvent.BUTTON_SECONDARY) != 0) {
                        mode = Mode.NONE;
                        if (action == MotionEvent.ACTION_DOWN && android.os.Build.VERSION.SDK_INT >= 23) break;
                        final float fx = x, fy = y;
                        Picker.Hit h = ed.pick(x, y, false);
                        Object o = ed.selectable(h);
                        if (o != null && !ed.selection.contains(o)) {
                            ed.selection.clear();
                            ed.selection.add(o);
                            ed.changed();
                        }
                        post(new Runnable() {
                            @Override
                            public void run() {
                                if (host != null) host.showContextMenu(fx, fy);
                            }
                        });
                    } else if ((buttons & MotionEvent.BUTTON_TERTIARY) != 0) {
                        mode = ed.modifierShift ? Mode.MOUSE_PAN : Mode.MOUSE_ORBIT;
                        lastCx = x;
                        lastCy = y;
                    } else if (mode == Mode.NONE) {
                        mode = Mode.TOOL;
                        if (ed.tool != null) ed.tool.pointerDown(x, y);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (mode == Mode.TOOL) {
                        if (ed.tool != null) ed.tool.pointerMove(x, y, true);
                    } else if (mode == Mode.MOUSE_ORBIT) {
                        ed.camera.orbit(x - lastCx, y - lastCy);
                        ed.changed();
                    } else if (mode == Mode.MOUSE_PAN) {
                        ed.camera.pan(x - lastCx, y - lastCy);
                        ed.changed();
                    }
                    lastCx = x;
                    lastCy = y;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_BUTTON_RELEASE:
                    if (action == MotionEvent.ACTION_BUTTON_RELEASE && buttons != 0) break;
                    if (mode == Mode.TOOL && ed.tool != null) ed.tool.pointerUp(x, y);
                    mode = Mode.NONE;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (ed.tool != null) ed.tool.cancelPress();
                    mode = Mode.NONE;
                    break;
                default:
                    break;
            }
        }
        refresh();
        return true;
    }
}
