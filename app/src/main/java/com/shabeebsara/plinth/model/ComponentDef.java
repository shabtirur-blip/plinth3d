package com.shabeebsara.plinth.model;

import java.util.ArrayList;
import java.util.List;

public final class ComponentDef {
    public String name;
    public final Mesh mesh = new Mesh();
    public final List<Instance> children = new ArrayList<>();
    /** true for a group (unique definition), false for a reusable component. */
    public boolean isGroup;

    public ComponentDef(String name, boolean isGroup) {
        this.name = name;
        this.isGroup = isGroup;
    }

    public boolean isEmpty() {
        return mesh.faces.isEmpty() && mesh.edges.isEmpty() && children.isEmpty();
    }
}
