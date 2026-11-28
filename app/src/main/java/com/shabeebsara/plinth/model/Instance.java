package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Mat4;

/** A placed group or component. Groups own a private definition; components share one. */
public final class Instance {
    public ComponentDef def;
    public Mat4 transform;
    public Tag tag;
    public String name = "";
    /** Material applied to faces inside that have no material of their own. */
    public Material material;

    public Instance(ComponentDef def, Mat4 transform) {
        this.def = def;
        this.transform = transform;
    }
}
