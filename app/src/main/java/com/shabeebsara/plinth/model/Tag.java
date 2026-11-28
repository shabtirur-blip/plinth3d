package com.shabeebsara.plinth.model;

/** A visibility tag (layer). Instances and imported DXF layers use these. */
public final class Tag {
    public String name;
    public boolean visible = true;

    public Tag(String name) { this.name = name; }
}
