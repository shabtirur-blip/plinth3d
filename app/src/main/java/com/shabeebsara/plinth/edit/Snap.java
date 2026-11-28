package com.shabeebsara.plinth.edit;

import com.shabeebsara.plinth.geom.Plane;
import com.shabeebsara.plinth.geom.Vec3;

/** Result of the inference engine: where the cursor point snapped and why. */
public final class Snap {
    public enum Type { NONE, ENDPOINT, MIDPOINT, ON_EDGE, ON_FACE, ON_AXIS, ON_GROUND, ORIGIN, CENTER }

    public Type type = Type.NONE;
    public Vec3 point;
    /** Plane of the face under the cursor (world), when any. */
    public Plane facePlane;
    public Picker.Hit hit;
    /** Axis direction when type == ON_AXIS. */
    public Vec3 axis;
    public boolean locked;

    public String label() {
        switch (type) {
            case ENDPOINT: return "Endpoint";
            case MIDPOINT: return "Midpoint";
            case ON_EDGE: return "On Edge";
            case ON_FACE: return "On Face";
            case ON_GROUND: return "On Ground";
            case ORIGIN: return "Origin";
            case CENTER: return "Center";
            case ON_AXIS:
                String a = axis == null ? "" : (Math.abs(axis.x) > 0.9 ? "X" : Math.abs(axis.y) > 0.9 ? "Y" : "Z");
                return (locked ? "Locked " : "On ") + a + " Axis";
            default: return "";
        }
    }
}
