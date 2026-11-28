package com.shabeebsara.plinth.model;

import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The whole model: root geometry, definitions, materials and tags. */
public final class Scene {
    public ComponentDef root = new ComponentDef("Model", true);
    public final List<ComponentDef> defs = new ArrayList<>();
    public final List<Material> materials = new ArrayList<>();
    public final List<Tag> tags = new ArrayList<>();
    public final List<Dimension> dims = new ArrayList<>();
    public Units units = Units.MM;
    /** Bumped on any structural change (instances added/removed, tags toggled...). */
    public int version;
    /** Bumped when material colors change (render caches rebuild). */
    public int matVersion;

    public Scene() {
        tags.add(new Tag("Untagged"));
    }

    public void touch() { version++; }

    public Tag defaultTag() { return tags.get(0); }

    public Tag tag(String name) {
        for (Tag t : tags) if (t.name.equalsIgnoreCase(name)) return t;
        Tag t = new Tag(name);
        tags.add(t);
        touch();
        return t;
    }

    public Material material(String name, int color) {
        for (Material m : materials) if (m.name.equals(name)) return m;
        Material m = new Material(name, color);
        materials.add(m);
        return m;
    }

    public ComponentDef newDef(String base, boolean group) {
        String name = uniqueDefName(base);
        ComponentDef d = new ComponentDef(name, group);
        defs.add(d);
        return d;
    }

    public String uniqueDefName(String base) {
        Set<String> used = new HashSet<>();
        for (ComponentDef d : defs) used.add(d.name);
        if (!used.contains(base)) return base;
        for (int i = 2; ; i++) {
            String n = base + "#" + i;
            if (!used.contains(n)) return n;
        }
    }

    public int instanceCount(ComponentDef d) {
        int[] c = {0};
        countInstances(root, d, c, new HashSet<ComponentDef>());
        return c[0];
    }

    private void countInstances(ComponentDef in, ComponentDef target, int[] c, Set<ComponentDef> seen) {
        for (Instance i : in.children) {
            if (i.def == target) c[0]++;
            if (seen.add(i.def)) countInstances(i.def, target, c, seen);
        }
    }

    /** Drop definitions that are no longer placed anywhere. */
    public void purgeUnusedDefs() {
        Set<ComponentDef> used = new HashSet<>();
        collect(root, used);
        defs.retainAll(used);
    }

    private void collect(ComponentDef d, Set<ComponentDef> used) {
        for (Instance i : d.children) if (used.add(i.def)) collect(i.def, used);
    }

    /** World bounds of everything visible, or null. */
    public double[] bounds() {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        boolean[] any = {false};
        accumulate(root, Mat4.IDENTITY, b, any, 0);
        return any[0] ? b : null;
    }

    private void accumulate(ComponentDef d, Mat4 m, double[] b, boolean[] any, int depth) {
        if (depth > 32) return;
        for (Vertex v : d.mesh.vertices) {
            Vec3 p = m.transformPoint(v.p);
            b[0] = Math.min(b[0], p.x);
            b[1] = Math.min(b[1], p.y);
            b[2] = Math.min(b[2], p.z);
            b[3] = Math.max(b[3], p.x);
            b[4] = Math.max(b[4], p.y);
            b[5] = Math.max(b[5], p.z);
            any[0] = true;
        }
        for (Instance i : d.children) {
            if (i.tag != null && !i.tag.visible) continue;
            accumulate(i.def, m.mul(i.transform), b, any, depth + 1);
        }
    }

    public void clear() {
        root = new ComponentDef("Model", true);
        defs.clear();
        materials.clear();
        tags.clear();
        dims.clear();
        tags.add(new Tag("Untagged"));
        touch();
    }

    public long countFaces() {
        long[] c = {0};
        countFaces(root, c, 0);
        return c[0];
    }

    private void countFaces(ComponentDef d, long[] c, int depth) {
        if (depth > 32) return;
        c[0] += d.mesh.faces.size();
        for (Instance i : d.children) countFaces(i.def, c, depth + 1);
    }
}
