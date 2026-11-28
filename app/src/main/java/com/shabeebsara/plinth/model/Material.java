package com.shabeebsara.plinth.model;

public final class Material {
    public String name;
    /** ARGB */
    public int color;
    public float opacity = 1f;

    public Material(String name, int color) {
        this.name = name;
        this.color = color;
    }

    public float r() { return ((color >> 16) & 0xff) / 255f; }
    public float g() { return ((color >> 8) & 0xff) / 255f; }
    public float b() { return (color & 0xff) / 255f; }

    public static int rgb(double r, double g, double b) {
        int ri = (int) Math.round(Math.max(0, Math.min(1, r)) * 255);
        int gi = (int) Math.round(Math.max(0, Math.min(1, g)) * 255);
        int bi = (int) Math.round(Math.max(0, Math.min(1, b)) * 255);
        return 0xff000000 | (ri << 16) | (gi << 8) | bi;
    }
}
